package com.ozkan.altyazi.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ozkan.altyazi.R
import com.ozkan.altyazi.tv.TvLink
import com.ozkan.altyazi.tv.VitPairError
import com.ozkan.altyazi.tv.VitTv
import com.ozkan.altyazi.tv.VitTvDevice
import com.ozkan.altyazi.ui.theme.AppColors
import kotlinx.coroutines.launch

/**
 * Connects a Google TV / Android TV that runs the VI Translator TV app: pick the TV found on the
 * Wi-Fi (or type its address), type the 6-digit code it shows, connect. [onEnableServer] turns the
 * subtitle server on first, so the TV can load the overlay page straight away.
 */
@Composable
fun VitTvDialog(tv: TvLink, onEnableServer: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val paired by tv.vitTvs.collectAsState()
    val connected by tv.connected.collectAsState()
    var found by remember { mutableStateOf<List<VitTvDevice>?>(null) }
    var host by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    var ok by remember { mutableStateOf(false) }
    var scan by remember { mutableStateOf(0) }

    // Refreshes the "TV last seen" status every 2 s.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(2000)
            now = System.currentTimeMillis()
        }
    }

    LaunchedEffect(scan) {
        found = null
        val list = tv.findVitTvs()
        found = list
        if (host.isBlank()) list.firstOrNull()?.let { host = it.host }
    }

    Dialog(onDismissRequest = { if (!working) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(28.dp), color = AppColors.SurfaceHigh, modifier = Modifier.widthIn(max = 560.dp).padding(16.dp).imePadding()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Tv, null, tint = AppColors.Primary)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.vit_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss, enabled = !working) { Icon(Icons.Rounded.Close, stringResource(R.string.action_close)) }
                }
                Text(stringResource(R.string.vit_body), style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary)

                if (paired.isNotEmpty()) {
                    Text(stringResource(R.string.vit_paired), style = MaterialTheme.typography.titleMedium)
                    paired.forEach { p ->
                        Surface(shape = RoundedCornerShape(14.dp), color = AppColors.Surface) {
                            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.name, style = MaterialTheme.typography.titleMedium)
                                    Text(p.host, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
                                    // Whether this TV's overlay is actually asking the phone (every 10 s while it runs).
                                    val seen = tv.lastSeen(p)?.let { ((now - it) / 1000).coerceAtLeast(0) }
                                    val polling = tv.serverRunning && seen != null && seen <= 25
                                    // Green only while the subtitle page on the TV holds its stream open.
                                    val showing = polling && connected > 0
                                    val status = when {
                                        !tv.serverRunning -> stringResource(R.string.vit_status_server_off)
                                        showing -> stringResource(R.string.vit_status_seen, seen!!.toInt())
                                        polling -> stringResource(R.string.vit_status_no_page)
                                        else -> stringResource(R.string.vit_status_never)
                                    }
                                    Text(
                                        status,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = when { showing -> AppColors.Success; polling -> AppColors.Accent; else -> AppColors.Danger },
                                    )
                                }
                                IconButton(onClick = { tv.removeVitTv(p) }) { Icon(Icons.Rounded.Delete, stringResource(R.string.vit_remove)) }
                            }
                        }
                    }
                }

                if (paired.isNotEmpty()) {
                    var testSent by remember { mutableStateOf<Boolean?>(null) }
                    OutlinedButton(onClick = { testSent = tv.sendTest() }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Subtitles, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.vit_test))
                    }
                    testSent?.let {
                        Text(
                            stringResource(if (it) R.string.vit_test_sent else R.string.vit_status_server_off),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (it) AppColors.TextSecondary else AppColors.Danger,
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.vit_found), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { scan++ }, enabled = found != null && !working) { Icon(Icons.Rounded.Refresh, stringResource(R.string.vit_rescan)) }
                }
                when (val list = found) {
                    null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.vit_searching), color = AppColors.TextSecondary)
                    }
                    else -> if (list.isEmpty()) {
                        Text(stringResource(R.string.vit_none), style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary)
                    } else list.forEach { f ->
                        Surface(
                            onClick = { host = f.host },
                            shape = RoundedCornerShape(14.dp),
                            color = if (host == f.host) AppColors.PrimaryDeep else AppColors.Surface,
                        ) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                                Text(f.name, style = MaterialTheme.typography.titleMedium)
                                Text(f.host, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = host, onValueChange = { host = it.trim(); message = null },
                    label = { Text(stringResource(R.string.vit_host)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = code, onValueChange = { v -> code = v.filter(Char::isDigit).take(6); message = null },
                    label = { Text(stringResource(R.string.vit_code)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth(),
                )
                message?.let { Text(stringResource(it), color = if (ok) AppColors.Success else AppColors.Danger, style = MaterialTheme.typography.bodyMedium) }

                Button(
                    onClick = {
                        working = true; message = null
                        onEnableServer()
                        scope.launch {
                            val result = tv.pairVitTv(host, code)
                            working = false
                            ok = result.isSuccess
                            message = if (result.isSuccess) {
                                code = ""
                                R.string.vit_ok
                            } else when ((result.exceptionOrNull() as? VitTv.PairException)?.error) {
                                VitPairError.WRONG_CODE -> R.string.vit_err_code
                                VitPairError.NEW_CODE -> R.string.vit_err_new_code
                                VitPairError.NO_NETWORK -> R.string.vit_err_network
                                else -> R.string.vit_err_unreachable
                            }
                        }
                    },
                    enabled = !working && host.isNotBlank() && code.length == 6,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    if (working) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text(stringResource(R.string.vit_connect))
                }
                Text(stringResource(R.string.vit_overlay_hint), style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
            }
        }
    }
}
