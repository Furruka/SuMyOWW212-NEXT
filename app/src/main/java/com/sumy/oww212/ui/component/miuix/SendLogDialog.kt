package com.sumy.oww212.ui.component.miuix

import com.sumy.oww212.ui.theme.AppDialogDensity
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sumy.oww212.BuildConfig
import com.sumy.oww212.R
import com.sumy.oww212.ui.component.dialog.LoadingDialogHandle
import com.sumy.oww212.ui.util.getBugreportFile
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Composable
fun SendLogDialog(
    show: Boolean,
    onDismissRequest: () -> Unit,
    loadingDialog: LoadingDialogHandle,
) {
    val context = LocalContext.current
    val compact = LocalConfiguration.current.screenHeightDp < 480
    val windowSize = LocalWindowInfo.current.containerSize
    val pageDensity = LocalDensity.current
    val maxDialogHeight = (with(pageDensity) { windowSize.height.toDp() } -
        if (compact) 24.dp else 48.dp).coerceAtLeast(1.dp)
    val scope = rememberCoroutineScope()
    val logSavedText = stringResource(R.string.log_saved)
    val sendLogText = stringResource(R.string.send_log)
    val logActionFailedText = stringResource(R.string.log_action_failed)
    val exportBugreportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/gzip")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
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
                Toast.makeText(context, logSavedText, Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(context, logActionFailedText, Toast.LENGTH_LONG).show()
            } finally {
                loadingDialog.hide()
            }
        }
    }
    AppDialogDensity { OverlayDialog(
        show = show,
        onDismissRequest = onDismissRequest,
        insideMargin = DpSize(0.dp, 0.dp),
        content = {
            CompositionLocalProvider(LocalDensity provides pageDensity) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxDialogHeight)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = if (compact) 12.dp else 24.dp, bottom = if (compact) 4.dp else 12.dp),
                        text = stringResource(R.string.send_log),
                        fontSize = if (compact) MiuixTheme.textStyles.body1.fontSize else MiuixTheme.textStyles.title4.fontSize,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        color = colorScheme.onSurface
                    )
                    ArrowPreference(
                        title = stringResource(id = R.string.save_log),
                        startAction = {
                            Icon(
                                Icons.Rounded.Save,
                                contentDescription = null,
                                modifier = Modifier.padding(end = if (compact) 8.dp else 16.dp),
                                tint = colorScheme.onSurface
                            )
                        },
                        onClick = {
                            val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH_mm")
                            val current = LocalDateTime.now().format(formatter)
                            try {
                                exportBugreportLauncher.launch("SuMyOWW212_bugreport_${current}.txt.gz")
                                onDismissRequest()
                            } catch (_: Exception) {
                                Toast.makeText(context, logActionFailedText, Toast.LENGTH_LONG).show()
                            }
                        },
                        insideMargin = PaddingValues(
                            horizontal = if (compact) 12.dp else 24.dp,
                            vertical = if (compact) 6.dp else 12.dp,
                        )
                    )
                    ArrowPreference(
                        title = stringResource(id = R.string.send_log),
                        startAction = {
                            Icon(
                                Icons.Rounded.Share,
                                contentDescription = null,
                                modifier = Modifier.padding(end = if (compact) 8.dp else 16.dp),
                                tint = colorScheme.onSurface
                            )
                        },
                        onClick = {
                            scope.launch {
                                onDismissRequest()
                                try {
                                    val bugreport = loadingDialog.withLoading {
                                        withContext(Dispatchers.IO) {
                                            getBugreportFile(context)
                                        }
                                    }

                                    val uri: Uri =
                                        FileProvider.getUriForFile(
                                            context,
                                            "${BuildConfig.APPLICATION_ID}.fileprovider",
                                            bugreport
                                        )

                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        setDataAndType(uri, "application/gzip")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }

                                    context.startActivity(
                                        Intent.createChooser(
                                            shareIntent,
                                            sendLogText
                                        )
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    Toast.makeText(context, logActionFailedText, Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        insideMargin = PaddingValues(
                            horizontal = if (compact) 12.dp else 24.dp,
                            vertical = if (compact) 6.dp else 12.dp,
                        )
                    )
                    TextButton(
                        text = stringResource(id = android.R.string.cancel),
                        onClick = {
                            onDismissRequest()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = if (compact) 4.dp else 12.dp, bottom = if (compact) 8.dp else 24.dp)
                            .padding(horizontal = if (compact) 12.dp else 24.dp)
                    )
                }
            }
        }
    ) }
}
