package com.sumy.oww212.ui.screen.superuser

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sumy.oww212.root.RootStatusRepo
import com.sumy.oww212.root.TerminalEnv
import com.sumy.oww212.ui.LocalUiMode
import com.sumy.oww212.ui.UiMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.ArrayDeque

/** Identity stays stable as the oldest rows are trimmed from the display. */
data class TermLine(val id: Long, val text: String, val kind: Kind) {
    enum class Kind { CMD, OUT, ERR, INFO }
}

private class TerminalLineIds(var next: Long = 0L)

/** Read only the final display window instead of allocating every output row. */
private fun terminalTail(text: String): List<String> {
    val tail = ArrayDeque<String>(300)
    var end = text.length
    while (end >= 0 && tail.size < 300) {
        val separator = text.lastIndexOf('\n', end - 1)
        val start = separator + 1
        if (start == end) {
            tail.addFirst("")
        } else {
            var chunkEnd = end
            var chunkStart = start + ((end - start - 1) / 200) * 200
            while (chunkStart >= start && tail.size < 300) {
                tail.addFirst(text.substring(chunkStart, chunkEnd))
                chunkEnd = chunkStart
                chunkStart -= 200
            }
        }
        if (separator < 0) break
        end = separator
    }
    return tail.toList()
}

/** Shared execution; presentation is chosen from the user's actual UI mode. */
@Composable
fun TerminalPager(bottomInnerPadding: Dp, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val readyFlow = remember { RootStatusRepo.state.map { it.ready }.distinctUntilChanged() }
    val rootOk by readyFlow.collectAsStateWithLifecycle(initialValue = false)
    val ids = remember { TerminalLineIds() }
    var input by remember { mutableStateOf("") }
    var lines by remember { mutableStateOf<List<TermLine>>(emptyList()) }
    var envText by remember { mutableStateOf("正在检查环境…") }
    var busy by remember { mutableStateOf(false) }

    fun publish(chunk: List<String>, kind: TermLine.Kind) {
        var next = ids.next
        val added = chunk.map { TermLine(next++, it, kind) }
        ids.next = next
        lines = (lines + added).takeLast(300)
    }

    suspend fun append(text: String, kind: TermLine.Kind) {
        val chunk = withContext(Dispatchers.Default) { terminalTail(text) }
        publish(chunk, kind)
    }

    LaunchedEffect(Unit) {
        try {
            val env = TerminalEnv.ensure(ctx)
            envText = env.message
            append("[env] " + env.message, if (env.ok) TermLine.Kind.INFO else TermLine.Kind.ERR)
            if (env.ok) append("[env] " + TerminalEnv.BIN + " 已加入 PATH", TermLine.Kind.INFO)
            append("输入命令并执行，或点上方 id 查看当前身份。", TermLine.Kind.INFO)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            envText = "环境检查失败"
            append("[env] " + (error.message ?: "环境检查失败"), TermLine.Kind.ERR)
        }
    }

    // Row count remains 300 after trimming, but the final ID still advances.
    LaunchedEffect(lines.lastOrNull()?.id) {
        if (lines.isNotEmpty()) listState.scrollToItem(lines.lastIndex)
    }

    fun run(cmd: String) {
        val command = cmd.trim()
        if (command.isEmpty() || busy) return
        busy = true
        keyboard?.hide()
        focusManager.clearFocus()
        publish(listOf("$ " + command), TermLine.Kind.CMD)
        input = ""
        scope.launch {
            try {
                val (chunk, kind) = withContext(Dispatchers.IO) {
                    val out = TerminalEnv.exec(command, rootOk)
                    val kind = if (out.contains("permission denied", true) || out.contains("not found", true) ||
                        out.contains("无法", true) || out.contains("失败", true)
                    ) TermLine.Kind.ERR else TermLine.Kind.OUT
                    terminalTail(out) to kind
                }
                publish(chunk, kind)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                append(error.message ?: "命令执行失败", TermLine.Kind.ERR)
            } finally {
                busy = false
            }
        }
    }

    val state = TerminalUiState(lines, input, envText, rootOk, busy)
    val actions = TerminalActions(
        onInput = { input = it },
        onRun = { run(input) },
        onId = { run("id") },
        onClear = { lines = emptyList() },
        onBack = onBack,
    )
    when (LocalUiMode.current) {
        UiMode.Material -> SuperUserMaterial(state, actions, bottomInnerPadding, listState)
        UiMode.Miuix -> SuperUserMiuix(state, actions, bottomInnerPadding, listState)
    }
}

data class TerminalUiState(
    val lines: List<TermLine>,
    val input: String,
    val envText: String,
    val rootOk: Boolean,
    val busy: Boolean,
)

data class TerminalActions(
    val onInput: (String) -> Unit,
    val onRun: () -> Unit,
    val onId: () -> Unit,
    val onClear: () -> Unit,
    val onBack: () -> Unit,
)
