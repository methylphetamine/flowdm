package com.flowdm.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.flowdm.app.data.DownloadItem
import com.flowdm.app.data.TaskState
import com.flowdm.app.util.Formatters

@Composable
fun HomeScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val downloads by vm.downloads.collectAsState()
    val resolving by vm.resolving.collectAsState()
    val passwordRequest by vm.passwordRequest.collectAsState()
    var input by rememberSaveable { mutableStateOf("") }

    val activeItems = downloads.filter { it.state != TaskState.COMPLETED }
    val activeCount = downloads.count { it.isActive }
    val completedCount = downloads.count { it.state == TaskState.COMPLETED }
    val savedBytes = downloads.filter { it.state == TaskState.COMPLETED }.sumOf { it.size.coerceAtLeast(0L) }

    fun pasteAndStart() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = try {
            clipboard?.primaryClip?.let { clip ->
                if (clip.itemCount > 0) clip.getItemAt(0).coerceToText(context)?.toString() else null
            }
        } catch (_: Throwable) {
            null
        }
        if (text.isNullOrBlank()) {
            Toast.makeText(context, "Clipboard is empty. Copy a Gofile link first.", Toast.LENGTH_SHORT).show()
        } else {
            input = text
            focusManager.clearFocus()
            vm.submitInput(text)
        }
    }

    fun submit() {
        if (input.isBlank()) {
            Toast.makeText(context, "Paste a link or share code first.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!resolving) {
            focusManager.clearFocus()
            vm.submitInput(input)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            DownloadInputCard(
                input = input,
                onInputChange = { input = it },
                resolving = resolving,
                onSubmit = { submit() },
                onPaste = { pasteAndStart() }
            )
        }
        item { StatsRow(activeCount, completedCount, savedBytes) }
        if (activeItems.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionTitle("Download queue", modifier = Modifier.weight(1f))
                    StatusPill(
                        text = if (activeCount > 0) "$activeCount active" else "${activeItems.size} item${if (activeItems.size == 1) "" else "s"}"
                    )
                }
            }
            items(activeItems, key = { it.id }) { item ->
                DownloadCard(
                    item = item,
                    onPause = { vm.pauseDownload(item.id) },
                    onResume = { vm.resumeDownload(item.id) },
                    onRetry = { vm.retryDownload(item.id) },
                    onRemove = { vm.removeDownload(item.id) }
                )
            }
        } else {
            item {
                EmptyState(
                    icon = Icons.Rounded.Download,
                    title = "Nothing in the queue",
                    subtitle = "Paste a Gofile folder link, a single-file link, an 8-character share code, or any direct file URL. Folders are unpacked automatically into Downloads/FlowDM."
                )
            }
        }
        if (completedCount > 0) {
            item {
                Text(
                    "$completedCount completed file${if (completedCount == 1) "" else "s"} saved in Downloads/FlowDM — find them in the Library tab.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }

    val request = passwordRequest
    if (request != null) {
        var password by remember(request.code) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { vm.dismissPasswordDialog() },
            icon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
            title = { Text("Password-protected folder") },
            text = {
                Column {
                    Text(
                        if (request.wrong) "That password wasn't right. Try again."
                        else "Enter the password to unlock this Gofile folder.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (request.wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        singleLine = true,
                        label = { Text("Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        enabled = !resolving,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (!resolving && password.isNotEmpty()) vm.submitPassword(password) }),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (resolving) {
                        Spacer(Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Unlocking folder…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { vm.submitPassword(password) },
                    enabled = !resolving && password.isNotEmpty()
                ) { Text(if (resolving) "Checking…" else "Unlock") }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissPasswordDialog() }, enabled = !resolving) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun DownloadInputCard(
    input: String,
    onInputChange: (String) -> Unit,
    resolving: Boolean,
    onSubmit: () -> Unit,
    onPaste: () -> Unit
) {
    SectionCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            "Download from Gofile",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Paste a Gofile folder or file link, an 8-character share code, or any direct file URL. Folders and nested folders are unpacked automatically into Downloads/FlowDM.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = input,
            onValueChange = onInputChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("https://gofile.io/d/… or share code") },
            leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
            singleLine = true,
            enabled = !resolving,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, keyboardType = KeyboardType.Uri),
            keyboardActions = KeyboardActions(onGo = { onSubmit() })
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onSubmit,
                enabled = !resolving,
                modifier = Modifier.weight(1f)
            ) {
                if (resolving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current
                    )
                } else {
                    Icon(
                        Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                }
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(if (resolving) "Resolving…" else "Download")
            }
            FilledTonalButton(
                onClick = onPaste,
                enabled = !resolving
            ) {
                Icon(
                    Icons.Rounded.ContentPaste,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text("Paste")
            }
        }
    }
}

@Composable
private fun StatsRow(activeCount: Int, completedCount: Int, savedBytes: Long) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StatCard(
            label = "Active",
            value = activeCount.toString(),
            valueColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        StatCard(
            label = "Saved",
            value = completedCount.toString(),
            valueColor = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.weight(1f)
        )
        StatCard(
            label = "Downloaded",
            value = if (savedBytes > 0L) Formatters.formatBytes(savedBytes) else "0 B",
            valueColor = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun StatCard(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    SectionCard(modifier = modifier, contentPadding = PaddingValues(12.dp)) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun DownloadCard(
    item: DownloadItem,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit
) {
    val (statusContainer, statusContent) = taskStatusColors(item.state)
    val statusText = when (item.state) {
        TaskState.QUEUED -> "Queued"
        TaskState.RUNNING -> "Downloading"
        TaskState.PAUSED -> "Paused"
        TaskState.FAILED -> "Failed"
        TaskState.COMPLETED -> "Saved"
        TaskState.CANCELLED -> "Cancelled"
    }
    val active = item.state == TaskState.RUNNING || item.state == TaskState.QUEUED
    val location = "Downloads/FlowDM/" + item.relativeDir.trim('/').let { if (it.isEmpty()) "" else "$it/" }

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
                    location,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            StatusPill(
                text = statusText,
                containerColor = statusContainer,
                contentColor = statusContent
            )
        }

        Spacer(Modifier.height(12.dp))
        ProgressBar(
            progress = item.progress,
            indeterminate = (item.state == TaskState.RUNNING || item.state == TaskState.QUEUED) && item.size <= 0L,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val progressText = when {
                item.size > 0L -> "${Formatters.formatBytes(item.bytes.coerceAtLeast(0L))} of ${Formatters.formatBytes(item.size)}"
                item.bytes > 0L -> "${Formatters.formatBytes(item.bytes)} downloaded"
                item.state == TaskState.QUEUED -> "Waiting for a slot"
                item.state == TaskState.RUNNING -> "Fetching file info…"
                else -> "Size unknown"
            }
            Text(
                progressText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.size > 0L && active) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "${(item.progress * 100f).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (item.state == TaskState.FAILED && !item.error.isNullOrBlank()) {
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
                    item.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (item.state) {
                TaskState.RUNNING, TaskState.QUEUED -> {
                    Text(
                        if (item.state == TaskState.QUEUED) "Queued for download" else "Background service active",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    IconAction(Icons.Rounded.Pause, "Pause download", onPause)
                    Spacer(Modifier.width(8.dp))
                    IconAction(Icons.Rounded.Close, "Cancel download", onRemove)
                }
                TaskState.PAUSED -> {
                    ActionChip(Icons.Rounded.PlayArrow, "Resume", onResume)
                    Spacer(Modifier.weight(1f))
                    IconAction(Icons.Rounded.DeleteOutline, "Remove download", onRemove)
                }
                TaskState.FAILED -> {
                    ActionChip(Icons.Rounded.Refresh, "Retry", onRetry)
                    Spacer(Modifier.weight(1f))
                    IconAction(Icons.Rounded.DeleteOutline, "Remove download", onRemove)
                }
                else -> Unit
            }
        }
    }
}
