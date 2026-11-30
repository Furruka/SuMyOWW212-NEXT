package com.sumy.oww212.root

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class ShellFileTransferTest {
    @get:Rule val temporary = TemporaryFolder()

    private class PatternStream(private val length: Int) : InputStream() {
        private var position = 0
        var maximumRead = 0
        var closes = 0

        override fun read(): Int = if (position >= length) -1 else position++.rem(251)

        override fun read(bytes: ByteArray, offset: Int, count: Int): Int {
            maximumRead = maxOf(maximumRead, count)
            if (position >= length) return -1
            val available = minOf(count, length - position)
            for (index in 0 until available) bytes[offset + index] = position++.rem(251).toByte()
            return available
        }

        override fun close() { closes++ }
    }

    private fun execute(command: String): ShellFileTransfer.Result {
        val process = ProcessBuilder("/bin/sh", "-c", command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertTrue("Local file command hung", process.waitFor(5, TimeUnit.SECONDS))
        return ShellFileTransfer.Result(out = output, code = process.exitValue())
    }

    private fun digest(input: InputStream): ByteArray = input.use { data ->
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        while (true) {
            val count = data.read(buffer)
            if (count < 0) break
            hash.update(buffer, 0, count)
        }
        hash.digest()
    }

    @Test
    fun largeInputIsTransferredInBoundedCommandsWithoutCorruption() = runBlocking {
        val target = temporary.newFile("large.bin")
        val size = 16 * 1024 * 1024
        val input = PatternStream(size)
        var largestCommand = 0
        val result = ShellFileTransfer.write(target.path, input, "644", { command, _ ->
            largestCommand = maxOf(largestCommand, command.toByteArray().size)
            execute(command)
        })
        assertTrue(result.ok)
        assertEquals(size.toLong(), target.length())
        assertEquals(1, input.closes)
        assertTrue(input.maximumRead <= ShellFileTransfer.CHUNK_BYTES)
        assertTrue(largestCommand < 70 * 1024)
        assertArrayEquals(digest(PatternStream(size)), digest(target.inputStream()))
        assertEquals(listOf(target.name), temporary.root.listFiles()!!.map { it.name })
    }

    @Test
    fun emptyInputCreatesAnEmptyFile() = runBlocking {
        val target = temporary.newFile("empty.bin")
        target.writeText("old")
        val input = PatternStream(0)
        val result = ShellFileTransfer.write(target.path, input, "600", { command, _ -> execute(command) })
        assertTrue(result.ok)
        assertEquals(0L, target.length())
        assertEquals(1, input.closes)
    }

    @Test
    fun quotedPathIsUsedAsDataRatherThanShellSyntax() = runBlocking {
        val target = File(temporary.root, "name 'quoted' $(false).bin")
        val result = ShellFileTransfer.write(target.path, "contents".byteInputStream(), "644", { command, _ -> execute(command) })
        assertTrue(result.ok)
        assertEquals("contents", target.readText())
    }

    @Test
    fun failureWithStdoutIsNotReportedAsSuccessAndDoesNotReplaceDestination() = runBlocking {
        val target = temporary.newFile("original.bin")
        target.writeText("keep")
        val input = PatternStream(100)
        var calls = 0
        val result = ShellFileTransfer.write(target.path, input, "644", { command, _ ->
            calls++
            if (calls == 2) ShellFileTransfer.Result(out = "partial", code = 28) else execute(command)
        })
        assertFalse(result.ok)
        assertEquals(28, result.code)
        assertTrue(result.err!!.contains("28"))
        assertEquals("keep", target.readText())
        assertEquals(1, input.closes)
        assertEquals(listOf(target.name), temporary.root.listFiles()!!.map { it.name })
    }

    @Test
    fun unknownResultIsNotResentOrFollowedByACommitOrCleanupCommand() = runBlocking {
        val target = temporary.newFile("uncertain.bin")
        target.writeText("keep")
        val input = PatternStream(100)
        var calls = 0
        val result = ShellFileTransfer.write(target.path, input, "644", { command, _ ->
            calls++
            if (calls == 2) ShellFileTransfer.Result(code = -1, err = "result unknown", resultUnknown = true) else execute(command)
        })
        assertFalse(result.ok)
        assertTrue(result.resultUnknown)
        assertEquals(2, calls)
        assertEquals("keep", target.readText())
        assertEquals(1, input.closes)
    }

    @Test
    fun cancellationPropagatesAndClosesTheInputWithoutResubmitting() = runBlocking {
        val target = temporary.newFile("cancelled.bin")
        val input = PatternStream(100)
        var calls = 0
        var cancelled = false
        try {
            ShellFileTransfer.write(target.path, input, "644", { command, _ ->
                calls++
                if (calls == 2) throw CancellationException("cancelled") else execute(command)
            })
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertEquals(2, calls)
        assertEquals(1, input.closes)
    }

    @Test
    fun invalidModeIsRejectedBeforeAnyCommandAndStillClosesTheInput() = runBlocking {
        val input = PatternStream(100)
        var calls = 0
        val result = ShellFileTransfer.write("/unused", input, "755; false", { _, _ ->
            calls++
            ShellFileTransfer.Result()
        })
        assertFalse(result.ok)
        assertEquals(0, calls)
        assertEquals(1, input.closes)
    }

    @Test
    fun inputFailureLeavesTheDestinationUntouched() = runBlocking {
        val target = temporary.newFile("unreadable.bin")
        target.writeText("keep")
        var closed = false
        val input = object : InputStream() {
            override fun read(): Int = throw IOException("read failed")
            override fun close() { closed = true }
        }
        val result = ShellFileTransfer.write(target.path, input, "644", { command, _ -> execute(command) })
        assertFalse(result.ok)
        assertTrue(closed)
        assertEquals("keep", target.readText())
        assertEquals(listOf(target.name), temporary.root.listFiles()!!.map { it.name })
    }

    @Test
    fun deadlineAppliesToTheWholeTransfer() = runBlocking {
        val target = temporary.newFile("timeout.bin")
        target.writeText("keep")
        val input = PatternStream(100)
        var now = 0L
        var calls = 0
        val result = ShellFileTransfer.write(target.path, input, "644", { command, _ ->
            calls++
            execute(command).also { now = 60_001L }
        }, nowMillis = { now })
        assertFalse(result.ok)
        assertEquals(124, result.code)
        assertEquals(2, calls) // Prepare and cleanup, with no late append or commit.
        assertEquals("keep", target.readText())
        assertEquals(1, input.closes)
    }

    @Test
    fun directoryAndSymlinkToDirectoryAreRejectedWithoutMovingAFileInside() = runBlocking {
        val directory = temporary.newFolder("destination")
        val link = File(temporary.root, "directory-link")
        java.nio.file.Files.createSymbolicLink(link.toPath(), directory.toPath())
        for (target in listOf(directory, link)) {
            val input = PatternStream(100)
            val result = ShellFileTransfer.write(target.path, input, "644", { command, _ -> execute(command) })
            assertFalse(result.ok)
            assertTrue(directory.listFiles()!!.isEmpty())
            assertEquals(1, input.closes)
        }
        assertEquals(setOf(directory.name, link.name), temporary.root.listFiles()!!.map { it.name }.toSet())
    }

    @Test
    fun closeFailureAfterCommitIsReportedWithoutLosingTheCommittedState() = runBlocking {
        val target = temporary.newFile("close-failure.bin")
        val input = object : java.io.ByteArrayInputStream("written".toByteArray()) {
            override fun close() { throw IOException("close failed") }
        }
        val result = ShellFileTransfer.write(target.path, input, "644", { command, _ -> execute(command) })
        assertFalse(result.ok)
        assertEquals(0, result.code)
        assertTrue(result.err!!.contains("文件已写入"))
        assertEquals("written", target.readText())
    }

    @Test
    fun unknownCommitIsNotRetriedEvenWhenItActuallyReplacedTheDestination() = runBlocking {
        val target = temporary.newFile("unknown-commit.bin")
        target.writeText("old")
        var calls = 0
        val result = ShellFileTransfer.write(target.path, "new".byteInputStream(), "644", { command, _ ->
            calls++
            execute(command)
            if (calls == 3) ShellFileTransfer.Result(resultUnknown = true) else ShellFileTransfer.Result()
        })
        assertFalse(result.ok)
        assertTrue(result.resultUnknown)
        assertTrue(result.err != null)
        assertEquals("new", target.readText())
        assertEquals(3, calls)
    }

    @Test
    fun cancellationDuringCommitClosesInputWithoutAnAdditionalCommand() = runBlocking {
        val target = temporary.newFile("cancelled-commit.bin")
        val input = PatternStream(100)
        var calls = 0
        var cancelled = false
        try {
            ShellFileTransfer.write(target.path, input, "644", { command, _ ->
                calls++
                val result = execute(command)
                if (calls == 3) throw CancellationException("cancelled during commit") else result
            })
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertEquals(100L, target.length())
        assertEquals(3, calls)
        assertEquals(1, input.closes)
    }
}
