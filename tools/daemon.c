/*
 * SuMyOWW212 守护进程
 *
 * 背景：device-specific DirtyFrag-derived 的 hook 写在 /system/lib/liblog.so 的**页缓存**里
 *      （不是磁盘），作者 README 的 Known limitations 明确写着：
 *      "a reboot - or even page reclamation - requires a re-run"
 *      即页缓存一旦被 kswapd 回收，hook 就失效/损坏，进而导致系统不稳定、panic 重启。
 *      这块表 MemAvailable 只有约 300MB，内存压力大，回收极频繁。
 *
 * 本守护进程做一件事：以只读 MAP_SHARED 映射 liblog.so 中 hook 覆盖的区间，
 * 并 mlock() 这些页。mlock 会把页移到 unevictable 列表，kswapd 不再回收它们，
 * 从而把 hook 钉在内存里，显著延长临时 root 的稳定窗口。
 *
 * 注意：
 *  - 只 mlock、不改任何文件、不写 system 分区；进程被 kill 或重启后自动失效。
 *  - 覆盖偏移与 Escalation.kt 的写入列表一致：
 *      h1=0x3f64, h3=0x9600, s00~s05=0x97fc~0x984c, p00~p27=0x9604~0x97fc
 *    取 [0x3000, 0xA000) 页对齐后约 7 页 28KB，覆盖全部被 patch 的页。
 */
#define _GNU_SOURCE
#include <fcntl.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/prctl.h>
#include <sys/resource.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#define DAEMON_NAME "SuMyOWW212"
#define LIBLOG "/system/lib/liblog.so"
#define LOGFILE "/data/local/tmp/.sumy/daemon.log"

#define OFF_START 0x3000u
#define OFF_END 0xA000u
#define PAGE_SZ 4096u

static void note(const char *msg) {
    FILE *f = fopen(LOGFILE, "a");
    if (f) {
        fprintf(f, "%ld %s\n", (long)time(NULL), msg);
        fclose(f);
    }
}

int main(void) {
    /* 关键：r.sh 用 trap '' HUP INT TERM 忽略了这些信号，而"已忽略"的信号处置会
     * 通过 fork/exec 继承给子进程。不重置的话本进程会忽略 SIGTERM，
     * 导致 pkill/timeout 都杀不掉它（实测 timeout 3 失效、r.sh 被前台跑它堵死）。 */
    signal(SIGTERM, SIG_DFL);
    signal(SIGINT, SIG_DFL);
    signal(SIGHUP, SIG_DFL);
    signal(SIGQUIT, SIG_DFL);
    signal(SIGPIPE, SIG_DFL);

    /* 进程名与软件同名，ps 里一眼能认出来 */
    prctl(PR_SET_NAME, DAEMON_NAME, 0, 0, 0);

    /* 防 OOM 杀：和 r.sh 同理，把自己设成不可回收，否则 lmkd 一紧张就把守护进程杀了，
     * mlock 随之失效。root + CAP_SYS_RESOURCE 时这一步能成功。 */
    int ofd = open("/proc/self/oom_score_adj", O_WRONLY);
    if (ofd >= 0) {
        if (write(ofd, "-1000", 5) != 5) note("oom_score_adj set failed");
        close(ofd);
    }

    /* 脱离控制终端，避免随启动 shell 退出被带走 */
    if (getpgrp() != getpid()) setsid();

    /* 尽量放开 mlock 限额（root + CAP_SYS_RESOURCE 时成功，失败也无妨） */
    struct rlimit rl;
    rl.rlim_cur = RLIM_INFINITY;
    rl.rlim_max = RLIM_INFINITY;
    setrlimit(RLIMIT_MEMLOCK, &rl);

    int fd = open(LIBLOG, O_RDONLY);
    if (fd < 0) {
        note("open liblog failed");
        return 1;
    }

    struct stat st;
    if (fstat(fd, &st) < 0 || st.st_size <= (off_t)OFF_START) {
        note("fstat failed");
        close(fd);
        return 1;
    }

    /* mmap 的 offset 必须页对齐 */
    size_t start = (size_t)OFF_START & ~(size_t)(PAGE_SZ - 1);
    size_t end = ((size_t)OFF_END < (size_t)st.st_size) ? (size_t)OFF_END : (size_t)st.st_size;
    size_t len = end - start;

    char *addr = mmap(NULL, len, PROT_READ, MAP_SHARED, fd, (off_t)start);
    if (addr == MAP_FAILED) {
        note("mmap failed");
        close(fd);
        return 1;
    }

    int rc = mlock(addr, len);
    if (rc != 0) {
        /* 限额受限时退半步：至少锁住 h1 所在那一页（入口被改成 trampoline 的关键页） */
        size_t half = len / 2;
        if (mlock(addr, half) == 0) {
            note("mlock partial ok");
        } else {
            note("mlock failed");
        }
    } else {
        char buf[64];
        snprintf(buf, sizeof(buf), "mlock ok len=%u", (unsigned)len);
        note(buf);
    }

    /* fd 可以关了，映射本身仍然有效并持有页引用 */
    close(fd);

    /* 常驻：定期重锁，确保页始终留在 unevictable 列表 */
    for (;;) {
        sleep(5);
        mlock(addr, len);
    }
    return 0;
}
