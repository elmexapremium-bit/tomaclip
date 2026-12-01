package com.tomaclip.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tomaclip.app.MainViewModel
import com.tomaclip.app.Tab

private data class TabSpec(val tab: Tab, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    TabSpec(Tab.HOME, "Inicio", Icons.Outlined.Home, Icons.Rounded.Home),
    TabSpec(Tab.DOWNLOADS, "Descargas", Icons.Outlined.Download, Icons.Rounded.Download),
    TabSpec(Tab.SETTINGS, "Ajustes", Icons.Outlined.Settings, Icons.Rounded.Settings),
)

@Composable
fun MainScreen(vm: MainViewModel) {
    val snackbar = remember { SnackbarHostState() }
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val active = downloads.count { it.isActive }

    LaunchedEffect(vm.message) {
        vm.message?.let {
            snackbar.showSnackbar(it)
            vm.message = null
        }
    }

    // Permisos que se piden la primera vez que se descarga algo.
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { vm.download() }
    val startDownload: () -> Unit = {
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT <= 28) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (needed.isEmpty()) vm.download() else permissionLauncher.launch(needed.toTypedArray())
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                tabs.forEach { spec ->
                    val selected = vm.tab == spec.tab
                    NavigationBarItem(
                        selected = selected,
                        onClick = { vm.tab = spec.tab },
                        label = { Text(spec.label) },
                        icon = {
                            BadgedBox(badge = {
                                if (spec.tab == Tab.DOWNLOADS && active > 0) Badge { Text("$active") }
                            }) {
                                Icon(if (selected) spec.selectedIcon else spec.icon, contentDescription = spec.label)
                            }
                        },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            AnimatedContent(
                targetState = vm.tab,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "tab",
            ) { tab ->
                when (tab) {
                    Tab.HOME -> HomeScreen(vm, onDownload = startDownload)
                    Tab.DOWNLOADS -> DownloadsScreen(vm, downloads)
                    Tab.SETTINGS -> SettingsScreen(vm)
                }
            }
        }
    }

    vm.appRelease?.let { release ->
        val progress = vm.appDownloadProgress
        AlertDialog(
            onDismissRequest = { if (progress == null) vm.dismissAppUpdate() },
            title = { Text("Nueva versión ${release.version}") },
            text = {
                Column {
                    Text(
                        release.notes.ifBlank { "Hay una versión nueva de TomaClip lista para instalar." }
                            .take(600)
                    )
                    if (progress != null) {
                        Spacer(Modifier.height(16.dp))
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = vm::installAppUpdate, enabled = progress == null) {
                    Text(if (progress == null) "Actualizar" else "Descargando…")
                }
            },
            dismissButton = {
                if (progress == null) TextButton(onClick = vm::dismissAppUpdate) { Text("Más tarde") }
            },
        )
    }
}
