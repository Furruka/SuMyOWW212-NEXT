"""Host-only protocol regressions for assets/su; no ADB or privileged calls.

The fixture redirects Android-only paths into a temporary directory and runs a
small unprivileged equivalent of the existing cmd/out transport. The shim normally
sees an application or shell UID; only the fake runcon session reports Root to exercise the
libsu wire protocol. Neither the tests nor their subprocesses acquire privileges.

Run: python3 -m unittest discover -s app/src/test/python -v
"""

from __future__ import annotations

import json
import os
from pathlib import Path
import re
import select
import shlex
import signal
import subprocess
import tempfile
import threading
import time
import unittest


PROJECT = Path(__file__).resolve().parents[4]
SU_ASSET = PROJECT / "app/src/main/assets/su"
FAKE_UID = "10001"
FAKE_ID = b"uid=0(root) gid=0(root) groups=0(root)\n"
TIMEOUT = 6


def executable(path: Path, source: str) -> None:
    path.write_text(source)
    path.chmod(0o755)


class RelayFixture:
    def __init__(self, granted: bool = True, caller_uid: str = FAKE_UID):
        self.temp = tempfile.TemporaryDirectory(prefix="sumy-su-regression-")
        self.root = Path(self.temp.name)
        self.channel = self.root / "channel"
        self.channel.mkdir()
        (self.channel / "requests").mkdir()
        self.grants = self.root / "grants"
        self.grants.write_text(caller_uid + "\n" if granted else "")
        self.helpers = self.root / "bin"
        self.helpers.mkdir()
        executable(self.helpers / "caller-id", "#!/bin/sh\nprintf '%s\\n' " + shlex.quote(caller_uid) + "\n")
        # A regression from /system/bin/id to bare id must not accidentally
        # skip authorization by hitting the session's mock root identity.
        executable(
            self.helpers / "id",
            "#!/bin/sh\n"
            'if [ "$SUMY_FIXTURE_ROOT_SESSION" = 1 ]; then\n'
            ' if [ "$1" = -u ]; then printf "0\\n"; else printf "uid=0(root) gid=0(root) groups=0(root)\\n"; fi\n'
            "else exec " + shlex.quote(str(self.helpers / "caller-id")) + ' "$@"; fi\n',
        )
        executable(self.helpers / "alive", "#!/bin/sh\nkill -0 \"$1\" 2>/dev/null\n")
        self.runcon_log = self.root / "runcon-arguments.jsonl"
        self.runcon_failure = self.root / "runcon-failure"
        executable(
            self.helpers / "runcon",
            "#!/usr/bin/env python3\n"
            "import json,os,pathlib,sys\n"
            + "log = pathlib.Path(" + repr(str(self.runcon_log)) + ")\n"
            + "failure = pathlib.Path(" + repr(str(self.runcon_failure)) + ")\n"
            + "with log.open('a') as stream: stream.write(json.dumps(sys.argv[1:]) + '\\n')\n"
            + "if failure.exists():\n"
            + " sys.stderr.write('runcon: cannot set context\\n')\n"
            + " sys.exit(int(failure.read_text()))\n"
            + "os.environ['SUMY_FIXTURE_ROOT_SESSION'] = '1'\n"
            + "os.execv(sys.argv[2], sys.argv[2:])\n",
        )
        # Android toybox stat uses -c; Darwin stat has a different command line.
        executable(self.helpers / "stat", "#!/usr/bin/env python3\nimport os,sys,stat\na=sys.argv[1:]\nif len(a)>=3 and a[0]=='-c':\n s=os.stat(a[-1]); f=a[1]\n vals={'%u':" + repr(caller_uid) + " if s.st_uid==os.getuid() else str(s.st_uid),'%g':str(s.st_gid),'%a':oct(stat.S_IMODE(s.st_mode))[2:],'%Y':str(int(s.st_mtime)),'%s':str(s.st_size)}\n for k,v in vals.items(): f=f.replace(k,v)\n print(f)\nelse: os.execv('/usr/bin/stat',['stat']+a)\n")
        source = SU_ASSET.read_text()
        # These substitutions affect only this private fixture copy.
        source = source.replace("/system/bin/id", str(self.helpers / "caller-id"))
        source = source.replace("/system/bin/sh", "/bin/sh")
        source = source.replace("/system/bin/runcon", str(self.helpers / "runcon"))
        source = source.replace("/data/local/tmp/.dfr", str(self.channel))
        source = source.replace("/data/local/tmp/.sumy/grants", str(self.grants))
        source = source.replace("PATH=/system/bin:/system/xbin", "PATH=" + shlex.quote(str(self.helpers) + ":/usr/bin:/bin:/usr/sbin:/sbin"))
        # macOS has no procfs.  For the fixture, use the corresponding PID
        # existence syscall instead of directory visibility.
        source = re.sub(r'\[ -d "/proc/\$([A-Za-z_][A-Za-z_0-9]*)" \]', r'kill -0 "$\1" 2>/dev/null', source)
        source = re.sub(r'\[ ! -d "/proc/\$([A-Za-z_][A-Za-z_0-9]*)" \]', r'! kill -0 "$\1" 2>/dev/null', source)
        self.shim = self.root / "su"
        executable(self.shim, source)
        self.stop = threading.Event()
        self.submissions: list[str] = []
        self.worker_groups: list[int] = []
        self.clients: list[subprocess.Popen] = []
        self.worker_errors: list[str] = []
        self.transport_delay = 0.0
        self.worker = threading.Thread(target=self._transport, daemon=True)
        self.worker.start()

    def _transport(self) -> None:
        incoming = self.channel / "cmd"
        claimed = self.channel / "cmd.fixture"
        while not self.stop.wait(0.01):
            try:
                incoming.rename(claimed)
            except FileNotFoundError:
                continue
            try:
                command = claimed.read_text()
                self.submissions.append(command)
                time.sleep(self.transport_delay)
                job = subprocess.Popen(["/bin/sh", "-c", command], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, cwd=self.root, start_new_session=True)
                self.worker_groups.append(job.pid)
                try:
                    output, _ = job.communicate(timeout=TIMEOUT)
                except subprocess.TimeoutExpired:
                    os.killpg(job.pid, signal.SIGKILL)
                    output, _ = job.communicate()
                    self.worker_errors.append("A startup command held the single-slot transport open")
                # r.sh copies the private output and appends a final status line.
                (self.channel / "out").write_bytes(output + ("--- rc=%d ---\n" % job.returncode).encode())
            except Exception as exc:  # Preserve worker failures for assertions.
                self.worker_errors.append(repr(exc))
            finally:
                claimed.unlink(missing_ok=True)

    def start(self, *args: str, env: dict[str, str] | None = None) -> subprocess.Popen:
        client_env = None if env is None else {**os.environ, **env}
        client = subprocess.Popen(["/bin/sh", str(self.shim), *args], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, bufsize=0, cwd=self.root, env=client_env, start_new_session=True)
        self.clients.append(client)
        return client

    def run(self, source: bytes, *args: str, env: dict[str, str] | None = None) -> tuple[int, bytes, bytes]:
        client = self.start(*args, env=env)
        try:
            stdout, stderr = client.communicate(source, timeout=TIMEOUT)
        except subprocess.TimeoutExpired as exc:
            raise AssertionError("su did not finish its shell session within %s seconds" % TIMEOUT) from exc
        return client.returncode, stdout, stderr

    def session_paths(self) -> list[Path]:
        return [p for p in self.channel.iterdir() if p.is_dir() and p.name not in {"requests", "request.lock"}]

    def runcon_invocations(self) -> list[list[str]]:
        if not self.runcon_log.exists():
            return []
        return [json.loads(line) for line in self.runcon_log.read_text().splitlines()]

    def running_session(self) -> tuple[Path, int]:
        deadline = time.monotonic() + TIMEOUT
        while time.monotonic() < deadline:
            for session in self.session_paths():
                try:
                    pid = int((session / "pid").read_text().strip())
                except (FileNotFoundError, ValueError):
                    continue
                return session, pid
            time.sleep(0.01)
        raise AssertionError("The root shell session did not start")

    def close(self) -> None:
        for client in self.clients:
            try:
                os.killpg(client.pid, signal.SIGKILL)
            except (ProcessLookupError, PermissionError):
                pass
            try:
                client.wait(timeout=2)
            except subprocess.TimeoutExpired:
                pass
            for stream in (client.stdin, client.stdout, client.stderr):
                if stream:
                    stream.close()
        self.stop.set()
        for group in self.worker_groups:
            try:
                os.killpg(group, signal.SIGKILL)
            except (ProcessLookupError, PermissionError):
                pass
        self.worker.join(timeout=2)
        self.temp.cleanup()


def read_line(stream, timeout: float = TIMEOUT) -> bytes:
    end = time.monotonic() + timeout
    result = bytearray()
    while time.monotonic() < end:
        ready, _, _ = select.select([stream], [], [], max(0, end - time.monotonic()))
        if not ready:
            break
        char = os.read(stream.fileno(), 1)
        if not char:
            return bytes(result)
        result.extend(char)
        if char == b"\n":
            return bytes(result)
    raise AssertionError("Timed out waiting for a protocol line; received %r" % bytes(result))


def process_exists(pid: int) -> bool:
    try:
        os.kill(pid, 0)
    except ProcessLookupError:
        return False
    return True


class SuRelayTest(unittest.TestCase):
    def setUp(self):
        self.relay = RelayFixture()
        self.addCleanup(self.relay.close)

    def wait_for_request(self, relay: RelayFixture | None = None) -> Path:
        relay = self.relay if relay is None else relay
        deadline = time.monotonic() + TIMEOUT
        while time.monotonic() < deadline:
            requests = [request for request in (relay.channel / "requests").glob("req.*")
                        if not request.name.endswith(".tmp")]
            if requests:
                return requests[0]
            time.sleep(0.01)
        self.fail("The caller UID did not publish an authorization request")

    def test_fixture_exercises_nonroot_authorized_transport(self):
        status, stdout, stderr = self.relay.run(b"id -u\nexit\n")
        self.assertEqual((status, stdout, stderr), (0, b"0\n", b""))
        self.assertEqual(len(self.relay.submissions), 1)
        self.assertIn("'10001'", self.relay.submissions[0])
        self.assertEqual(len(self.relay.runcon_invocations()), 1)

    def test_bare_id_cannot_bypass_the_fixture_authorization_gate(self):
        source = self.relay.shim.read_text().replace(
            "caller=$(" + str(self.relay.helpers / "caller-id") + " -u", "caller=$(id -u"
        )
        self.relay.shim.write_text(source)
        self.relay.grants.write_text("")
        client = self.relay.start("-c", "echo forbidden")
        request = self.wait_for_request()
        self.assertEqual(request.read_text().split("|", 1)[0], FAKE_UID)
        request.unlink()
        stdout, stderr = client.communicate(timeout=TIMEOUT)
        self.assertNotEqual(client.returncode, 0)
        self.assertEqual(stdout, b"")
        self.assertIn(b"permission denied", stderr)
        self.assertEqual(self.relay.submissions, [])

    def test_unknown_or_failed_caller_identity_fails_closed(self):
        for body in ["printf ''", "printf 'not-a-uid\\n'", "printf '0\\n'; exit 1", "printf '2000\\n'; exit 1"]:
            with self.subTest(identity=body):
                executable(self.relay.helpers / "caller-id", "#!/bin/sh\n" + body + "\n")
                status, stdout, stderr = self.relay.run(b"", "-c", "echo forbidden")
                self.assertNotEqual(status, 0)
                self.assertEqual(stdout, b"")
                self.assertIn(b"cannot identify caller uid", stderr)
                self.assertEqual(self.relay.submissions, [])

    def test_other_system_uids_are_rejected_even_if_granted(self):
        for caller_uid in ("1", "1000", "1999", "2001", "9999"):
            with self.subTest(caller_uid=caller_uid):
                relay = RelayFixture(caller_uid=caller_uid)
                try:
                    status, stdout, stderr = relay.run(b"", "-c", "printf forbidden")
                    self.assertNotEqual(status, 0)
                    self.assertEqual(stdout, b"")
                    self.assertIn(("unsupported caller uid=" + caller_uid).encode(), stderr)
                    self.assertEqual(list((relay.channel / "requests").iterdir()), [])
                    self.assertEqual(relay.submissions, [])
                    self.assertEqual(relay.runcon_invocations(), [])
                    self.assertEqual(relay.session_paths(), [])
                finally:
                    relay.close()

    def test_lowest_application_uid_can_use_an_existing_grant(self):
        relay = RelayFixture(caller_uid="10000")
        self.addCleanup(relay.close)
        self.assertEqual(relay.run(b"", "-c", "printf allowed"), (0, b"allowed", b""))
        self.assertEqual(len(relay.submissions), 1)
        self.assertEqual(len(relay.runcon_invocations()), 1)

    def test_version_options_match_the_v9_asset_marker(self):
        self.assertIn("# SUMY_SU_VERSION=9\n", SU_ASSET.read_text())
        for option, expected in (("-v", b"SuMyOWW212 9\n"), ("--version", b"SuMyOWW212 9\n"), ("-V", b"9\n")):
            with self.subTest(option=option):
                self.assertEqual(self.relay.run(b"", option), (0, expected, b""))
        self.assertEqual(self.relay.submissions, [])
        self.assertEqual(self.relay.runcon_invocations(), [])

    def test_shell_uid_with_existing_grant_preserves_command_and_interactive_sessions(self):
        relay = RelayFixture(caller_uid="2000")
        self.addCleanup(relay.close)
        self.assertEqual(
            relay.run(b"", "-c", "printf shell-out; printf shell-err >&2; exit 17"),
            (17, b"shell-out", b"shell-err"),
        )
        self.assertEqual(relay.run(b"printf interactive\nexit 0\n"), (0, b"interactive", b""))
        self.assertEqual(len(relay.submissions), 2)
        self.assertTrue(all("'2000'" in command for command in relay.submissions))
        self.assertEqual(len(relay.runcon_invocations()), 2)
        self.assertEqual(list((relay.channel / "requests").iterdir()), [])

    def test_shell_uid_first_approval_retains_request_owner_and_launches_once(self):
        relay = RelayFixture(granted=False, caller_uid="2000")
        self.addCleanup(relay.close)
        client = relay.start("-c", "printf shell-approved")
        request = self.wait_for_request(relay)
        self.assertEqual(request.read_text().split("|")[:2], ["2000", "uid:2000"])
        self.assertTrue(request.name.startswith("req.2000."))
        # The host keeps its real UID; the Android stat mock models that same caller as 2000.
        self.assertEqual(request.stat().st_uid, os.getuid())
        self.assertEqual(subprocess.check_output([str(relay.helpers / "stat"), "-c", "%u", str(request)], text=True).strip(), "2000")
        self.assertEqual(relay.grants.read_text(), "")
        self.assertEqual(relay.submissions, [])
        self.assertEqual(relay.runcon_invocations(), [])
        self.assertEqual(relay.session_paths(), [])
        self.assertIsNone(client.poll())
        relay.grants.write_text("2000\n")
        request.unlink()
        stdout, stderr = client.communicate(timeout=TIMEOUT)
        self.assertEqual((client.returncode, stdout, stderr), (0, b"shell-approved", b""))
        self.assertEqual(len(relay.submissions), 1)
        self.assertEqual(len(relay.runcon_invocations()), 1)

    def test_shell_uid_explicit_denial_never_submits_or_executes_a_command(self):
        relay = RelayFixture(granted=False, caller_uid="2000")
        self.addCleanup(relay.close)
        marker = relay.root / "denied-command-executed"
        client = relay.start("-c", "touch " + shlex.quote(str(marker)))
        self.wait_for_request(relay).unlink()
        stdout, stderr = client.communicate(timeout=2)
        self.assertNotEqual(client.returncode, 0)
        self.assertEqual(stdout, b"")
        self.assertIn(b"permission denied (uid=2000)", stderr)
        self.assertFalse(marker.exists())
        self.assertEqual(relay.grants.read_text(), "")
        self.assertEqual(list((relay.channel / "requests").iterdir()), [])
        self.assertEqual(relay.submissions, [])
        self.assertEqual(relay.runcon_invocations(), [])
        self.assertEqual(relay.session_paths(), [])

    def test_shell_uid_authorization_timeout_never_submits_or_executes_a_command(self):
        relay = RelayFixture(granted=False, caller_uid="2000")
        self.addCleanup(relay.close)
        # Shorten only this private fixture's approval deadline, retaining its denial path.
        source = relay.shim.read_text()
        deadline = 'while [ "$i" -lt 120 ]; do'
        self.assertEqual(source.count(deadline), 1)
        relay.shim.write_text(source.replace(deadline, 'while [ "$i" -lt 2 ]; do'))
        marker = relay.root / "expired-command-executed"
        client = relay.start("-c", "touch " + shlex.quote(str(marker)))
        request = self.wait_for_request(relay)
        self.assertEqual(request.read_text().split("|", 1)[0], "2000")
        stdout, stderr = client.communicate(timeout=TIMEOUT)
        self.assertNotEqual(client.returncode, 0)
        self.assertEqual(stdout, b"")
        self.assertIn(b"permission denied (uid=2000)", stderr)
        self.assertFalse(marker.exists())
        self.assertEqual(relay.grants.read_text(), "")
        self.assertEqual(list((relay.channel / "requests").iterdir()), [])
        self.assertEqual(relay.submissions, [])
        self.assertEqual(relay.runcon_invocations(), [])
        self.assertEqual(relay.session_paths(), [])

    def test_common_options_and_explicit_empty_command(self):
        status, stdout, stderr = self.relay.run(
            b"", "-p", "-m", "0", "-s", "/system/bin/sh", "--command", "printf parsed"
        )
        self.assertEqual((status, stdout, stderr), (0, b"parsed", b""))
        self.assertEqual(self.relay.run(b"", "-c", ""), (0, b"", b""))

    def test_multiline_here_document_and_binary_streams(self):
        status, stdout, stderr = self.relay.run(
            b"cat <<'SUMY_END'\nfirst\nsecond\nSUMY_END\nprintf '\\000out\\377'\nprintf '\\001err' >&2\nexit 0\n"
        )
        self.assertEqual((status, stdout, stderr), (0, b"first\nsecond\n\0out\xff", b"\1err"))

    def test_simultaneous_clients_keep_their_own_sessions(self):
        clients = [self.relay.start() for _ in range(2)]
        for index, client in enumerate(clients):
            stdout, stderr = client.communicate(("printf client-%d\nexit %d\n" % (index, index)).encode(), timeout=TIMEOUT)
            self.assertEqual((client.returncode, stdout, stderr), (index, ("client-%d" % index).encode(), b""))
        self.assertEqual(len(self.relay.submissions), 2)
        self.assertNotEqual(self.relay.submissions[0], self.relay.submissions[1])
        self.assertEqual(self.relay.worker_errors, [])

    def test_authorization_approval_launches_exactly_once(self):
        self.relay.grants.write_text("")
        client = self.relay.start("-c", "printf allowed")
        request = self.wait_for_request()
        self.assertEqual(request.read_text().split("|", 1)[0], FAKE_UID)
        self.assertEqual(request.stat().st_uid, os.getuid())
        self.relay.grants.write_text(FAKE_UID + "\n")
        request.unlink()
        stdout, stderr = client.communicate(timeout=TIMEOUT)
        self.assertEqual((client.returncode, stdout, stderr), (0, b"allowed", b""))
        self.assertEqual(len(self.relay.submissions), 1)

    def test_unknown_launch_result_is_not_replayed_and_keeps_the_slot_reserved(self):
        # Shorten only the launch response deadline in this private fixture.
        source = self.relay.shim.read_text().replace(
            'while [ "$tries" -lt 1200 ]; do\n    if [ -s "$D/out" ]; then',
            'while [ "$tries" -lt 1 ]; do\n    if [ -s "$D/out" ]; then',
        )
        self.relay.shim.write_text(source)
        self.relay.transport_delay = 1.5
        marker = self.relay.root / "unexpected-command"
        status, stdout, stderr = self.relay.run(b"", "-c", "touch " + shlex.quote(str(marker)))
        self.assertNotEqual(status, 0)
        self.assertEqual(stdout, b"")
        self.assertIn(b"result unknown", stderr)
        lock = self.relay.channel / "request.lock"
        self.assertTrue(lock.is_dir(), "An uncertain launch released its slot before completion")
        self.assertEqual((lock / "pid").stat().st_mode & 0o777, 0o666)
        deadline = time.monotonic() + TIMEOUT
        while lock.exists() and time.monotonic() < deadline:
            time.sleep(0.02)
        self.assertFalse(lock.exists(), "The completed launch did not release its slot")
        self.assertEqual(len(self.relay.submissions), 1)
        self.assertFalse(marker.exists(), "The expired session executed its user command")
        self.assertEqual(self.relay.session_paths(), [])

    def test_terminated_client_waits_for_its_submitted_launch_before_releasing_slot(self):
        self.relay.transport_delay = 1.5
        client = self.relay.start("-c", "echo forbidden")
        deadline = time.monotonic() + TIMEOUT
        while not self.relay.submissions and time.monotonic() < deadline:
            time.sleep(0.01)
        self.assertEqual(len(self.relay.submissions), 1)
        client.terminate()
        stdout, stderr = client.communicate(timeout=TIMEOUT)
        self.assertNotEqual(client.returncode, 0)
        self.assertEqual(stdout, b"")
        lock = self.relay.channel / "request.lock"
        self.assertTrue(lock.is_dir())
        deadline = time.monotonic() + TIMEOUT
        while lock.exists() and time.monotonic() < deadline:
            time.sleep(0.02)
        self.assertFalse(lock.exists())
        self.assertEqual(len(self.relay.submissions), 1)
        self.assertEqual(self.relay.session_paths(), [])

    def test_libsu_handshake_has_no_injected_blank_line(self):
        client = self.relay.start()
        client.stdin.write(b"echo SHELL_TEST\n")
        self.assertEqual(read_line(client.stdout), b"SHELL_TEST\n")
        client.stdin.write(b"id\n")
        self.assertEqual(read_line(client.stdout), FAKE_ID)
        client.stdin.write(b"exit\n")
        stdout, stderr = client.communicate(timeout=TIMEOUT)
        self.assertEqual((stdout, stderr, client.returncode), (b"", b"", 0))

    def test_command_preserves_both_streams_without_final_newline(self):
        status, stdout, stderr = self.relay.run(b"", "-c", "printf out; printf err >&2")
        self.assertEqual((status, stdout, stderr), (0, b"out", b"err"))

    def test_interactive_shell_uses_shell_security_context(self):
        status, stdout, stderr = self.relay.run(b"printf domain-ok\nexit 0\n")
        self.assertEqual((status, stdout, stderr), (0, b"domain-ok", b""))
        self.assertEqual(self.relay.runcon_invocations(), [["u:r:shell:s0", "/bin/sh"]])

    def test_command_shell_uses_shell_security_context(self):
        status, stdout, stderr = self.relay.run(b"", "-c", "printf command-ok; exit 17")
        self.assertEqual((status, stdout, stderr), (17, b"command-ok", b""))
        calls = self.relay.runcon_invocations()
        self.assertEqual(len(calls), 1)
        self.assertEqual(calls[0][:2], ["u:r:shell:s0", "/bin/sh"])
        self.assertEqual(len(calls[0]), 3)
        self.assertEqual(Path(calls[0][2]).name, "command")

    def test_runcon_failure_does_not_fall_back_to_running_app_command(self):
        self.relay.runcon_failure.write_text("73")
        marker = self.relay.root / "command-was-executed"
        status, stdout, stderr = self.relay.run(
            b"", "-c", "printf forbidden; touch " + shlex.quote(str(marker))
        )
        self.assertEqual((status, stdout, stderr), (73, b"", b"runcon: cannot set context\n"))
        self.assertFalse(marker.exists())
        self.assertEqual(len(self.relay.runcon_invocations()), 1)
        self.assertEqual(self.relay.session_paths(), [])

    def test_session_keeps_directory_environment_functions_and_status(self):
        target = self.relay.root / "working directory"
        target.mkdir()
        script = ("cd " + shlex.quote(str(target)) + "\nexport SUMY_TEST_STATE=kept\nget_state() {\nprintf '%s:%s\\n' \"$SUMY_TEST_STATE\" \"$PWD\"\n}\nget_state\nfalse\nprintf 'rc=%s\\n' \"$?\"\nexit 7\n").encode()
        status, stdout, stderr = self.relay.run(script)
        self.assertEqual(stdout, ("kept:" + str(target) + "\nrc=1\n").encode())
        self.assertEqual(stderr, b"")
        self.assertEqual(status, 7)

    def test_framework_environment_is_forwarded_as_data_and_other_variables_are_not(self):
        marker = self.relay.root / "environment-evaluated"
        framework_env = {
            "BOOTCLASSPATH": "/system/framework/core path's.jar:$(touch " + shlex.quote(str(marker)) + ")",
            "ANDROID_ROOT": "/system root's path",
        }
        status, stdout, stderr = self.relay.run(
            b"printf '%s\\0' \"$BOOTCLASSPATH\" \"$ANDROID_ROOT\" \"${SUMY_CLIENT_ONLY-unset}\"\n",
            env={**framework_env, "SUMY_CLIENT_ONLY": "must-not-pass"},
        )
        expected = (framework_env["BOOTCLASSPATH"] + "\0" + framework_env["ANDROID_ROOT"] + "\0unset\0").encode()
        self.assertEqual((status, stdout, stderr), (0, expected, b""))
        self.assertFalse(marker.exists(), "An environment value was interpreted as shell code")

    def test_nonzero_command_returns_without_transport_timeout(self):
        status, stdout, stderr = self.relay.run(b"", "-c", "printf failed >&2; exit 23")
        self.assertEqual((status, stdout, stderr), (23, b"", b"failed"))
        self.assertEqual(self.relay.worker_errors, [])

    def test_libsu_job_completion_arrives_on_both_streams(self):
        # This mirrors libsu JobImpl END_CMD, including the intentional separator
        # newline and recording $? before emitting its stdout/stderr UUIDs.
        token = "b725dbf4-43cf-40df-9364-c6283025400b"
        script = ("printf 'payload\\n'\nfalse\n__RET=$?; echo; echo " + token + "; echo \"$__RET\"; echo " + token + " >&2\nexit 0\n").encode()
        status, stdout, stderr = self.relay.run(script)
        self.assertEqual(status, 0)
        self.assertEqual(stdout, ("payload\n\n" + token + "\n1\n").encode())
        self.assertEqual(stderr, (token + "\n").encode())

    def test_stdin_eof_ends_session_and_removes_its_fifos(self):
        status, stdout, stderr = self.relay.run(b"printf eof-ok\n")
        self.assertEqual((status, stdout, stderr), (0, b"eof-ok", b""))
        deadline = time.monotonic() + 2
        while self.relay.session_paths() and time.monotonic() < deadline:
            time.sleep(0.02)
        self.assertEqual(self.relay.session_paths(), [])

    def test_killed_client_does_not_leave_a_root_shell_or_session(self):
        client = self.relay.start()
        client.stdin.write(b"echo ready\n")
        self.assertEqual(read_line(client.stdout), b"ready\n")
        session, shell_pid = self.relay.running_session()
        # Kill only the client, as Android's low-memory killer can do. Killing
        # its process group would conceal a leaked privileged shell.
        client.kill()
        client.communicate(timeout=TIMEOUT)
        deadline = time.monotonic() + TIMEOUT
        while (session.exists() or process_exists(shell_pid)) and time.monotonic() < deadline:
            time.sleep(0.02)
        self.assertFalse(process_exists(shell_pid), "The dead client's root shell survived")
        self.assertFalse(session.exists(), "The dead client's session directory survived")

    def test_terminated_bootstrap_does_not_leave_client_waiting_forever(self):
        self.assert_bootstrap_failure_is_bounded(signal.SIGTERM)

    def test_killed_bootstrap_does_not_leave_client_waiting_forever(self):
        self.assert_bootstrap_failure_is_bounded(signal.SIGKILL)

    def assert_bootstrap_failure_is_bounded(self, failure_signal):
        client = self.relay.start()
        client.stdin.write(b"echo ready\n")
        self.assertEqual(read_line(client.stdout), b"ready\n")
        session, shell_pid = self.relay.running_session()
        # ps is available on both macOS and Linux; the fixture has no procfs
        # dependency. Inspect the actual shell parent instead of assuming a
        # particular supervisor file name in the production implementation.
        bootstrap_pid = int(subprocess.check_output(["ps", "-o", "ppid=", "-p", str(shell_pid)], text=True).strip())
        self.assertNotEqual(bootstrap_pid, os.getpid())
        os.kill(bootstrap_pid, failure_signal)
        try:
            client.communicate(timeout=TIMEOUT)
        except subprocess.TimeoutExpired as exc:
            raise AssertionError("su kept waiting after its session supervisor terminated") from exc
        self.assertNotEqual(client.returncode, 0)
        deadline = time.monotonic() + TIMEOUT
        while (session.exists() or process_exists(shell_pid)) and time.monotonic() < deadline:
            time.sleep(0.02)
        self.assertFalse(process_exists(shell_pid))
        self.assertFalse(session.exists())

    def test_authorization_denial_never_submits_a_root_command(self):
        self.relay.grants.write_text("")
        client = self.relay.start("-c", "echo forbidden")
        request = self.wait_for_request()
        request.unlink()
        denied_at = time.monotonic()
        stdout, stderr = client.communicate(timeout=2)
        self.assertLess(time.monotonic() - denied_at, 2)
        self.assertNotEqual(client.returncode, 0)
        self.assertEqual(stdout, b"")
        self.assertIn(b"permission denied", stderr)
        self.assertEqual(self.relay.submissions, [])
        self.assertEqual(self.relay.session_paths(), [])


if __name__ == "__main__":
    unittest.main()
