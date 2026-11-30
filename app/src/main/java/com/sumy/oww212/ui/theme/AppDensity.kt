package com.sumy.oww212.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * 全局页面缩放系数。MainActivity 会把它设为 pageScale * 0.75f。
 *
 * 独立 Dialog 窗口默认拿的是系统 density，不会继承 MainActivity 的
 * LocalDensity。窗口内容内部使用 rememberDialogDensity() 取这里的系数。
 * 同一 Scaffold 内的 Overlay 则继续继承所在宿主的 density。
 */
object AppDensity {
    var multiplier by mutableFloatStateOf(0.75f)
}

/**
 * Dialog 专用 density：
 * - 以系统 displayMetrics 为基准，乘 pageScale * 0.75；
 * - 不读取当前 LocalDensity，避免在已经缩放的主 Composition 里二次缩放。
 */
@Composable
fun rememberDialogDensity(): Density {
    val context = LocalContext.current
    val metrics = remember(context) { context.resources.displayMetrics }
    val multiplier = AppDensity.multiplier
    return remember(metrics.density, metrics.scaledDensity, multiplier) {
        Density(
            density = metrics.density * multiplier,
            fontScale = if (metrics.density > 0f) metrics.scaledDensity / metrics.density else 1f,
        )
    }
}

/** 在独立窗口的 content 内调用，覆盖标题、正文和按钮所在的完整布局。 */
@Composable
fun AppDialogDensity(content: @Composable () -> Unit) {
    val density = rememberDialogDensity()
    CompositionLocalProvider(LocalDensity provides density) {
        content()
    }
}
