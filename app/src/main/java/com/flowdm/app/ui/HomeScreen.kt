package com.flowdm.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { HomeHeader(activeCount) }
        item {
            HeroCard(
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
                        text = if (activeCount > 0) "$activeCount active" else "${activeItems.size} item${if (activeItems.size == 1) "" else "s"}",
                        color = if (activeCount > 0) FlowTeal else MaterialTheme.colorScheme.onSurfaceVariant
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
                    lineHeight = 17.sp,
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
            icon = { Icon(Icons.Rounded.Lock, contentDescription = null, tint = FlowTeal) },
            title = { Text("Password-protected folder") },
            text = {
                Column {
                    Text(
                        if (request.wrong) "That password wasn't right. Try again."
                        else "Enter the password to unlock this Gofile folder.",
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
private fun HomeHeader(activeCount: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(FlowTeal, FlowBlue))),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Download, contentDescription = null, tint = InkOnAccent, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text("FlowDM", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            Text(
                "Gofile downloads & anonymous uploads",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        StatusPill(
            text = if (activeCount > 0) "$activeCount running" else "Ready",
            color = if (activeCount > 0) FlowTeal else FlowMint
        )
    }
}

@Composable
private fun HeroCard(
    input: String,
    onInputChange: (String) -> Unit,
    resolving: Boolean,
    onSubmit: () -> Unit,
    onPaste: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF0B5F66), Color(0xFF0B3B5C), Color(0xFF141B3C))
                )
            )
            .padding(18.dp)
    ) {
        Column {
            Text(
                "Drop a link.\nGet the files.",
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                lineHeight = 36.sp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Paste a Gofile folder or file link, share code, or direct URL. FlowDM resolves nested folders and downloads everything into Downloads/FlowDM.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xBFFFFFFF),
                lineHeight = 20.sp
            )
            Spacer(Modifier.height(16.dp))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0x1FFFFFFF),
                border = BorderStroke(1.dp, Color(0x36FFFFFF)),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = onInputChange,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("https://gofile.io/d/… or 8-char code") },
                    leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                    singleLine = true,
                    enabled = !resolving,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, keyboardType = KeyboardType.Uri),
                    keyboardActions = KeyboardActions(onGo = { onSubmit() }),
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        disabledBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        cursorColor = FlowTeal,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        disabledTextColor = Color(0x99FFFFFF),
                        focusedPlaceholderColor = Color(0x99FFFFFF),
                        unfocusedPlaceholderColor = Color(0x99FFFFFF),
                        focusedLeadingIconColor = FlowTeal,
                        unfocusedLeadingIconColor = Color(0xBFFFFFFF)
                    )
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                GradientButton(
                    text = if (resolving) "Resolving Gofile…" else "Download now",
                    onClick = onSubmit,
                    modifier = Modifier.weight(1f),
                    enabled = !resolving,
                    loading = resolving,
                    icon = Icons.Rounded.Download
                )
                Spacer(Modifier.width(10.dp))
                FilledTonalButton(
                    onClick = onPaste,
                    enabled = !resolving,
                    modifier = Modifier.height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = Color(0x2EFFFFFF),
                        contentColor = Color.White,
                        disabledContainerColor = Color(0x18FFFFFF),
                        disabledContentColor = Color(0x88FFFFFF)
                    )
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Paste", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun StatsRow(activeCount: Int, completedCount: Int, savedBytes: Long) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        StatCard("Active", activeCount.toString(), FlowTeal, Modifier.weight(1f))
        StatCard("Saved", completedCount.toString(), FlowMint, Modifier.weight(1f))
        StatCard("Downloaded", if (savedBytes > 0L) Formatters.formatBytes(savedBytes) else "0 B", FlowBlue, Modifier.weight(1f))
    }
}

@Composable
private fun StatCard(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    FlowCard(modifier = modifier, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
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
    val (statusText, statusColor) = when (item.state) {
        TaskState.QUEUED -> "Queued" to FlowGold
        TaskState.RUNNING -> "Downloading" to FlowTeal
        TaskState.PAUSED -> "Paused" to FlowGold
        TaskState.FAILED -> "Failed" to FlowRose
        TaskState.COMPLETED -> "Saved" to FlowMint
        TaskState.CANCELLED -> "Cancelled" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    val active = item.state == TaskState.RUNNING || item.state == TaskState.QUEUED
    val location = "Downloads/FlowDM/" + item.relativeDir.trim('/').let { if (it.isEmpty()) "" else "$it/" }

    FlowCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.InsertDriveFile,
                        contentDescription = null,
                        tint = FlowTeal,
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
                    location,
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
            progress = item.progress,
            indeterminate = (item.state == TaskState.RUNNING || item.state == TaskState.QUEUED) && item.size <= 0L,
            modifier = Modifier.fillMaxWidth().height(7.dp)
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
                Text(
                    "${(item.progress * 100f).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = FlowTeal,
                    fontWeight = FontWeight.Bold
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
                    color = MaterialTheme.colorScheme.error,
                    lineHeight = 17.sp
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (item.state) {
                TaskState.RUNNING, TaskState.QUEUED -> {
                    Text(
                        if (item.state == TaskState.QUEUED) "Queued for download" else "Background service active",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    IconAction(Icons.Rounded.Pause, "Pause download", onPause)
                    Spacer(Modifier.width(8.dp))
                    IconAction(Icons.Rounded.Close, "Cancel download", onRemove)
                }
                TaskState.PAUSED -> {
                    ActionChip(Icons.Rounded.PlayArrow, "Resume", onResume, container = FlowTeal.copy(alpha = 0.18f), contentColor = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.weight(1f))
                    IconAction(Icons.Rounded.DeleteOutline, "Remove download", onRemove)
                }
                TaskState.FAILED -> {
                    ActionChip(Icons.Rounded.Refresh, "Retry", onRetry, container = FlowTeal.copy(alpha = 0.18f), contentColor = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.weight(1f))
                    IconAction(Icons.Rounded.DeleteOutline, "Remove download", onRemove)
                }
                else -> Unit
            }
        }
    }
}
