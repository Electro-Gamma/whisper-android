package com.whispercppdemo.ui.main

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.whispercppdemo.models.ModelEntry
import com.whispercppdemo.models.ModelStorage

@Composable
fun ModelsTab(viewModel: MainScreenViewModel) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val legacyStoragePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refresh() }
    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importModel(uri)
        }
    }
    var toDelete by remember { mutableStateOf<ModelEntry?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Panel {
            SectionTitle("Model storage")
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Download/" + ModelStorage.FOLDER_NAME,
                style = MaterialTheme.typography.titleSmall,
                color = scheme.primary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Models are stored here once and reused by every new build of the app. " +
                    "You can also copy your own ggml-*.bin files into this folder.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            if (!viewModel.hasStorageAccess) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "File access is needed to read and write that folder.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + context.packageName)
                        )
                        try {
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                        }
                    } else {
                        legacyStoragePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    }
                }) {
                    Text("Allow file access")
                }
            } else {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    enabled = viewModel.modelActionsEnabled && viewModel.downloadingModel == null
                ) {
                    Text("Select a model file...")
                }
                val importing = viewModel.importingModel
                if (importing != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Importing " + importing + "...",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    if (viewModel.downloadProgress >= 0f) {
                        LinearProgressIndicator(
                            progress = viewModel.downloadProgress,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        if (viewModel.hasStorageAccess) {
            viewModel.models.forEach { entry ->
                ModelCard(entry, viewModel, onDelete = { toDelete = entry })
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }

    toDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Delete model?") },
            text = {
                Text(entry.title + " will be removed from Download/" + ModelStorage.FOLDER_NAME + ". You can download or import it again later.")
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteModel(entry.fileName)
                    toDelete = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { toDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ModelCard(entry: ModelEntry, viewModel: MainScreenViewModel, onDelete: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val isLoaded = viewModel.loadedModel == entry.fileName
    val isLoading = viewModel.loadingModel == entry.fileName
    val isDownloading = viewModel.downloadingModel == entry.fileName
    val details = if (entry.installed) {
        entry.details + " - " + (entry.sizeBytes / 1_000_000) + " MB on disk"
    } else {
        entry.details
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = scheme.surface,
        border = if (isLoaded) BorderStroke(1.5.dp, scheme.primary) else BorderStroke(1.dp, scheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface
                    )
                    Text(
                        text = details,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                if (isLoaded) {
                    Pill("In use", scheme.primary)
                } else if (entry.installed) {
                    Pill("Installed", scheme.secondary)
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            if (isDownloading) {
                if (viewModel.downloadProgress >= 0f) {
                    LinearProgressIndicator(
                        progress = viewModel.downloadProgress,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (viewModel.downloadProgress >= 0f) {
                            "Downloading... " + (viewModel.downloadProgress * 100).toInt() + "%"
                        } else {
                            "Downloading..."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    TextButton(onClick = { viewModel.cancelDownload() }) { Text("Cancel") }
                }
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (entry.installed) {
                        Button(
                            onClick = { viewModel.loadModel(entry.fileName) },
                            enabled = viewModel.modelActionsEnabled && !isLoaded
                        ) {
                            Text(
                                if (isLoaded) {
                                    "Loaded"
                                } else if (isLoading) {
                                    "Loading..."
                                } else {
                                    "Load"
                                }
                            )
                        }
                        if (!isLoaded) {
                            TextButton(
                                onClick = onDelete,
                                enabled = viewModel.modelActionsEnabled
                            ) {
                                Text("Delete", color = scheme.error)
                            }
                        }
                    } else {
                        Button(
                            onClick = { viewModel.downloadModel(entry.fileName) },
                            enabled = viewModel.downloadingModel == null && viewModel.importingModel == null
                        ) { Text("Download") }
                    }
                }
            }
        }
    }
}
