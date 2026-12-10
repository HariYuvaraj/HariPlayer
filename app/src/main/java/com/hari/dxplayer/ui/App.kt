package com.hari.dxplayer.ui

import android.Manifest
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.graphics.lerp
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
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.graphics.asAndroidBitmap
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
internal val Bg = Color(0xFF0B0B0E)
internal val Card = Color(0xFF17181D)
internal val Raised = Color(0xFF22242B)
internal val Line = Color(0xFF2E3038)
internal val Ink = Color(0xFFF2F2F4)
internal val Muted = Color(0xFFA9ACB6)
internal val Accent = Color(0xFFF5B54A)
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

    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = Card)) {
        Box(Modifier.fillMaxSize().background(Bg)) {
            when {
                state.permissionDenied -> Message("Hari Player needs permission to read your music. Allow it in Settings › Apps › Hari Player › Permissions.")
                state.loading -> Message("Reading your music library…")
                else -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        when (val s = state.screen) {
                            Screen.Home -> HomeScreen(state)
                            Screen.Composers -> GroupScreen(state, "Composers", state.tracks) { state.composerGroups() }
                            Screen.Albums -> GroupScreen(state, "Albums", state.tracks) { state.albumGroups() }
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
            IconButton(Icon.Back, "Back", 44.dp, Card, Ink, onClick = onBack)
            Spacer(Modifier.width(12.dp))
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

/** The artwork's average colour, used to tint the Now playing screen. */
private fun tintOf(art: ImageBitmap?): Color {
    if (art == null) return Color(0xFF3A2A10)
    return try {
        val soft = art.asAndroidBitmap().copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        val one = android.graphics.Bitmap.createScaledBitmap(soft, 1, 1, true)
        lerp(Color(one.getPixel(0, 0)), Color.Black, 0.35f)
    } catch (e: Exception) {
        Color(0xFF3A2A10)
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

// ---------------------------------------------------------------- Library
@Composable
private fun HomeScreen(state: AppState) {
    val albums = remember(state.tracks) { state.albumGroups().size }
    val composers = remember(state.tracks) { state.composerGroups().size }
    Column(Modifier.fillMaxSize()) {
        Header("Library", null) {
            IconButton(Icon.Search, "Search", 44.dp, Card, Ink) { state.go(Screen.Search) }
            Spacer(Modifier.width(8.dp))
            IconButton(Icon.Gear, "Settings", 44.dp, Card, Ink) { state.go(Screen.Support) }
        }
        Banners(state)
        LazyColumn(Modifier.weight(1f)) {
            item {
                MenuRow("All songs", "${state.tracks.size}") { state.go(Screen.Tracks("All songs", state.tracks)) }
                MenuRow("Albums", "$albums") { state.go(Screen.Albums) }
                MenuRow("Composers & artists", "$composers") { state.go(Screen.Composers) }
                if (state.tagStatus.isNotBlank()) {
                    Text(state.tagStatus, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
                SectionTitle("Smart mixes")
            }
            itemsIndexed(state.mixes.chunked(2)) { _, row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { mix ->
                        val songs = remember(state.tracks, mix) { Library.inMix(state.tracks, mix) }
                        val (top, bottom) = cover(mix.name)
                        Column(
                            Modifier.weight(1f).height(92.dp).clip(RoundedCornerShape(18.dp))
                                .background(Brush.linearGradient(listOf(top, bottom)))
                                .clickable { state.go(Screen.Tracks(mix.name, songs)) }.padding(14.dp),
                            verticalArrangement = Arrangement.Bottom
                        ) {
                            Text(mix.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (songs.size == 1) "1 song" else "${songs.size} songs", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            item { Spacer(Modifier.height(10.dp)) }
        }
    }
}

@Composable
private fun MenuRow(label: String, count: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(count, color = Muted, fontSize = 14.sp)
            Spacer(Modifier.width(10.dp))
            IconGlyph(Icon.Chevron, Muted, 14.dp, null)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
    }
}

/** Albums, or composers: a list of covers that open their songs. */
@Composable
private fun GroupScreen(state: AppState, title: String, tracks: List<Track>, groups: () -> List<Pair<String, List<Track>>>) {
    val list = remember(tracks) { groups() }
    Column(Modifier.fillMaxSize()) {
        Header(title, { state.back() })
        LazyColumn(Modifier.weight(1f)) {
            items(list) { (name, songs) ->
                Row(
                    Modifier.fillMaxWidth().clickable { state.go(Screen.Tracks(name, songs)) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AlbumArt(songs.first(), Modifier.size(56.dp), 10.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(name, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (songs.size == 1) "1 song" else "${songs.size} songs", color = Muted, fontSize = 12.sp)
                    }
                    IconGlyph(Icon.Chevron, Muted, 14.dp, null)
                }
            }
        }
    }
}

@Composable
private fun TrackRow(state: AppState, t: Track, onClick: () -> Unit) {
    val playing = state.nowTrack?.id == t.id
    Row(
        Modifier.fillMaxWidth().background(if (playing) Card else Color.Transparent).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AlbumArt(t, Modifier.size(48.dp), 8.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(t.title, color = if (playing) Accent else Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(t.artist, t.album).filter { it.isNotBlank() }.joinToString(" · "), color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (t.durationMs > 0) Text(fmt(t.durationMs), color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun TracksScreen(state: AppState, title: String, list: List<Track>) {
    // Pick up song details read after this screen was opened.
    val fresh = remember(list, state.tracks) {
        val byId = state.tracks.associateBy { it.id }
        list.map { byId[it.id] ?: it }
    }
    Column(Modifier.fillMaxSize()) {
        Header(title, { state.back() })
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill("Play all", true, Modifier.weight(1f)) { state.play(fresh, 0) }
            Pill("Shuffle", false, Modifier.weight(1f)) { state.play(fresh, fresh.indices.randomOrNull() ?: 0, shuffled = true) }
        }
        if (fresh.isEmpty()) {
            Message("No songs matched. Mixes match words in folder names, titles, artists and albums.")
            return@Column
        }
        LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
            itemsIndexed(fresh) { i, t -> TrackRow(state, t) { state.play(fresh, i) } }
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
            placeholder = { Text("Song, artist or album", color = Muted) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Ink, unfocusedTextColor = Ink, cursorColor = Accent,
                focusedBorderColor = Accent, unfocusedBorderColor = Line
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
    val tint = tintOf(rememberArt(state.nowTrack, 800))
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(tint, Bg)))
            .verticalScroll(rememberScrollState()).padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            (state.nowTrack?.album ?: "Now playing").uppercase(), color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 14.dp, bottom = 12.dp)
        )
        AlbumArt(state.nowTrack, Modifier.size(300.dp).shadow(24.dp, RoundedCornerShape(18.dp)), 18.dp, 800)
        Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
            Text(state.nowTitle.ifBlank { "Nothing playing" }, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(state.nowArtist.ifBlank { state.nowTrack?.album ?: "Pick a song in the library" }, color = Color.White.copy(alpha = 0.65f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Slider(
            value = dragging ?: if (dur > 0) pos.toFloat() / dur else 0f,
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { f -> c?.seekTo((f * dur).toLong()) }; dragging = null },
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = 0.2f))
        )
        Row(Modifier.fillMaxWidth()) {
            Text(fmt(pos), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(fmt(dur), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(Icon.Shuffle, if (state.shuffle) "Shuffle on" else "Shuffle off", 48.dp, Color.Transparent, if (state.shuffle) Accent else Muted) {
                c?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
            }
            IconButton(Icon.Previous, "Previous", 60.dp, Color.Transparent, Ink) { c?.seekToPrevious() }
            IconButton(if (state.isPlaying) Icon.Pause else Icon.Play, if (state.isPlaying) "Pause" else "Play", 76.dp, Color.White, Color.Black) { state.togglePlay() }
            IconButton(Icon.Next, "Next", 60.dp, Color.Transparent, Ink) { c?.seekToNext() }
            val rep = state.repeatMode != Player.REPEAT_MODE_OFF
            val one = state.repeatMode == Player.REPEAT_MODE_ONE
            IconButton(if (one) Icon.RepeatOne else Icon.Repeat, if (one) "Repeat one" else if (rep) "Repeat all" else "Repeat off", 48.dp, Color.Transparent, if (rep) Accent else Muted) {
                c?.let {
                    it.repeatMode = when (it.repeatMode) {
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                        else -> Player.REPEAT_MODE_OFF
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                Switch(SoundSettings.direct, { v -> apply { SoundSettings.direct = v } }, colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Bg))
            }
        }
        ModeCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Surround", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("Your ClearAudio+ file. Replaces EQ and the modes below while on", color = Muted, fontSize = 12.sp)
                }
                Switch(
                    SoundSettings.surround, { v -> apply { SoundSettings.surround = v; if (v) SoundSettings.direct = false } },
                    enabled = SoundSettings.impulse != null,
                    colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Bg)
                )
            }
            Pill(if (SoundSettings.impulse == null) "Choose surround file" else "Replace file", false, Modifier.fillMaxWidth()) {
                surroundPicker.launch(arrayOf("audio/*"))
            }
            if (surroundError.isNotEmpty()) Text(surroundError, color = Muted, fontSize = 12.sp)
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
                apply { SoundSettings.tube = 0; SoundSettings.rumble = 0; SoundSettings.resonance = 0; SoundSettings.turntable = 0; SoundSettings.width = 5 }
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
        ModeCard {
            Text("Coming from Stem Studio (PC)", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "DSD remastering, AI restore (DSEE-style), AI hiss removal and instrument mixing are too heavy to run " +
                    "live on the DX270. They will be prepared on your PC and played here as files.",
                color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

@Composable
internal fun ModeCard(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(Card).padding(14.dp)
    ) { content() }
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
                }, colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Bg))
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
                }, colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Bg))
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
