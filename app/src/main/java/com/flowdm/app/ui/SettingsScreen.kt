package com.flowdm.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val concurrency by vm.concurrency.collectAsState()
    val notificationsEnabled by vm.notificationsEnabled.collectAsState()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            DownloadSettingsCard(
                concurrency = concurrency,
                onSelect = { vm.setConcurrency(it) }
            )
        }
        item {
            NotificationSettingsCard(
                enabled = notificationsEnabled,
                onToggle = { vm.setNotificationsEnabled(it) }
            )
        }
        item {
            GofileSessionCard(onRefresh = { vm.refreshGofileSession() })
        }
        item {
            GofileLinksCard(onOpenSettings = { openAppLinkSettings(context) })
        }
        item {
            StorageCard(onOpenDownloads = { openSystemDownloads(context) })
        }
        item { AboutCard() }
    }
}

@Composable
private fun SettingHeading(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        IconContainer(icon)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadSettingsCard(concurrency: Int, onSelect: (Int) -> Unit) {
    SectionCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeading(
            icon = Icons.Rounded.Speed,
            title = "Simultaneous downloads",
            subtitle = "How many files FlowDM fetches at the same time."
        )
        Spacer(Modifier.height(12.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            (1..4).forEach { value ->
                SegmentedButton(
                    selected = concurrency == value,
                    onClick = { onSelect(value) },
                    shape = SegmentedButtonDefaults.itemShape(index = value - 1, count = 4)
                ) {
                    Text(value.toString())
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            when (concurrency) {
                1 -> "One file at a time — gentle on data and battery."
                2 -> "Two files at a time — a balanced default."
                3 -> "Three files in parallel — faster on a strong connection."
                else -> "Four files in parallel — fastest, uses more data and battery."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun NotificationSettingsCard(enabled: Boolean, onToggle: (Boolean) -> Unit) {
    SectionCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SettingHeading(
                icon = Icons.Rounded.Notifications,
                title = "Result notifications",
                subtitle = "Get notified when a download or upload finishes or fails.",
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(12.dp))
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "FlowDM also shows an ongoing notification and keeps a wake lock while transfers run in the background. Android may ask for notification permission.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun GofileSessionCard(onRefresh: () -> Unit) {
    SectionCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeading(
            icon = Icons.Rounded.Lock,
            title = "Gofile guest session",
            subtitle = "FlowDM downloads links and creates upload folders anonymously with a temporary guest account. No login or Gofile account is needed."
        )
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = onRefresh) {
            Icon(
                Icons.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize)
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text("Refresh guest session")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Clears the saved guest token and cached website script. Your current uploads and downloads keep running; the next request starts fresh.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun GofileLinksCard(onOpenSettings: () -> Unit) {
    SectionCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeading(
            icon = Icons.Rounded.Link,
            title = "Open Gofile links with FlowDM",
            subtitle = "Tap a gofile.io link in a browser or chat and let FlowDM open it and start downloading right away."
        )
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = onOpenSettings) {
            Icon(
                Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize)
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text("Open link settings")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "If Android asks what to use when you tap a Gofile link, choose FlowDM and tap Always. You can also allow it here under Open by default.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StorageCard(onOpenDownloads: () -> Unit) {
    SectionCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeading(
            icon = Icons.Rounded.FolderOpen,
            title = "Downloads folder",
            subtitle = "Completed files are saved to Download/FlowDM, with subfolders kept for Gofile folders and nested folders."
        )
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
private fun AboutCard() {
    SectionCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeading(
            icon = Icons.Rounded.Info,
            title = "About FlowDM",
            subtitle = "Version 1.0.0"
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Paste a Gofile folder link, file link, share code or any direct URL to download it right away. Pick files to upload anonymously to a fresh public Gofile folder in the background, with automatic retries if the connection stalls.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "FlowDM is an independent app and is not affiliated with or endorsed by Gofile.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
