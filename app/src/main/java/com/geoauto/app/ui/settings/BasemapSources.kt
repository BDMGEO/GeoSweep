package com.geoauto.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.geoauto.app.AppServicesContainer
import com.geoauto.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
@Suppress("FunctionNaming", "CyclomaticComplexMethod")
internal fun BasemapSources() {
    if (!AppServicesContainer.isInitialized) return
    val store = AppServicesContainer.basemapStore
    val selection by store.options.collectAsState()
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text(stringResource(R.string.basemap_sources)) }
    if (!open) return
    val scope = rememberCoroutineScope()
    var fallback by remember { mutableStateOf(selection.fallback) }
    var remote by remember { mutableStateOf(selection.archive.takeIf { it.startsWith("https:") }.orEmpty()) }
    var keepFile by remember { mutableStateOf(selection.archive.startsWith("file:")) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            try {
                action()
                open = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform { store.importArchive(uri) }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) open = false },
        title = { Text(stringResource(R.string.basemap_sources)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.basemap_help))
                OutlinedTextField(fallback, { fallback = it }, enabled = !busy, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.basemap_backup)) })
                OutlinedTextField(remote, { remote = it }, enabled = !busy, singleLine = true,
                    modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.basemap_archive)) })
                if (keepFile) Text(stringResource(R.string.basemap_imported))
                selection.metadata?.attribution?.takeIf { it.isNotBlank() }?.let { Text(it) }
                Text(stringResource(R.string.basemap_file_help))
                TextButton(enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) }) {
                    Text(stringResource(R.string.basemap_import))
                }
                if (keepFile || remote.isNotBlank()) {
                    TextButton(enabled = !busy, onClick = { keepFile = false; remote = "" }) {
                        Text(stringResource(R.string.basemap_reset))
                    }
                }
                if (busy) Text(stringResource(R.string.basemap_busy))
                if (failed) Text(stringResource(R.string.basemap_failed))
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = { perform { store.configure(fallback, remote, keepFile) } }) {
                Text(stringResource(R.string.basemap_apply))
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = { open = false }) { Text(stringResource(android.R.string.cancel)) }
        }
    )
}
