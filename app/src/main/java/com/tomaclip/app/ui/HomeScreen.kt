package com.tomaclip.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.tomaclip.app.InfoState
import com.tomaclip.app.MainViewModel
import com.tomaclip.app.Tab
import com.tomaclip.app.data.ThemeMode
import com.tomaclip.app.download.DownloadItem
import com.tomaclip.app.download.MediaInfo
import com.tomaclip.app.download.Status

private val HeroShape = RoundedCornerShape(36.dp)

@Composable
fun HomeScreen(vm: MainViewModel, downloads: List<DownloadItem>, onDownload: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val paste = { vm.pasteAndFetch(clipboard.getText()?.text) }
    val ready = vm.info is InfoState.Ready

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 120.dp),
        ) {
            TopRow(vm)
            Spacer(Modifier.height(8.dp))
            Hero(vm, onPaste = paste, modifier = Modifier.padding(horizontal = 20.dp))

            AnimatedVisibility(visible = ready) {
                (vm.info as? InfoState.Ready)?.let { Options(vm, it.info) }
            }

            Spacer(Modifier.height(28.dp))
            Recent(vm, downloads)
        }

        BigFab(
            icon = if (ready) Icons.Rounded.Download else Icons.Rounded.ContentPaste,
            label = if (ready) "Descargar" else "Pegar",
            onClick = if (ready) onDownload else paste,
            modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp),
        )
    }
}

@Composable
private fun TopRow(vm: MainViewModel) {
    val theme = vm.settings.collectAsStateWithLifecycle().value?.theme ?: ThemeMode.SYSTEM
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            buildAnnotatedString {
                append("toma")
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append("clip") }
            },
            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 32.sp, letterSpacing = (-1).sp),
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = vm::cycleTheme) {
            Icon(
                when (theme) {
                    ThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
                    ThemeMode.LIGHT -> Icons.Rounded.LightMode
                    ThemeMode.DARK -> Icons.Rounded.DarkMode
                },
                contentDescription = "Cambiar tema",
            )
        }
        IconButton(onClick = { vm.tab = Tab.SETTINGS }) {
            Icon(Icons.Rounded.Settings, contentDescription = "Ajustes")
        }
    }
}

// ───────────────────────── Tarjeta gigante ─────────────────────────

@Composable
private fun Hero(vm: MainViewModel, onPaste: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, spring(dampingRatio = 0.5f), label = "pulsar")
    val idle = vm.info is InfoState.Idle

    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(0.92f)
            .scale(scale)
            .shadow(24.dp, HeroShape, ambientColor = Orange, spotColor = Orange)
            .clip(HeroShape)
            .background(BrandGradient)
            .clickable(interactionSource = interaction, indication = null, enabled = idle, onClick = onPaste),
    ) {
        // Círculos decorativos
        Box(
            Modifier.size(260.dp).offset(x = 170.dp, y = (-90).dp)
                .clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
        )
        Box(
            Modifier.size(180.dp).offset(x = (-70).dp, y = 260.dp)
                .clip(CircleShape).background(Color.White.copy(alpha = 0.08f))
        )

        AnimatedContent(
            targetState = vm.info,
            transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.96f)) togetherWith (fadeOut() + scaleOut(targetScale = 1.04f)) },
            contentKey = { it::class },
            label = "hero",
        ) { state ->
            when (state) {
                InfoState.Idle -> HeroIdle(vm)
                InfoState.Loading -> HeroLoading(vm.url)
                is InfoState.Failed -> HeroError(state.message, onRetry = vm::clear)
                is InfoState.Ready -> HeroReady(state.info, onClose = vm::clear)
            }
        }
    }
}

@Composable
private fun HeroIdle(vm: MainViewModel) {
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.size(76.dp).clip(RoundedCornerShape(26.dp)).background(Color.White.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Download, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "Pega un\nenlace",
            color = Color.White,
            style = MaterialTheme.typography.displayMedium.copy(lineHeight = 46.sp, letterSpacing = (-1.5).sp),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Toca la tarjeta y lo cojo del portapapeles.",
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.weight(1f))

        // Campo para escribir el enlace a mano
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.16f))
                .padding(start = 20.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (vm.url.isEmpty()) {
                    Text("o escríbelo aquí…", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodyLarge)
                }
                BasicTextField(
                    value = vm.url,
                    onValueChange = { vm.url = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                    cursorBrush = SolidColor(Color.White),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { focus.clearFocus(); vm.fetch() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Box(
                Modifier.size(42.dp).clip(CircleShape).background(Color.White)
                    .clickable(enabled = vm.url.isNotBlank()) { focus.clearFocus(); vm.fetch() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Buscar", tint = OrangeDeep)
            }
        }
    }
}

@Composable
private fun HeroLoading(url: String) {
    Column(
        Modifier.fillMaxSize().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = Color.White, strokeWidth = 5.dp, modifier = Modifier.size(64.dp),
            trackColor = Color.White.copy(alpha = 0.25f))
        Spacer(Modifier.height(24.dp))
        Text("Analizando…", color = Color.White, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            hostOf(url),
            color = Color.White.copy(alpha = 0.8f),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HeroError(message: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center) {
        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = Color.White, modifier = Modifier.size(52.dp))
        Spacer(Modifier.height(16.dp))
        Text("Vaya…", color = Color.White, style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(8.dp))
        Text(message, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(24.dp))
        Box(
            Modifier.clip(RoundedCornerShape(50)).background(Color.White).clickable(onClick = onRetry)
                .padding(horizontal = 22.dp, vertical = 12.dp),
        ) {
            Text("Probar otro enlace", color = OrangeDeep, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun HeroReady(info: MediaInfo, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        if (info.thumbnail != null) {
            AsyncImage(info.thumbnail, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.35f),
                    0.4f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.85f),
                )
            )
        )
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            info.site?.let {
                Text(
                    it, color = Color.White, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.2f))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f)).clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, contentDescription = "Cerrar", tint = Color.White) }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(22.dp)) {
            Text(
                info.title, color = Color.White, style = MaterialTheme.typography.headlineSmall,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            val sub = listOfNotNull(info.uploader, info.durationSec.takeIf { it > 0 }?.let(::formatDuration))
            if (sub.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(sub.joinToString("  ·  "), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

// ───────────────────────── Opciones de descarga ─────────────────────────

@Composable
private fun Options(vm: MainViewModel, info: MediaInfo) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FormatTile("Vídeo", "MP4", Icons.Rounded.Movie, !vm.audioOnly, Modifier.weight(1f)) { vm.audioOnly = false }
            FormatTile("Audio", "MP3", Icons.Rounded.MusicNote, vm.audioOnly, Modifier.weight(1f)) { vm.audioOnly = true }
        }
        AnimatedVisibility(visible = !vm.audioOnly && info.heights.size > 1) {
            Row(
                Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                qualityOptions(info.heights).forEach { h ->
                    val selected = vm.quality == h
                    Text(
                        if (h == 0) "Máxima" else "${h}p",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { vm.quality = h }
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FormatTile(
    title: String, format: String, icon: ImageVector, selected: Boolean,
    modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier
            .clip(RoundedCornerShape(24.dp))
            .background(if (selected) cs.primaryContainer else cs.surfaceContainer)
            .border(BorderStroke(2.dp, if (selected) cs.primary else Color.Transparent), RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) cs.primary else cs.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (selected) cs.onPrimaryContainer else cs.onSurface)
            Text(format, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        }
    }
}

// ───────────────────────── Recientes ─────────────────────────

@Composable
private fun Recent(vm: MainViewModel, downloads: List<DownloadItem>) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Recientes", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (downloads.isNotEmpty()) {
            TextButton(onClick = { vm.tab = Tab.DOWNLOADS }) {
                Text("Ver todo")
                Spacer(Modifier.width(4.dp))
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    if (downloads.isEmpty()) {
        Text(
            "Lo que descargues aparecerá aquí.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        return
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(downloads.take(12), key = { it.id }) { item ->
            RecentCard(item) {
                if (item.status == Status.DONE) openDownload(context, item) else vm.tab = Tab.DOWNLOADS
            }
        }
    }
}

@Composable
private fun RecentCard(item: DownloadItem, onClick: () -> Unit) {
    Column(Modifier.width(156.dp).clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (item.thumbnail != null) {
                AsyncImage(item.thumbnail, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            when (item.status) {
                Status.QUEUED, Status.RUNNING -> {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                    Box(contentAlignment = Alignment.Center) {
                        if (item.progress > 0f) {
                            CircularProgressIndicator(
                                progress = { item.progress / 100f }, color = Color.White,
                                trackColor = Color.White.copy(alpha = 0.25f), strokeWidth = 4.dp, modifier = Modifier.size(52.dp),
                            )
                        } else {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 4.dp, modifier = Modifier.size(52.dp))
                        }
                        Text(
                            "${item.progress.toInt()}%", color = Color.White,
                            style = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight.Bold, fontSize = 13.sp),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Status.DONE -> Badge(if (item.audioOnly) Icons.Rounded.MusicNote else Icons.Rounded.PlayArrow, Color.Black.copy(alpha = 0.55f))
                Status.FAILED, Status.CANCELLED -> Badge(Icons.Rounded.PriorityHigh, MaterialTheme.colorScheme.error)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            item.title, style = MaterialTheme.typography.titleSmall,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun Badge(icon: ImageVector, bg: Color) {
    Box(Modifier.size(38.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

// ───────────────────────── Botón redondo ─────────────────────────

@Composable
private fun BigFab(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, spring(dampingRatio = 0.45f), label = "fab")
    Box(
        modifier
            .size(72.dp)
            .scale(scale)
            .shadow(16.dp, CircleShape, ambientColor = OrangeDeep, spotColor = OrangeDeep)
            .clip(CircleShape)
            .background(BrandGradient)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = icon,
            transitionSpec = { scaleIn() + fadeIn() togetherWith scaleOut() + fadeOut() },
            label = "icono",
        ) { ic ->
            Icon(ic, contentDescription = label, tint = Color.White, modifier = Modifier.size(32.dp))
        }
    }
}

// ───────────────────────── Utilidades ─────────────────────────

private fun hostOf(url: String): String =
    runCatching { android.net.Uri.parse(url).host?.removePrefix("www.") }.getOrNull() ?: url

/** Calidades típicas que existen para este vídeo, más "Máxima". */
private fun qualityOptions(heights: List<Int>): List<Int> {
    val max = heights.maxOrNull() ?: return listOf(0)
    val common = listOf(2160, 1440, 1080, 720, 480, 360).filter { it <= max && heights.any { h -> h >= it } }
    return (listOf(0) + common).distinct()
}

fun formatDuration(sec: Int): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
