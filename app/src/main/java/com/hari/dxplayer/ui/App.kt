package com.hari.dxplayer.ui

import android.Manifest
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.BoxWithConstraints
import android.util.LruCache
import android.media.MediaMetadataRetriever
import android.graphics.BitmapFactory
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.aspectRatio
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import com.hari.dxplayer.data.Library
import com.hari.dxplayer.data.Track
import com.hari.dxplayer.dsp.PresetStore
import com.hari.dxplayer.BuildConfig
import com.hari.dxplayer.dsp.SoundSettings
import com.hari.dxplayer.dsp.TubeStyles
import com.hari.dxplayer.support.CrashReporter
import com.hari.dxplayer.support.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- colours
/** The iPod touch Music app's colours. */
internal val Bg = Color(0xFFFFFFFF)
internal val Card = Color(0xFFF2F2F5)
internal val Raised = Color(0xFFF7F7F9)
internal val Line = Color(0xFFE2E2E7)
internal val Ink = Color(0xFF000000)
internal val Muted = Color(0xFF8A8A8E)
internal val Accent = Color(0xFFFA2D48)
/** The green of an iPod switch that is on. */
internal val SwitchOn = Color(0xFF34C759)

/** Cover colours for mixes and songs without artwork. */
private val covers = listOf(
    0xFFB8741A to 0xFF4A2A06, 0xFF147D75 to 0xFF06302D, 0xFF2F5FB3 to 0xFF0F2148, 0xFF6C4BB0 to 0xFF24183F,
    0xFFB4462A to 0xFF42160B, 0xFF4F7A2A to 0xFF1B2C0C, 0xFFA8396B to 0xFF3B1026, 0xFF8C6D1F to 0xFF30250A,
).map { Color(it.first) to Color(it.second) }

private fun cover(key: String) = covers[(key.hashCode() and 0x7fffffff) % covers.size]

@Composable
fun HariApp(state: AppState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val audioPerm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
    else Manifest.permission.READ_EXTERNAL_STORAGE
    val perms = if (Build.VERSION.SDK_INT >= 33)
        arrayOf(audioPerm, Manifest.permission.POST_NOTIFICATIONS) else arrayOf(audioPerm)

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[audioPerm] == true) scope.launch { state.loadAll(ctx) }
        else state.permissionDenied = true
    }
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(ctx, audioPerm) == PackageManager.PERMISSION_GRANTED) {
            state.loadAll(ctx)
        } else permLauncher.launch(perms)
    }
    LaunchedEffect(Unit) {
        // Look for a new version over Wi-Fi each time the app opens.
        if (!state.safeMode) state.checkForUpdate(ctx, installIfAuto = true)
    }
    BackHandler(enabled = state.canGoBack) { state.back() }

    MaterialTheme(colorScheme = lightColorScheme(primary = Accent, background = Bg, surface = Card, surfaceVariant = Card)) {
        Box(Modifier.fillMaxSize().background(Bg)) {
            when {
                state.permissionDenied -> Message("Hari Player needs permission to read your music. Allow it in Settings › Apps › Hari Player › Permissions.")
                state.loading -> Message("Reading your music library…")
                else -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        when (val s = state.screen) {
                            Screen.Home -> HomeScreen(state)
                            Screen.Composers -> GroupScreen(state, "Artists", state.tracks, round = true) {
                                state.composerGroups().sortedBy { it.first.lowercase() }
                            }
                            Screen.Albums -> GroupScreen(state, "Albums", state.tracks, round = false) { state.albumGroups() }
                            Screen.Playlists -> PlaylistsScreen(state)
                            Screen.Search -> SearchScreen(state)
                            is Screen.Tracks -> TracksScreen(state, s.title, s.list)
                            Screen.Now -> NowScreen(state)
                            Screen.Eq -> EqScreen(state)
                            Screen.PickIem -> PickIemScreen(state)
                            Screen.PickTarget -> PickTargetScreen(state)
                            Screen.Modes -> ModesScreen(state)
                            Screen.Support -> SupportScreen(state)
                        }
                    }
                    val full = state.screen == Screen.Now || state.screen == Screen.PickIem || state.screen == Screen.PickTarget
                    if (!full) MiniPlayer(state)
                    TabBar(state)
                }
            }
        }
    }
}

@Composable
private fun TabBar(state: AppState) {
    val here = state.screen
    val tabs = listOf(
        Triple(Screen.Home, Icon.Library, "Library"),
        Triple(Screen.Now, Icon.Note, "Playing"),
        Triple(Screen.Eq, Icon.Bars, "EQ"),
        Triple(Screen.Modes, Icon.Wave, "Sound"),
    )
    val current = when (here) {
        Screen.Now -> Screen.Now
        Screen.Eq, Screen.PickIem, Screen.PickTarget -> Screen.Eq
        Screen.Modes -> Screen.Modes
        else -> Screen.Home
    }
    Column(Modifier.fillMaxWidth().background(Card)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
        Row(Modifier.fillMaxWidth()) {
            tabs.forEach { (screen, icon, label) ->
                val on = screen == current
                Column(
                    Modifier.weight(1f).clickable { state.tab(screen) }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    IconGlyph(icon, if (on) Accent else Muted, 22.dp, label)
                    Text(label, color = if (on) Accent else Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- shared bits
@Composable
internal fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Ink, fontSize = 16.sp, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun Header(title: String, onBack: (() -> Unit)?, right: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            IconButton(Icon.Back, "Back", 44.dp, Color.Transparent, Accent, onClick = onBack)
            Spacer(Modifier.width(4.dp))
        }
        Text(
            title, color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        right()
    }
}

@Composable
internal fun RoundButton(label: String, size: Dp, bg: Color, fg: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(bg).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, color = fg, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Bold) }
}

@Composable
internal fun Pill(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Accent else Card)
            .border(1.dp, if (selected) Accent else Line, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label, color = if (selected) Bg else Ink, fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center
        )
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text.uppercase(), color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

private val artCache = LruCache<String, ImageBitmap>(80)

/** Embedded or system artwork, kept in memory so lists scroll smoothly. */
private fun loadArt(ctx: Context, track: Track, px: Int): ImageBitmap? {
    val key = "${track.id}@$px"
    artCache.get(key)?.let { return it }
    val bitmap = try {
        ctx.contentResolver.loadThumbnail(track.uri, android.util.Size(px, px), null)
    } catch (e: Exception) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, track.uri)
            r.embeddedPicture?.let { bytes ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val options = BitmapFactory.Options().apply { inSampleSize = maxOf(1, bounds.outWidth / px) }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { r.release() }
        }
    }
    return bitmap?.asImageBitmap()?.also { artCache.put(key, it) }
}

@Composable
private fun rememberArt(track: Track?, px: Int): ImageBitmap? {
    val ctx = LocalContext.current
    var bmp by remember(track?.id, px) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(track?.id, px) {
        bmp = if (track == null) null else withContext(Dispatchers.IO) { loadArt(ctx, track, px) }
    }
    return bmp
}

@Composable
internal fun AlbumArt(track: Track?, modifier: Modifier, corner: Dp, px: Int = 160) {
    val bmp = rememberArt(track, px)
    val (top, bottom) = cover(track?.album?.ifBlank { track.title } ?: "")
    BoxWithConstraints(
        modifier.clip(RoundedCornerShape(corner)).background(Brush.linearGradient(listOf(top, bottom))),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else IconGlyph(Icon.Note, Color.White.copy(alpha = 0.85f), maxWidth * 0.45f, null)
    }
}

@Composable
internal fun MiniPlayer(state: AppState) {
    if (state.nowTitle.isBlank()) return
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .shadow(8.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(Raised)
            .clickable { state.tab(Screen.Now) }
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AlbumArt(state.nowTrack, Modifier.size(46.dp), 10.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(state.nowTitle, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (state.nowArtist.isNotBlank()) Text(state.nowArtist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(if (state.isPlaying) Icon.Pause else Icon.Play, if (state.isPlaying) "Pause" else "Play", 44.dp, Color.Transparent, Ink) { state.togglePlay() }
        IconButton(Icon.Next, "Next", 44.dp, Color.Transparent, Ink) { state.controller?.seekToNext() }
    }
}

// ---------------------------------------------------------------- Library (iPod touch style)
@Composable
private fun LargeTitle(text: String) {
    Text(text, color = Ink, fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 20.dp, bottom = 6.dp))
}

@Composable
private fun Hairline(start: Dp) {
    Box(Modifier.fillMaxWidth().padding(start = start).height(1.dp).background(Line))
}

@Composable
private fun HomeScreen(state: AppState) {
    // Newest albums first, like "Recently Added" on the iPod.
    val recent = remember(state.tracks) {
        state.albumGroups().filter { it.first != "Unknown album" }
            .sortedByDescending { group -> group.second.maxOf { it.added } }
            .take(20)
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                IconButton(Icon.Search, "Search", 46.dp, Color.Transparent, Accent) { state.go(Screen.Search) }
                IconButton(Icon.Gear, "Settings", 46.dp, Color.Transparent, Accent) { state.go(Screen.Support) }
            }
            LargeTitle("Library")
            Banners(state)
            Hairline(20.dp)
            MenuRow(Icon.Bars, "Playlists") { state.go(Screen.Playlists) }
            MenuRow(Icon.Note, "Artists") { state.go(Screen.Composers) }
            MenuRow(Icon.Library, "Albums") { state.go(Screen.Albums) }
            MenuRow(Icon.Wave, "Songs") { state.go(Screen.Tracks("Songs", state.tracks)) }
            if (state.tagStatus.isNotBlank()) {
                Text(state.tagStatus, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            }
            Heading("Smart Mixes")
            LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(state.mixes) { mix ->
                    val songs = remember(state.tracks, mix) { Library.inMix(state.tracks, mix) }
                    Column(Modifier.width(112.dp).clickable { state.go(Screen.Tracks(mix.name, songs)) }) {
                        MixCover(mix.name, Modifier.size(112.dp))
                        Text(mix.name, color = Ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        Text(songCount(songs.size), color = Muted, fontSize = 12.sp)
                    }
                }
            }
            if (recent.isNotEmpty()) Heading("Recently Added")
        }
        itemsIndexed(recent.chunked(2)) { _, row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { (name, songs) ->
                    Column(Modifier.weight(1f).clickable { state.go(Screen.Tracks(name, songs)) }) {
                        AlbumArt(songs.first(), Modifier.fillMaxWidth().aspectRatio(1f), 8.dp, 400)
                        Text(name, color = Ink, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        Text(artistOf(songs), color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

private fun songCount(n: Int) = if (n == 1) "1 song" else "$n songs"

private fun artistOf(songs: List<Track>): String {
    val names = songs.map { it.artist }.filter { it.isNotBlank() }.distinct()
    return when (names.size) {
        0 -> songCount(songs.size)
        1 -> names.first()
        else -> "Various artists"
    }
}

@Composable
private fun Heading(text: String) {
    Column(Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(18.dp))
        Text(text, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 20.dp, bottom = 10.dp))
    }
}

@Composable
private fun MixCover(name: String, modifier: Modifier) {
    val (top, bottom) = cover(name)
    BoxWithConstraints(modifier.clip(RoundedCornerShape(8.dp)).background(Brush.linearGradient(listOf(top, bottom))), contentAlignment = Alignment.Center) {
        IconGlyph(Icon.Note, Color.White.copy(alpha = 0.85f), maxWidth * 0.42f, null)
    }
}

@Composable
private fun MenuRow(icon: Icon, label: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            IconGlyph(icon, Accent, 24.dp, null)
            Text(label, color = Ink, fontSize = 20.sp, modifier = Modifier.weight(1f).padding(start = 16.dp))
            IconGlyph(Icon.Chevron, Muted.copy(alpha = 0.6f), 14.dp, null)
        }
        Hairline(60.dp)
    }
}

@Composable
private fun PlaylistsScreen(state: AppState) {
    Column(Modifier.fillMaxSize()) {
        Header("Playlists", { state.back() })
        LazyColumn(Modifier.weight(1f)) {
            items(state.mixes) { mix ->
                val songs = remember(state.tracks, mix) { Library.inMix(state.tracks, mix) }
                Column(Modifier.fillMaxWidth().clickable { state.go(Screen.Tracks(mix.name, songs)) }) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        MixCover(mix.name, Modifier.size(64.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(mix.name, color = Ink, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(songCount(songs.size), color = Muted, fontSize = 13.sp)
                        }
                        IconGlyph(Icon.Chevron, Muted.copy(alpha = 0.6f), 14.dp, null)
                    }
                    Hairline(98.dp)
                }
            }
        }
    }
}

private fun letterOf(name: String): Char = name.firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' } ?: '#'

/** The A–Z strip down the right edge: tap or drag to jump through a long list. */
@Composable
private fun AlphaIndex(names: List<String>, list: LazyListState, modifier: Modifier) {
    val firsts = remember(names) {
        val m = linkedMapOf<Char, Int>()
        names.forEachIndexed { i, n -> m.getOrPut(letterOf(n)) { i } }
        m.toList().sortedBy { it.first }
    }
    if (names.size < 30 || firsts.size < 2) return
    val scope = rememberCoroutineScope()
    fun jump(y: Float, height: Int) {
        val k = (y / height * firsts.size).toInt().coerceIn(0, firsts.size - 1)
        scope.launch { list.scrollToItem(firsts[k].second) }
    }
    Column(
        modifier.fillMaxHeight().width(28.dp)
            .pointerInput(firsts) { detectTapGestures { jump(it.y, size.height) } }
            .pointerInput(firsts) { detectVerticalDragGestures { change, _ -> jump(change.position.y, size.height) } },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        firsts.forEach { (letter, _) ->
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(letter.toString(), color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Albums, or artists: a list of covers that open their songs. */
@Composable
private fun GroupScreen(state: AppState, title: String, tracks: List<Track>, round: Boolean, groups: () -> List<Pair<String, List<Track>>>) {
    val list = remember(tracks) { groups() }
    val scroll = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        Header(title, { state.back() })
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize().padding(end = 22.dp), state = scroll) {
                items(list) { (name, songs) ->
                    Column(Modifier.fillMaxWidth().clickable { state.go(Screen.Tracks(name, songs)) }) {
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AlbumArt(songs.first(), Modifier.size(60.dp), if (round) 30.dp else 6.dp)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(name, color = Ink, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (round) songCount(songs.size) else artistOf(songs), color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Hairline(94.dp)
                    }
                }
            }
            AlphaIndex(list.map { it.first }, scroll, Modifier.align(Alignment.CenterEnd))
        }
    }
}

@Composable
private fun TrackRow(state: AppState, t: Track, onClick: () -> Unit) {
    val playing = state.nowTrack?.id == t.id
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            AlbumArt(t, Modifier.size(48.dp), 5.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(t.title, color = if (playing) Accent else Ink, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(t.artist, t.album).filter { it.isNotBlank() }.joinToString(" — "), color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (t.durationMs > 0) Text(fmt(t.durationMs), color = Muted, fontSize = 12.sp)
        }
        Hairline(80.dp)
    }
}

/** The iPod's pair of grey buttons with coloured lettering. */
@Composable
private fun ActionButton(icon: Icon, label: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(48.dp).clip(RoundedCornerShape(10.dp)).background(Card).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        IconGlyph(icon, Accent, 18.dp, null)
        Text(label, color = Accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun TracksScreen(state: AppState, title: String, list: List<Track>) {
    // Pick up song details read after this screen was opened.
    val fresh = remember(list, state.tracks) {
        val byId = state.tracks.associateBy { it.id }
        list.map { byId[it.id] ?: it }
    }
    val scroll = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        Header(title, { state.back() })
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ActionButton(Icon.Play, "Play", Modifier.weight(1f)) { state.play(fresh, 0) }
            ActionButton(Icon.Shuffle, "Shuffle", Modifier.weight(1f)) { state.play(fresh, fresh.indices.randomOrNull() ?: 0, shuffled = true) }
        }
        if (fresh.isEmpty()) {
            Message("No songs matched. Mixes match words in folder names, titles, artists and albums.")
            return@Column
        }
        Box(Modifier.weight(1f).padding(top = 10.dp)) {
            LazyColumn(Modifier.fillMaxSize().padding(end = if (title == "Songs") 22.dp else 0.dp), state = scroll) {
                itemsIndexed(fresh) { i, t -> TrackRow(state, t) { state.play(fresh, i) } }
            }
            // The whole library is in title order, so it gets the A–Z strip.
            if (title == "Songs") AlphaIndex(fresh.map { it.title }, scroll, Modifier.align(Alignment.CenterEnd))
        }
    }
}

@Composable
private fun SearchScreen(state: AppState) {
    var query by remember { mutableStateOf("") }
    val found = remember(query, state.tracks) {
        val words = query.lowercase().split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) emptyList() else state.tracks.filter { t -> words.all { t.searchText.contains(it) } }.take(300)
    }
    Column(Modifier.fillMaxSize()) {
        Header("Search", { state.back() })
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("Songs, artists or albums", color = Muted) },
            leadingIcon = { IconGlyph(Icon.Search, Muted, 18.dp, null) },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Ink, unfocusedTextColor = Ink, cursorColor = Accent,
                focusedContainerColor = Card, unfocusedContainerColor = Card,
                focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent
            )
        )
        if (query.isNotBlank() && found.isEmpty()) Message("Nothing found.")
        else LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
            itemsIndexed(found) { i, t -> TrackRow(state, t) { state.play(found, i) } }
        }
    }
}

private fun fmt(ms: Long): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

// ---------------------------------------------------------------- Now playing
@Composable
private fun NowScreen(state: AppState) {
    val c = state.controller
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(c) {
        while (c != null) {
            pos = c.currentPosition
            dur = c.duration.takeIf { it > 0 } ?: state.nowTrack?.durationMs ?: 0L
            delay(500)
        }
    }
    val playing = state.isPlaying
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            (state.nowTrack?.album ?: "Now playing"), color = Muted, fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 14.dp, bottom = 10.dp)
        )
        // Like the iPod, the cover stands forward while playing and steps back when paused.
        Box(Modifier.size(272.dp), contentAlignment = Alignment.Center) {
            AlbumArt(state.nowTrack, Modifier.size(if (playing) 272.dp else 228.dp).shadow(if (playing) 18.dp else 6.dp, RoundedCornerShape(12.dp)), 12.dp, 800)
        }
        Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
            Text(state.nowTitle.ifBlank { "Not playing" }, color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(state.nowArtist.ifBlank { state.nowTrack?.album ?: "Pick a song in the library" }, color = Accent, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Slider(
            value = dragging ?: if (dur > 0) pos.toFloat() / dur else 0f,
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { f -> c?.seekTo((f * dur).toLong()) }; dragging = null },
            colors = SliderDefaults.colors(thumbColor = Muted, activeTrackColor = Muted, inactiveTrackColor = Line)
        )
        Row(Modifier.fillMaxWidth()) {
            Text(fmt(pos), color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(if (dur > 0) "-" + fmt((dur - pos).coerceAtLeast(0)) else "0:00", color = Muted, fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(Icon.Previous, "Previous", 68.dp, Color.Transparent, Ink) { c?.seekToPrevious() }
            IconButton(if (playing) Icon.Pause else Icon.Play, if (playing) "Pause" else "Play", 82.dp, Color.Transparent, Ink) { state.togglePlay() }
            IconButton(Icon.Next, "Next", 68.dp, Color.Transparent, Ink) { c?.seekToNext() }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(Icon.Shuffle, if (state.shuffle) "Shuffle on" else "Shuffle off", 48.dp, if (state.shuffle) Card else Color.Transparent, Accent.copy(alpha = if (state.shuffle) 1f else 0.45f)) {
                c?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
            }
            val rep = state.repeatMode != Player.REPEAT_MODE_OFF
            val one = state.repeatMode == Player.REPEAT_MODE_ONE
            IconButton(if (one) Icon.RepeatOne else Icon.Repeat, if (one) "Repeat one" else if (rep) "Repeat all" else "Repeat off", 48.dp, if (rep) Card else Color.Transparent, Accent.copy(alpha = if (rep) 1f else 0.45f)) {
                c?.let {
                    it.repeatMode = when (it.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val eqLabel = if (SoundSettings.direct) "Direct" else if (SoundSettings.surround) "Surround" else SoundSettings.preset?.name?.takeIf { SoundSettings.eqOn } ?: "Off"
            InfoCard("EQ", eqLabel, Modifier.weight(1f)) { state.tab(Screen.Eq) }
            InfoCard("Sound", modesSummary(), Modifier.weight(1f)) { state.tab(Screen.Modes) }
        }
    }
}

private fun modesSummary(): String {
    val s = SoundSettings
    if (s.direct) return "Direct"
    if (s.surround) return "Surround"
    val parts = mutableListOf<String>()
    if (s.tube > 0) parts += TubeStyles.get(s.tube).short
    if (s.rumble > 0) parts += "Rumble"
    if (s.resonance > 0 || s.turntable > 0) parts += "Vinyl"
    if (s.width != 5) parts += "Stage"
    if (s.restore > 0) parts += "Restore"
    if (s.hiss > 0) parts += "Hiss"
    if (s.dsd) parts += "DSD style"
    if (s.mixing) parts += "Mix"
    return parts.joinToString(" · ").ifBlank { "Off" }
}

@Composable
private fun InfoCard(label: String, value: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Card).clickable(onClick = onClick).padding(12.dp)) {
        Text(label.uppercase(), color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
        Text(value, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------- EQ
internal fun displayName(ctx: Context, uri: Uri): String? =
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }

// ---------------------------------------------------------------- Sound modes
@Composable
private fun ModesScreen(state: AppState) {
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val tick = state.soundTick // read so the screen redraws on change
    fun apply(block: () -> Unit) {
        block(); SoundSettings.changed(); SoundSettings.save(ctx); state.soundTick = state.soundTick + 1
    }
    // Choosing an effect must be heard, so it leaves Direct and Surround.
    fun effect(block: () -> Unit) = apply { SoundSettings.direct = false; SoundSettings.surround = false; block() }
    // These also work on top of Surround, so only Direct has to go.
    fun live(block: () -> Unit) = apply { SoundSettings.direct = false; block() }
    var surroundError by remember { mutableStateOf("") }
    val surroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Couldn't open the file")
                apply { SoundSettings.importSurround(ctx, bytes); SoundSettings.surround = true; SoundSettings.direct = false }
                surroundError = ""
            } catch (e: Exception) {
                surroundError = "Couldn't use that file: ${e.message}"
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Header("Sound", null)
        ModeCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Direct", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("Bypasses EQ and every mode below", color = Muted, fontSize = 12.sp)
                }
                Switch(SoundSettings.direct, { v -> apply { SoundSettings.direct = v } }, colors = SwitchDefaults.colors(checkedTrackColor = SwitchOn, checkedThumbColor = Bg))
            }
        }
        ModeCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Surround", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("Your ClearAudio+ file. Replaces EQ and tube modes; clean-up and mix still work", color = Muted, fontSize = 12.sp)
                }
                Switch(
                    SoundSettings.surround, { v -> apply { SoundSettings.surround = v; if (v) SoundSettings.direct = false } },
                    enabled = SoundSettings.impulse != null,
                    colors = SwitchDefaults.colors(checkedTrackColor = SwitchOn, checkedThumbColor = Bg)
                )
            }
            Pill(if (SoundSettings.impulse == null) "Choose surround file" else "Replace file", false, Modifier.fillMaxWidth()) {
                surroundPicker.launch(arrayOf("audio/*"))
            }
            if (surroundError.isNotEmpty()) Text(surroundError, color = Muted, fontSize = 12.sp)
        }
        SectionTitle("Clean up and restore · live")
        ModeCard {
            Text("Restore, hiss removal and the instrument mix pause on files above 96 kHz, where the DX270 can't keep up.", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            LevelRow("Restore (DSEE-style)", "Rebuilds the highs lost in MP3 and streaming files, and sharpens attacks", SoundSettings.restore) { v -> live { SoundSettings.restore = v } }
            Spacer(Modifier.height(14.dp))
            LevelRow("Hiss removal", "Turns down steady background hiss, mainly in quiet passages", SoundSettings.hiss) { v -> live { SoundSettings.hiss = v } }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("DSD-style remaster", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("Softer, analogue-like treble and smoother rounding. Not a true DSD conversion", color = Muted, fontSize = 12.sp)
                }
                Switch(SoundSettings.dsd, { v -> live { SoundSettings.dsd = v } }, colors = SwitchDefaults.colors(checkedTrackColor = SwitchOn, checkedThumbColor = Bg))
            }
        }
        SectionTitle("Instrument mix · live")
        ModeSlider("Vocals", "Centred voice · 0 mutes, 5 as recorded", SoundSettings.vocals) { v -> live { SoundSettings.vocals = v } }
        ModeSlider("Drums", "Hits and percussion", SoundSettings.drums) { v -> live { SoundSettings.drums = v } }
        ModeSlider("Bass", "Everything low and steady", SoundSettings.bass) { v -> live { SoundSettings.bass = v } }
        ModeSlider("Other instruments", "Whatever is left", SoundSettings.instruments) { v -> live { SoundSettings.instruments = v } }
        ModeCard {
            Text("The mix is worked out from the sound itself, so instruments overlap a little. It is not a trained model.", color = Muted, fontSize = 12.sp)
            Pill("Reset mix", false, Modifier.fillMaxWidth().padding(top = 8.dp)) {
                apply { SoundSettings.vocals = 5; SoundSettings.drums = 5; SoundSettings.bass = 5; SoundSettings.instruments = 5 }
            }
        }
        SectionTitle("Quick presets")
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Hari Bass", false, Modifier.weight(1f)) {
                apply { SoundSettings.direct = false; SoundSettings.surround = false; SoundSettings.tube = 1; SoundSettings.rumble = 7; SoundSettings.resonance = 4; SoundSettings.turntable = 2; SoundSettings.width = 7 }
            }
            Pill("Vinyl Night", false, Modifier.weight(1f)) {
                apply { SoundSettings.direct = false; SoundSettings.surround = false; SoundSettings.tube = 1; SoundSettings.rumble = 2; SoundSettings.resonance = 6; SoundSettings.turntable = 6; SoundSettings.width = 5 }
            }
            Pill("All off", false, Modifier.weight(1f)) {
                apply {
                    SoundSettings.tube = 0; SoundSettings.rumble = 0; SoundSettings.resonance = 0; SoundSettings.turntable = 0; SoundSettings.width = 5
                    SoundSettings.restore = 0; SoundSettings.hiss = 0; SoundSettings.dsd = false
                    SoundSettings.vocals = 5; SoundSettings.drums = 5; SoundSettings.bass = 5; SoundSettings.instruments = 5
                }
            }
        }
        ModeCard {
            Text("Tube sound", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            val names = TubeStyles.all.map { it.label }
            names.chunked(2).forEachIndexed { r, row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEachIndexed { i, n ->
                        val idx = r * 2 + i
                        Pill(n, SoundSettings.tube == idx, Modifier.weight(1f)) { effect { SoundSettings.tube = idx } }
                    }
                }
            }
            Text(TubeStyles.get(SoundSettings.tube).hint, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        ModeSlider("Sub-bass rumble", "Lifts 20–60 Hz only, up to +10 dB", SoundSettings.rumble) { v -> effect { SoundSettings.rumble = v } }
        ModeSlider("Vinyl resonance", "Deeper, resonating bass notes", SoundSettings.resonance) { v -> effect { SoundSettings.resonance = v } }
        ModeSlider("Turntable warmth", "Warm mids, softer sibilance", SoundSettings.turntable) { v -> effect { SoundSettings.turntable = v } }
        ModeSlider("Soundstage", "5 = original · higher = wider stage", SoundSettings.width) { v -> effect { SoundSettings.width = v } }
        ModeCard {
            Text("Gain, output & hiss", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Gain and output are set by iBasso's system controls. For sensitive IEMs like the Legion, " +
                    "use Low gain to keep the background silent.",
                color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp)
            )
            Pill("Open sound settings", false, Modifier.fillMaxWidth()) {
                try { ctx.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS)) } catch (_: Exception) {}
            }
        }
    }
}

@Composable
internal fun ModeCard(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp)
    ) { content() }
}

/** Off, or one of three strengths, like the iPod's segmented control. */
@Composable
private fun LevelRow(title: String, hint: String, value: Int, onSet: (Int) -> Unit) {
    Text(title, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    Text(hint, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("Off", "Low", "Medium", "High").forEachIndexed { i, label ->
            Pill(label, value == i, Modifier.weight(1f)) { onSet(i) }
        }
    }
}

@Composable
private fun ModeSlider(title: String, hint: String, value: Int, onSet: (Int) -> Unit) {
    ModeCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(hint, color = Muted, fontSize = 12.sp)
            }
            Text(value.toString(), color = Accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton("−", 40.dp, Raised, Ink) { if (value > 0) onSet(value - 1) }
            Row(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                for (step in 1..10) {
                    Box(Modifier.weight(1f).height(40.dp).clickable { onSet(step) }.padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(if (step <= value) Accent else Line))
                    }
                }
            }
            RoundButton("+", 40.dp, Raised, Ink) { if (value < 10) onSet(value + 1) }
        }
    }
}



// ---------------------------------------------------------------- Support: crashes, safe mode, updates
@Composable
private fun Banner(text: String, action: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
            .background(color).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, color = Bg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(action, color = Bg, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Banners(state: AppState) {
    if (state.safeMode) Banner("Safe mode: effects are off after a crash", "Details", Color(0xFFFF8A65)) { state.go(Screen.Support) }
    if (state.pendingCrash != null) Banner("Hari Player crashed last time", "Send report", Accent) { state.go(Screen.Support) }
    state.update?.let { u -> Banner("Update ready: build ${u.versionCode}", "Install", Color(0xFF4FD1C5)) { state.go(Screen.Support) } }
}

private fun copyText(ctx: Context, text: String) {
    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Hari Player report", text))
}

private fun openMango(ctx: Context): Boolean {
    val pm = ctx.packageManager
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    @Suppress("DEPRECATION")
    val hit = pm.queryIntentActivities(launcher, 0).firstOrNull {
        it.loadLabel(pm).toString().contains("mango", ignoreCase = true) ||
            it.activityInfo.packageName.contains("mango", ignoreCase = true)
    } ?: return false
    val intent = pm.getLaunchIntentForPackage(hit.activityInfo.packageName) ?: return false
    ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    return true
}

@Composable
private fun SupportScreen(state: AppState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf("") }
    var autoRoot by remember { mutableStateOf(Updater.autoRootInstall(ctx)) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Header("App & support", { state.back() })
        Text(
            "Hari Player ${BuildConfig.VERSION_NAME} · build ${BuildConfig.VERSION_CODE}",
            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp)
        )

        ModeCard {
            Text("Updates over Wi-Fi", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(state.updateStatus.ifBlank { "Not checked yet." }, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Check now", false, Modifier.weight(1f)) { scope.launch { state.checkForUpdate(ctx, installIfAuto = false) } }
                if (state.update != null) Pill(if (state.updateBusy) "Working…" else "Install", true, Modifier.weight(1f)) {
                    scope.launch { state.installUpdate(ctx) }
                }
            }
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Install updates automatically", color = Ink, fontSize = 14.sp)
                    Text("Uses root (Magisk) to skip the confirm screen. Magisk asks once.", color = Muted, fontSize = 12.sp)
                }
                Switch(autoRoot, { v ->
                    autoRoot = v
                    Updater.setAutoRootInstall(ctx, v)
                    if (v) scope.launch {
                        val ok = withContext(Dispatchers.IO) { Updater.hasRoot() }
                        if (!ok) { autoRoot = false; Updater.setAutoRootInstall(ctx, false); state.updateStatus = "Root not granted – updates will ask you to confirm." }
                    }
                }, colors = SwitchDefaults.colors(checkedTrackColor = SwitchOn, checkedThumbColor = Bg))
            }
        }

        ModeCard {
            Text("Problem reports", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            val crash = state.pendingCrash
            if (crash != null) {
                Text("The app crashed last time. Send the report so it can be fixed.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Email crash report", true, Modifier.weight(1f)) {
                        ctx.startActivity(CrashReporter.emailIntent(crash))
                        CrashReporter.markReportHandled(ctx); state.refreshSupport(ctx)
                    }
                    Pill("Copy", false, Modifier.weight(1f)) { copyText(ctx, crash); note = "Copied – paste it into Claude." }
                }
            } else {
                Text("No crash recorded. For anything else odd, send a diagnostic report.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Email diagnostic report", false, Modifier.weight(1f)) {
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { CrashReporter.diagnosticReport(ctx) }
                        ctx.startActivity(CrashReporter.emailIntent(r))
                    }
                }
                Pill("Copy", false, Modifier.weight(1f)) {
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { CrashReporter.diagnosticReport(ctx) }
                        copyText(ctx, r); note = "Copied – paste it into Claude."
                    }
                }
            }
            if (note.isNotBlank()) Text(note, color = Accent, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }

        ModeCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Safe mode", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("Starts with every effect off. Turns on by itself after two crashes in a row.", color = Muted, fontSize = 12.sp)
                }
                Switch(state.safeMode, { v ->
                    CrashReporter.setSafeMode(ctx, v)
                    SoundSettings.direct = v; SoundSettings.changed(); SoundSettings.save(ctx)
                    state.refreshSupport(ctx)
                }, colors = SwitchDefaults.colors(checkedTrackColor = SwitchOn, checkedThumbColor = Bg))
            }
        }

        ModeCard {
            Text("Back to iBasso's player", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Hari Player is an ordinary app. It never changes the DX270's system, firmware or Mango. " +
                    "Uninstalling it leaves the player exactly as it was.",
                color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Open Mango", false, Modifier.weight(1f)) {
                    if (!openMango(ctx)) note = "Couldn't find Mango – open it from the home screen."
                }
                Pill("Uninstall Hari Player", false, Modifier.weight(1f)) {
                    @Suppress("DEPRECATION")
                    ctx.startActivity(Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
    }
}
