package com.tomaclip.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tomaclip.app.InfoState
import com.tomaclip.app.MainViewModel
import com.tomaclip.app.Tab

@Composable
fun MainScreen(vm: MainViewModel) {
    val snackbar = remember { SnackbarHostState() }
    val downloads by vm.downloads.collectAsStateWithLifecycle()

    LaunchedEffect(vm.message) {
        vm.message?.let {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(it)
            vm.message = null
        }
    }

    LaunchedEffect(vm.snack) {
        val s = vm.snack ?: return@LaunchedEffect
        var handled = false
        try {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(s.text, actionLabel = s.action, duration = SnackbarDuration.Short)
            handled = true
            if (result == SnackbarResult.ActionPerformed) s.onAction() else s.onDismiss()
        } finally {
            // Si otro aviso lo sustituye antes de tiempo, se da por confirmado.
            if (!handled) s.onDismiss()
            if (vm.snack === s) vm.snack = null
        }
    }

    BackHandler(enabled = vm.tab != Tab.HOME) { vm.tab = Tab.HOME }
    BackHandler(enabled = vm.tab == Tab.HOME && vm.info !is InfoState.Idle) { vm.clear() }

    // Permisos que se piden la primera vez que se descarga algo.
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { vm.download() }
    val context = LocalContext.current
    val startDownload: () -> Unit = {
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT <= 28) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isEmpty()) vm.download() else permissionLauncher.launch(needed.toTypedArray())
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            AnimatedContent(
                targetState = vm.tab,
                transitionSpec = {
                    if (targetState == Tab.HOME) {
                        (slideInHorizontally { -it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { it / 3 } + fadeOut())
                    } else {
                        (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
                    }
                },
                label = "pantalla",
            ) { tab ->
                when (tab) {
                    Tab.HOME -> HomeScreen(vm, downloads, onDownload = startDownload)
                    Tab.DOWNLOADS -> Page("Descargas", onBack = { vm.tab = Tab.HOME }) { DownloadsScreen(vm, downloads) }
                    Tab.SETTINGS -> Page("Ajustes", onBack = { vm.tab = Tab.HOME }) { SettingsScreen(vm) }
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

/** Página secundaria con botón de volver y título grande. */
@Composable
private fun Page(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Volver")
            }
            Spacer(Modifier.width(14.dp))
            Text(title, style = MaterialTheme.typography.headlineMedium)
        }
        Box(Modifier.weight(1f)) { content() }
    }
}
