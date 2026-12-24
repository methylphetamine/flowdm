package com.flowdm.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.flowdm.app.data.TaskState
import com.flowdm.app.data.UploadFile
import com.flowdm.app.data.UploadJob
import com.flowdm.app.util.Formatters

@Composable
fun UploadScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val jobs by vm.uploads.collectAsState()
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) vm.enqueueUploads(uris)
    }

    val activeJobs = jobs.count { it.isActive }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { UploadHeader(activeJobs) }
        item {
            UploadPickerCard(onPick = { picker.launch(arrayOf("*/*")) })
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionTitle("Upload jobs", modifier = Modifier.weight(1f))
                StatusPill(
                    text = when {
                        activeJobs > 0 -> "$activeJobs active"
                        jobs.isNotEmpty() -> "${jobs.size} job${if (jobs.size == 1) "" else "s"}"
                        else -> "Idle"
                    },
                    color = if (activeJobs > 0) FlowTeal else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (jobs.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Rounded.CloudUpload,
                    title = "No uploads yet",
                    subtitle = "Pick files and FlowDM will upload them to a fresh public Gofile folder in the background, then give you a link to share. No Gofile account is required."
                )
            }
        } else {
            items(jobs, key = { it.id }) { job ->
                UploadJobCard(
                    job = job,
                    onPause = { vm.pauseUpload(job.id) },
                    onResume = { vm.resumeUpload(job.id) },
                    onRetry = { vm.retryUpload(job.id) },
                    onRemove = { vm.removeUpload(job.id) },
                    onCopy = { link -> copyLink(context, link) },
                    onShare = { link -> shareLink(context, link) }
                )
            }
        }
    }
}

@Composable
private fun UploadHeader(activeJobs: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(FlowBlue, FlowTeal))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.CloudUpload,
                contentDescription = null,
                tint = InkOnAccent,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text("Upload", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            Text(
                "Anonymous Gofile uploader",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        StatusPill(
            text = if (activeJobs > 0) "$activeJobs uploading" else "Ready",
            color = if (activeJobs > 0) FlowBlue else FlowMint
        )
    }
}

@Composable
private fun UploadPickerCard(onPick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF0B4A6F), Color(0xFF0E5F63), Color(0xFF172554))
                )
            )
            .padding(18.dp)
    ) {
        Column {
            Text(
                "Pick files.\nShare one link.",
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                lineHeight = 36.sp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "FlowDM creates a fresh public Gofile folder for each batch, uploads every file in the background, retries if the connection drops, and hands you the share link.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xBFFFFFFF),
                lineHeight = 20.sp
            )
            Spacer(Modifier.height(16.dp))
            GradientButton(
                text = "Choose files",
                onClick = onPick,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.CloudUpload
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Link,
                    contentDescription = null,
                    tint = Color(0xCCFFFFFF),
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "Anyone with the link can download. Keep going when you switch apps.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xBFFFFFFF),
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
private fun UploadJobCard(
    job: UploadJob,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit
) {
    val statusColor = when (job.state) {
        TaskState.QUEUED, TaskState.PAUSED -> FlowGold
        TaskState.RUNNING -> FlowBlue
        TaskState.COMPLETED -> FlowMint
        TaskState.FAILED -> FlowRose
        TaskState.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusText = when (job.state) {
        TaskState.QUEUED -> "Queued"
        TaskState.RUNNING -> "Uploading"
        TaskState.PAUSED -> "Paused"
        TaskState.COMPLETED -> "Ready to share"
        TaskState.FAILED -> "Needs attention"
        TaskState.CANCELLED -> "Cancelled"
    }
    val link = job.shareLink
    val active = job.isActive

    FlowCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        if (job.state == TaskState.COMPLETED) Icons.Rounded.Link else Icons.Rounded.CloudUpload,
                        contentDescription = null,
                        tint = FlowBlue,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    job.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                val summary = buildString {
                    append("${job.completedCount}/${job.files.size} file${if (job.files.size == 1) "" else "s"} done")
                    if (job.totalBytes > 0L) {
                        append(" • ${Formatters.formatBytes(job.totalBytes)}")
                    }
                }
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            StatusPill(statusText, statusColor)
        }

        Spacer(Modifier.height(12.dp))
        FlowProgress(
            progress = job.progress,
            indeterminate = job.state == TaskState.RUNNING && job.files.any { it.state == TaskState.RUNNING && it.size <= 0L },
            modifier = Modifier.fillMaxWidth().height(7.dp),
            color = FlowBlue
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val detail = when {
                job.state == TaskState.QUEUED -> "Waiting for the background uploader"
                job.state == TaskState.RUNNING && job.knownBytes > 0L ->
                    "${Formatters.formatBytes(job.knownBytes)} of ${Formatters.formatBytes(job.totalBytes)} sent"
                job.state == TaskState.RUNNING -> "Sending files to Gofile…"
                job.state == TaskState.PAUSED -> "Paused — tap Resume to continue"
                job.state == TaskState.COMPLETED -> "Hosted in a public Gofile folder"
                else -> "Tap Retry to upload again"
            }
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (job.state == TaskState.RUNNING && job.totalBytes > 0L) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "${(job.progress * 100f).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = FlowBlue,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (job.state == TaskState.FAILED && !job.error.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    job.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    lineHeight = 17.sp
                )
            }
        }

        if (!link.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        if (job.files.size > 1) "Folder share link" else "File share link",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        link,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionChip(
                            icon = Icons.Rounded.ContentCopy,
                            label = "Copy link",
                            onClick = { onCopy(link) },
                            container = FlowTeal.copy(alpha = 0.18f),
                            contentColor = MaterialTheme.colorScheme.primary
                        )
                        ActionChip(
                            icon = Icons.Rounded.Share,
                            label = "Share",
                            onClick = { onShare(link) }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        JobFileList(job.files)

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                active -> {
                    ActionChip(
                        icon = Icons.Rounded.Pause,
                        label = "Pause",
                        onClick = onPause
                    )
                    Spacer(Modifier.weight(1f))
                    IconAction(Icons.Rounded.Close, "Cancel upload job", onRemove)
                }
                job.state == TaskState.PAUSED -> {
                    ActionChip(
                        icon = Icons.Rounded.PlayArrow,
                        label = "Resume",
                        onClick = onResume,
                        container = FlowTeal.copy(alpha = 0.18f),
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.weight(1f))
                    IconAction(Icons.Rounded.DeleteOutline, "Remove upload job", onRemove)
                }
                job.state == TaskState.FAILED -> {
                    ActionChip(
                        icon = Icons.Rounded.Refresh,
                        label = "Retry",
                        onClick = onRetry,
                        container = FlowTeal.copy(alpha = 0.18f),
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.weight(1f))
                    IconAction(Icons.Rounded.DeleteOutline, "Remove upload job", onRemove)
                }
                else -> {
                    Spacer(Modifier.weight(1f))
                    IconAction(Icons.Rounded.DeleteOutline, "Remove upload job", onRemove)
                }
            }
        }
    }
}

@Composable
private fun JobFileList(files: List<UploadFile>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        files.forEach { file ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.InsertDriveFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        file.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    val barColor = when (file.state) {
                        TaskState.COMPLETED -> FlowMint
                        TaskState.FAILED -> FlowRose
                        else -> FlowBlue
                    }
                    FlowProgress(
                        progress = file.progress,
                        indeterminate = file.state == TaskState.RUNNING && file.size <= 0L,
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        color = barColor
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(horizontalAlignment = Alignment.End) {
                    val (label, color) = when (file.state) {
                        TaskState.QUEUED -> "Queued" to MaterialTheme.colorScheme.onSurfaceVariant
                        TaskState.RUNNING -> if (file.retries > 0) "Retry ${file.retries}/3" to FlowGold else "Uploading" to FlowBlue
                        TaskState.PAUSED -> "Paused" to FlowGold
                        TaskState.COMPLETED -> "Done" to FlowMint
                        TaskState.FAILED -> "Failed" to FlowRose
                        TaskState.CANCELLED -> "Cancelled" to MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(label, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(
                        if (file.size > 0L) Formatters.formatBytes(file.size) else "Unknown size",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            if (file.state == TaskState.FAILED && !file.error.isNullOrBlank()) {
                Text(
                    file.error,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(start = 24.dp, top = 2.dp)
                )
            }
        }
    }
}
