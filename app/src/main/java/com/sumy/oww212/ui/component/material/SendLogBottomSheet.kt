package com.sumy.oww212.ui.component.material

import com.sumy.oww212.ui.theme.AppDialogDensity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import top.yukonga.miuix.kmp.nav.gesture.WindowNavigationEventBridge
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sumy.oww212.BuildConfig
import com.sumy.oww212.R
import com.sumy.oww212.ui.component.dialog.rememberLoadingDialog
import com.sumy.oww212.ui.util.getBugreportFile
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private tailrec fun Context.findComponentActivity(): ComponentActivity? {
    return when (this) {
        is ComponentActivity -> this
        is ContextWrapper -> baseContext.findComponentActivity()
        else -> null
    }
}

@Composable
fun SendLogBottomSheet(
    onDismiss: () -> Unit,
    snackbarHostState: SnackbarHostState,
) {
    val context = LocalContext.current
    val compact = LocalConfiguration.current.screenHeightDp < 480
    val windowSize = LocalWindowInfo.current.containerSize
    val pageDensity = LocalDensity.current
    val maxDialogHeight = with(pageDensity) { windowSize.height.toDp() - 24.dp }.coerceAtLeast(1.dp)
    val activity = context.findComponentActivity()
    val logSaved = stringResource(R.string.log_saved)
    val sendLog = stringResource(R.string.send_log)
    val logActionFailed = stringResource(R.string.log_action_failed)
    val loadingDialog = rememberLoadingDialog()
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    val scope = rememberCoroutineScope()
    val dismiss = {
        scope.launch { sheetState.hide() }
        onDismiss()
    }

    val exportBugreportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/gzip")
    ) { uri: Uri? ->
        if (uri == null) {
            dismiss()
            return@rememberLauncherForActivityResult
        }
        val lifecycleScope = activity?.lifecycleScope ?: scope
        lifecycleScope.launch {
            loadingDialog.show()
            try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: error("Unable to open log destination")
                    output.use {
                        getBugreportFile(context).inputStream().use { input ->
                            input.copyTo(output)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(context, logActionFailed, Toast.LENGTH_LONG).show()
                return@launch
            } finally {
                loadingDialog.hide()
            }
            dismiss()
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(logSaved)
        }
    }
    val onSaveLogs: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH_mm")
        val current = LocalDateTime.now().format(formatter)
        try {
            exportBugreportLauncher.launch("SuMyOWW212_bugreport_${current}.txt.gz")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Toast.makeText(context, logActionFailed, Toast.LENGTH_LONG).show()
        }
    }
    val onShareLogs: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.VirtualKey)
        scope.launch {
            try {
                val bugreport = loadingDialog.withLoading {
                    withContext(Dispatchers.IO) {
                        getBugreportFile(context)
                    }
                }

                val uri: Uri = FileProvider.getUriForFile(
                    context, "${BuildConfig.APPLICATION_ID}.fileprovider", bugreport
                )

                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    putExtra(Intent.EXTRA_STREAM, uri)
                    setDataAndType(uri, "application/gzip")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

                context.startActivity(
                    Intent.createChooser(
                        shareIntent, sendLog
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(context, logActionFailed, Toast.LENGTH_LONG).show()
            }
        }
    }
    if (compact) {
        Dialog(
            onDismissRequest = { dismiss() },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            AppDialogDensity {
            CompositionLocalProvider(LocalDensity provides pageDensity) {
                WindowNavigationEventBridge()
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .heightIn(max = maxDialogHeight),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(text = sendLog, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Row {
                            CompactLogAction(
                                modifier = Modifier.weight(1f),
                                onClick = onSaveLogs,
                                label = stringResource(R.string.save_log),
                                save = true,
                            )
                            Spacer(Modifier.width(12.dp))
                            CompactLogAction(
                                modifier = Modifier.weight(1f),
                                onClick = onShareLogs,
                                label = sendLog,
                                save = false,
                            )
                        }
                        TextButton(onClick = { dismiss() }) {
                            Text(stringResource(android.R.string.cancel))
                        }
                    }
                }
            }
        
            }}
    } else {
        AppDialogDensity { ModalBottomSheet(
            onDismissRequest = { dismiss() },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            content = {
                WindowNavigationEventBridge()
                Row(
                    modifier = Modifier
                        .padding(top = 16.dp, bottom = 32.dp)
                        .align(Alignment.CenterHorizontally)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FilledTonalIconButton(
                            modifier = Modifier.size(64.dp),
                            onClick = onSaveLogs) {
                            Icon(
                                Icons.Filled.Save,
                                contentDescription = stringResource(id = R.string.save_log),
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(id = R.string.save_log), textAlign = TextAlign.Center.also {
                                LineHeightStyle(
                                    alignment = LineHeightStyle.Alignment.Center, trim = LineHeightStyle.Trim.None
                                )
                            }
                        )
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FilledTonalIconButton(
                            modifier = Modifier.size(64.dp),
                            onClick = onShareLogs) {
                            Icon(
                                Icons.Filled.Share,
                                contentDescription = stringResource(id = R.string.send_log),
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(id = R.string.send_log), textAlign = TextAlign.Center.also {
                                LineHeightStyle(
                                    alignment = LineHeightStyle.Alignment.Center, trim = LineHeightStyle.Trim.None
                                )
                            })
                    }
                }
            }) }
    }
}

@Composable
private fun CompactLogAction(
    modifier: Modifier,
    onClick: () -> Unit,
    label: String,
    save: Boolean,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconButton(modifier = Modifier.size(48.dp), onClick = onClick) {
            Icon(if (save) Icons.Filled.Save else Icons.Filled.Share, contentDescription = label)
        }
        Spacer(Modifier.height(4.dp))
        Text(text = label, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}
