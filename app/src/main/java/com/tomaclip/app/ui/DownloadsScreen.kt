package com.tomaclip.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tomaclip.app.MainViewModel
import com.tomaclip.app.download.DownloadItem
import com.tomaclip.app.download.Status

private val filters = listOf("Todo", "Vídeos", "Audio", "Fotos")

@Composable
fun DownloadsScreen(vm: MainViewModel, items: List<DownloadItem>) {
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val shown = when (filter) {
        1 -> items.filter { !it.audioOnly && !it.isPhoto }
        2 -> items.filter { it.audioOnly }
        3 -> items.filter { it.isPhoto }
        else -> items
    }

    Column(Modifier.fillMaxSize()) {
        if (items.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                filters.forEachIndexed { i, label ->
                    Pill(label, selected = filter == i) { filter = i }
                }
            }
        }

        if (shown.isEmpty()) {
            EmptyState(if (items.isEmpty()) "Aún no hay descargas" else "Nada por aquí")
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(shown, key = { it.id }) { item ->
                    SwipeRow(vm, item, Modifier.animateItem())
                }
                item(key = "pista") {
                    Text(
                        "Desliza a la izquierda para borrar",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun Pill(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    )
}

@Composable
private fun EmptyState(title: String) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(84.dp).clip(RoundedCornerShape(30.dp)).background(BrandGradient),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Download, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(
            "Lo que descargues aparecerá aquí.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SwipeRow(vm: MainViewModel, item: DownloadItem, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                vm.removeWithUndo(item)
                true
            } else {
                false
            }
        },
    )
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        modifier = modifier,
        backgroundContent = {
            val active = state.targetValue == SwipeToDismissBoxValue.EndToStart
            val iconScale by animateFloatAsState(if (active) 1.25f else 0.9f, label = "papelera")
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(
                    Icons.Rounded.Delete, contentDescription = "Borrar",
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.scale(iconScale),
                )
            }
        },
    ) {
        DownloadRow(vm, item)
    }
}

@Composable
private fun DownloadRow(vm: MainViewModel, item: DownloadItem) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = item.status == Status.DONE) { openDownload(context, item) },
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.width(104.dp).height(60.dp).clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                if (item.thumbnail != null) {
                    AsyncImage(item.thumbnail, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                if (item.status == Status.DONE) {
                    Box(
                        Modifier.size(28.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            when {
                                item.isPhoto -> Icons.Rounded.Image
                                item.audioOnly -> Icons.Rounded.MusicNote
                                else -> Icons.Rounded.PlayArrow
                            },
                            contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                when (item.status) {
                    Status.QUEUED -> StatusText("En cola…")
                    Status.RUNNING -> {
                        if (item.progress > 0f) {
                            LinearProgressIndicator(
                                progress = { item.progress / 100f },
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                            )
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)))
                        }
                        Spacer(Modifier.height(4.dp))
                        StatusText(
                            buildString {
                                append("${item.progress.toInt()} %")
                                if (item.eta > 0) append(" · quedan ${formatDuration(item.eta.toInt())}")
                            }
                        )
                    }
                    Status.DONE -> StatusText(
                        when {
                            item.isPhoto && item.images.size > 1 -> "${item.images.size} fotos · Imágenes/TomaClip"
                            item.isPhoto -> "Foto · Imágenes/TomaClip"
                            item.audioOnly -> "Audio · Música/TomaClip"
                            else -> "Vídeo · Películas/TomaClip"
                        }
                    )
                    Status.FAILED -> StatusText(item.error ?: "Error", MaterialTheme.colorScheme.error)
                    Status.CANCELLED -> StatusText("Cancelada")
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Opciones") }
                DownloadMenu(vm, item, expanded = menu, onDismiss = { menu = false })
            }
        }
    }
}

/** Menú de acciones de una descarga (se usa en la lista y en Recientes). */
@Composable
fun DownloadMenu(vm: MainViewModel, item: DownloadItem, expanded: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (item.isActive) {
            DropdownMenuItem(
                text = { Text("Cancelar") },
                leadingIcon = { Icon(Icons.Rounded.Close, null) },
                onClick = { onDismiss(); vm.cancel(item.id) },
            )
        }
        if (item.status == Status.DONE) {
            DropdownMenuItem(
                text = { Text("Abrir") },
                leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
                onClick = { onDismiss(); openDownload(context, item) },
            )
            DropdownMenuItem(
                text = { Text("Compartir") },
                leadingIcon = { Icon(Icons.Rounded.Share, null) },
                onClick = { onDismiss(); shareDownload(context, item) },
            )
        }
        if (item.status == Status.FAILED || item.status == Status.CANCELLED) {
            DropdownMenuItem(
                text = { Text("Reintentar") },
                leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                onClick = { onDismiss(); vm.retry(item.id) },
            )
        }
        DropdownMenuItem(
            text = { Text(if (item.status == Status.DONE) "Borrar archivo" else "Quitar de la lista") },
            leadingIcon = { Icon(Icons.Rounded.Delete, null) },
            onClick = { onDismiss(); vm.removeWithUndo(item) },
        )
    }
}

@Composable
private fun StatusText(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

fun openDownload(context: Context, item: DownloadItem) {
    val uri = item.uri ?: return
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(Uri.parse(uri), item.mime ?: "video/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "No hay ninguna app para abrir este archivo", Toast.LENGTH_SHORT).show()
    } catch (e: SecurityException) {
        Toast.makeText(context, "El archivo ya no existe", Toast.LENGTH_SHORT).show()
    }
}

fun shareDownload(context: Context, item: DownloadItem) {
    val uris = item.allUris.map { Uri.parse(it) }
    if (uris.isEmpty()) return
    val intent = if (uris.size > 1) {
        Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType(item.mime ?: "image/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    } else {
        Intent(Intent.ACTION_SEND)
            .setType(item.mime ?: "video/*")
            .putExtra(Intent.EXTRA_STREAM, uris.first())
    }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "Compartir"))
}
