package com.flowdm.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowdm.app.data.DownloadItem
import com.flowdm.app.data.TaskState
import com.flowdm.app.util.Formatters

@Composable
fun LibraryScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val downloads by vm.downloads.collectAsState()
    val completed = downloads
        .filter { it.state == TaskState.COMPLETED }
        .sortedByDescending { it.completedAt ?: 0L }
    val totalBytes = completed.sumOf { it.size.coerceAtLeast(0L) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (completed.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Rounded.FolderOpen,
                    title = "Your library is empty",
                    subtitle = "Finished downloads are saved to Downloads/FlowDM and listed here. Start a Gofile or direct download from the Home tab."
                )
            }
            item {
                LibraryLocationCard(onOpenDownloads = { openSystemDownloads(context) })
            }
        } else {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${completed.size} saved file${if (completed.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (totalBytes > 0L) {
                            Text(
                                Formatters.formatBytes(totalBytes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    TextButton(onClick = { vm.clearCompletedDownloads() }) {
                        Text("Clear list")
                    }
                }
            }
            items(completed, key = { it.id }) { item ->
                LibraryCard(
                    item = item,
                    onOpen = { openDownloadedFile(context, item) },
                    onRemove = { vm.removeDownload(item.id) }
                )
            }
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                ) {
                    Text(
                        "Files live in Downloads/FlowDM. Clearing the list doesn't delete them.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { openSystemDownloads(context) }) {
                        Text("Open folder")
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryLocationCard(onOpenDownloads: () -> Unit) {
    SectionCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconContainer(Icons.Rounded.FolderOpen)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Storage location",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "Files are saved to Downloads/FlowDM. Nested Gofile folders keep their structure.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = onOpenDownloads) {
            Icon(
                Icons.Rounded.FolderOpen,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize)
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text("Open Downloads")
        }
    }
}

@Composable
private fun LibraryCard(
    item: DownloadItem,
    onOpen: () -> Unit,
    onRemove: () -> Unit
) {
    val folderPath = "Downloads/FlowDM/" + item.relativeDir.trim('/').let { if (it.isEmpty()) "" else "$it/" }
    val savedAt = item.completedAt?.let { Formatters.formatDate(it) }

    SectionCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            IconContainer(Icons.Rounded.InsertDriveFile)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    folderPath,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.DownloadDone,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    val meta = buildString {
                        if (item.size > 0L) append(Formatters.formatBytes(item.size))
                        if (savedAt != null) {
                            if (isNotEmpty()) append(" • ")
                            append(savedAt)
                        }
                    }
                    Text(
                        meta.ifBlank { "Saved" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            IconAction(
                icon = Icons.Rounded.DeleteOutline,
                contentDescription = "Remove from library list",
                onClick = onRemove
            )
        }
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = onOpen) {
            Icon(
                Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize)
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text("Open file")
        }
    }
}
