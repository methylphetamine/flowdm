package com.flowdm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SettingsScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val concurrency by vm.concurrency.collectAsState()
    val notificationsEnabled by vm.notificationsEnabled.collectAsState()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { SettingsHeader() }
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
private fun SettingsHeader() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(FlowGold, FlowRose))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Settings,
                contentDescription = null,
                tint = InkOnAccent,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text("Settings", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            Text(
                "Downloads, uploads and sessions",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        StatusPill(text = "v1.0.0", color = FlowTeal)
    }
}

@Composable
private fun SettingHeading(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = tint.copy(alpha = 0.16f),
            modifier = Modifier.size(38.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            }
        }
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
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun DownloadSettingsCard(concurrency: Int, onSelect: (Int) -> Unit) {
    FlowCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeading(
            icon = Icons.Rounded.Speed,
            tint = FlowTeal,
            title = "Simultaneous downloads",
            subtitle = "How many files FlowDM fetches at the same time."
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (1..4).forEach { value ->
                val selected = concurrency == value
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (selected) FlowTeal
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f)
                        )
                        .clickable { onSelect(value) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        value.toString(),
                        color = if (selected) InkOnAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            when (concurrency) {
                1 -> "One file at a time — gentle on data and battery."
                2 -> "Two files at a time — a balanced default."
                3 -> "Three files in parallel — faster on a strong connection."
                else -> "Four files in parallel — fastest, uses more data and battery."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun NotificationSettingsCard(enabled: Boolean, onToggle: (Boolean) -> Unit) {
    FlowCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SettingHeading(
                icon = Icons.Rounded.Notifications,
                tint = FlowBlue,
                title = "Result notifications",
                subtitle = "Get notified when a download or upload finishes or fails.",
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(10.dp))
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "FlowDM also shows an ongoing notification and keeps a wake lock while transfers run in the background. Android may ask for notification permission.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun GofileSessionCard(onRefresh: () -> Unit) {
    FlowCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeading(
            icon = Icons.Rounded.Lock,
            tint = FlowBlue,
            title = "Gofile guest session",
            subtitle = "FlowDM downloads links and creates upload folders anonymously with a temporary guest account. No login or Gofile account is needed."
        )
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(
            onClick = onRefresh,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.height(42.dp),
            contentPadding = PaddingValues(horizontal = 14.dp)
        ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Refresh guest session", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Clears the saved guest token and cached website script. Your current uploads and downloads keep running; the next request starts fresh.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun GofileLinksCard(onOpenSettings: () -> Unit) {
    FlowCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeading(
            icon = Icons.Rounded.Link,
            tint = FlowBlue,
            title = "Open Gofile links with FlowDM",
            subtitle = "Tap a gofile.io link in a browser or chat and let FlowDM open it and start downloading right away."
        )
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(
            onClick = onOpenSettings,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.height(42.dp),
            contentPadding = PaddingValues(horizontal = 14.dp)
        ) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Open link settings", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "If Android asks what to use when you tap a Gofile link, choose FlowDM and tap Always. You can also allow it here under Open by default.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun StorageCard(onOpenDownloads: () -> Unit) {
    FlowCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeading(
            icon = Icons.Rounded.FolderOpen,
            tint = FlowTeal,
            title = "Downloads folder",
            subtitle = "Completed files are saved to Download/FlowDM, with subfolders kept for Gofile folders and nested folders."
        )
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
private fun AboutCard() {
    FlowCard(modifier = Modifier.fillMaxWidth()) {
        SettingHeading(
            icon = Icons.Rounded.Info,
            tint = FlowGold,
            title = "About FlowDM",
            subtitle = "Version 1.0.0"
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Paste a Gofile folder link, file link, share code or any direct URL to download it right away. Pick files to upload anonymously to a fresh public Gofile folder in the background, with automatic retries if the connection stalls.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "FlowDM is an independent app and is not affiliated with or endorsed by Gofile.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp
        )
    }
}
