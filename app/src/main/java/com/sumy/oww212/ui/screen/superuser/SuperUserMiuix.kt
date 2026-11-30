package com.sumy.oww212.ui.screen.superuser

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sumy.oww212.R
import top.yukonga.miuix.kmp.basic.Text as NativeText
import top.yukonga.miuix.kmp.basic.Icon as NativeIcon
import top.yukonga.miuix.kmp.basic.IconButton as NativeIconButton
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun SuperUserMiuix(
    state: TerminalUiState,
    actions: TerminalActions,
    bottomInnerPadding: Dp,
    listState: LazyListState,
) {
    val colors = MiuixTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val identityColor = colors.onBackground.copy(alpha = if (state.busy) 0.38f else 1f)
    val outputActionColor = colors.onBackground.copy(alpha = if (state.lines.isEmpty()) 0.38f else 1f)
    Column(
        modifier = Modifier.fillMaxSize().background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .navigationBarsPadding().imePadding()
            .padding(bottom = if (keyboardOpen) 0.dp else bottomInnerPadding),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NativeIconButton(onClick = actions.onBack, modifier = Modifier.size(44.dp)) {
                NativeIcon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = colors.onBackground)
            }
            NativeText(
                text = stringResource(R.string.terminal), color = colors.onBackground,
                fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            NativeIconButton(onClick = actions.onId, enabled = !state.busy, modifier = Modifier.size(44.dp)) {
                NativeIcon(TerminalToolbarIcons.Identity, "查看当前身份（id）",
                    modifier = Modifier.size(24.dp), tint = identityColor)
            }
            NativeIconButton(onClick = actions.onClear, enabled = state.lines.isNotEmpty(), modifier = Modifier.size(44.dp)) {
                NativeIcon(TerminalToolbarIcons.Clear, "清空输出",
                    modifier = Modifier.size(24.dp), tint = outputActionColor)
            }
            NativeIconButton(
                onClick = { clipboard.setText(AnnotatedString(state.lines.joinToString("\n") { it.text })) },
                enabled = state.lines.isNotEmpty(), modifier = Modifier.size(44.dp),
            ) {
                NativeIcon(TerminalToolbarIcons.Copy, "复制输出",
                    modifier = Modifier.size(24.dp), tint = outputActionColor)
            }
        }
        if (!keyboardOpen) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NativeText(
                    text = if (state.busy) "执行中" else if (state.rootOk) "ROOT" else "Shell",
                    color = if (state.rootOk) colors.primary else colors.onSurfaceVariantSummary,
                    fontSize = 11.sp, maxLines = 1,
                )
                NativeText(
                    text = state.envText, color = colors.onSurfaceVariantSummary, fontSize = 11.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
            }
        }
        MiuixTerminalOutput(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp)) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp)) {
                if (state.lines.isEmpty()) {
                    item(key = "empty") {
                        NativeText("输入命令开始使用。", color = colors.onSurfaceVariantSummary, fontSize = 12.sp)
                    }
                }
                items(state.lines, key = { it.id }, contentType = { "terminal-line" }) { line ->
                    val color = when (line.kind) {
                        TermLine.Kind.CMD -> colors.primary
                        TermLine.Kind.ERR -> colors.error
                        TermLine.Kind.INFO -> colors.onSurfaceVariantSummary
                        TermLine.Kind.OUT -> colors.onSurface
                    }
                    SelectionContainer {
                        NativeText(
                            text = line.text, color = color, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(vertical = 1.dp),
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiuixTerminalField(state.input, actions.onInput, actions.onRun, Modifier.weight(1f))
            MiuixTerminalRun(state, actions.onRun)
        }
    }
}

@Composable
private fun MiuixTerminalOutput(modifier: Modifier, content: @Composable () -> Unit) {
    Card(modifier = modifier) { content() }
}

@Composable
private fun MiuixTerminalField(value: String, onInput: (String) -> Unit, onRun: () -> Unit, modifier: Modifier) {
    TextField(
        value = value, onValueChange = onInput, modifier = modifier, singleLine = true,
        label = "输入命令", useLabelAsPlaceholder = true,
        textStyle = MiuixTheme.textStyles.main.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Send,
        ),
        keyboardActions = KeyboardActions(onSend = { onRun() }),
    )
}

@Composable
private fun MiuixTerminalRun(state: TerminalUiState, onRun: () -> Unit) {
    TextButton(
        text = if (state.busy) "…" else stringResource(R.string.terminal_run),
        onClick = onRun, enabled = !state.busy && state.input.isNotBlank(),
        colors = ButtonDefaults.textButtonColorsPrimary(),
        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
    )
}
