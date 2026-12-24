package com.flowdm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { LibraryHeader(completed.size, totalBytes) }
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
                    SectionTitle(
                        "${completed.size} saved file${if (completed.size == 1) "" else "s"}",
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { vm.clearCompletedDownloads() }) {
                        Text("Clear list", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Text(
                        "Files live in Downloads/FlowDM. Clearing the list doesn't delete them.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 17.sp,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { openSystemDownloads(context) }) {
                        Text("Open folder", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryHeader(count: Int, totalBytes: Long) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(FlowMint, FlowTeal))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Folder,
                contentDescription = null,
                tint = InkOnAccent,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text("Library", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            Text(
                when {
                    count == 0 -> "Completed downloads appear here"
                    totalBytes > 0L -> "$count file${if (count == 1) "" else "s"} • ${Formatters.formatBytes(totalBytes)}"
                    else -> "$count file${if (count == 1) "" else "s"} saved"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        StatusPill(
            text = "Downloads/FlowDM",
            color = FlowTeal
        )
    }
}

@Composable
private fun LibraryLocationCard(onOpenDownloads: () -> Unit) {
    FlowCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = FlowTeal,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Where files are saved",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "Download/FlowDM — nested Gofile folders keep their structure.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 17.sp
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(
            onClick = onOpenDownloads,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.height(42.dp),
            contentPadding = PaddingValues(horizontal = 14.dp)
        ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Open Downloads", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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

    FlowCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Surface(
                shape = CircleShape,
                color = FlowMint.copy(alpha = 0.16f),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.InsertDriveFile,
                        contentDescription = null,
                        tint = FlowMint,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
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
                        tint = FlowMint,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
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
        ActionChip(
            icon = Icons.Rounded.OpenInNew,
            label = "Open file",
            onClick = onOpen,
            container = FlowTeal.copy(alpha = 0.18f),
            contentColor = MaterialTheme.colorScheme.primary
        )
    }
}
