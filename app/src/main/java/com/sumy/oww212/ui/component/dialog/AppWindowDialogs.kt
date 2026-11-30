/*
 * Material dialog layout adapted from AndroidX Compose Material3.
 * Copyright 2021 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.sumy.oww212.ui.component.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.takeOrElse
import androidx.compose.ui.window.Dialog
import com.sumy.oww212.ui.theme.AppDialogDensity
import top.yukonga.miuix.kmp.basic.Scaffold as MiuixScaffold
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.utils.RemovePlatformDialogDefaultEffects
import top.yukonga.miuix.kmp.utils.WindowNavigationEventScope
import top.yukonga.miuix.kmp.utils.platformDialogProperties

/** Material's standard dialog layout, with density applied inside its platform window. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = AlertDialogDefaults.shape,
    paneTitle: String = "",
) {
    Dialog(onDismissRequest = onDismissRequest) {
        AppDialogDensity {
            WindowNavigationEventScope {
                Surface(
                    modifier = modifier
                        .sizeIn(minWidth = 280.dp, maxWidth = 560.dp)
                        .semantics { if (paneTitle.isNotEmpty()) this.paneTitle = paneTitle },
                    shape = shape,
                    color = AlertDialogDefaults.containerColor,
                    tonalElevation = AlertDialogDefaults.TonalElevation,
                ) {
                    Column(Modifier.padding(24.dp)) {
                        title?.let {
                            CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.titleContentColor) {
                                ProvideTextStyle(MaterialTheme.typography.headlineSmall) {
                                    Box(Modifier.padding(bottom = 16.dp)) { it() }
                                }
                            }
                        }
                        text?.let {
                            CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.textContentColor) {
                                ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                                    Box(Modifier.weight(1f, fill = false).padding(bottom = 24.dp)) { it() }
                                }
                            }
                        }
                        Box(Modifier.align(Alignment.End)) {
                            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) {
                                ProvideTextStyle(MaterialTheme.typography.labelLarge) {
                                    // Match Material3 1.5.0-alpha28: confirm is last horizontally
                                    // and first when stacked, while each button keeps its direction.
                                    val direction = LocalLayoutDirection.current
                                    val reversed = when (direction) {
                                        LayoutDirection.Ltr -> LayoutDirection.Rtl
                                        LayoutDirection.Rtl -> LayoutDirection.Ltr
                                    }
                                    val touchPadding = LocalMinimumInteractiveComponentSize.current
                                        .takeOrElse { 0.dp } - ButtonDefaults.MinHeight
                                    CompositionLocalProvider(LocalLayoutDirection provides reversed) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy((8.dp - touchPadding).coerceIn(0.dp, 8.dp)),
                                        ) {
                                            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                                                confirmButton()
                                                dismissButton?.invoke()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Keep Miuix's own complete dialog layout and animation inside a scaled window.
 * The local scaffold supplies only its overlay host; it draws no page background.
 */
@Composable
fun AppWindowDialog(
    show: Boolean,
    modifier: Modifier = Modifier,
    title: String? = null,
    onDismissRequest: (() -> Unit)? = null,
    onDismissFinished: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    var retainWindow by remember { mutableStateOf(false) }
    val latestShow by rememberUpdatedState(show)
    val latestOnDismissFinished by rememberUpdatedState(onDismissFinished)
    if (!show && !retainWindow) return

    DisposableEffect(Unit) {
        onDispose {
            // The window stays composed through Miuix's exit animation. This also
            // completes a close requested before its overlay content was mounted.
            if (!latestShow) latestOnDismissFinished?.invoke()
        }
    }
    Dialog(
        onDismissRequest = { onDismissRequest?.invoke() },
        properties = platformDialogProperties(),
    ) {
        AppDialogDensity {
            RemovePlatformDialogDefaultEffects()
            WindowNavigationEventScope {
                MiuixScaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                ) {
                    OverlayDialog(
                        show = show,
                        modifier = modifier,
                        title = title,
                        onDismissRequest = onDismissRequest,
                        onDismissFinished = { if (!latestShow) retainWindow = false },
                        renderInRootScaffold = false,
                    ) {
                        // This slot is composed only after Miuix's overlay is visible. A show
                        // cancelled before then needs no exit; an actual overlay must finish
                        // its own animation, including the system's animation duration scale.
                        DisposableEffect(Unit) {
                            retainWindow = true
                            onDispose {}
                        }
                        content()
                    }
                }
            }
        }
    }
}
