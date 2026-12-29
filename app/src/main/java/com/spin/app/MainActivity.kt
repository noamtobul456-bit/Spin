@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.spin.app

import android.content.*
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.time.LocalDate

val Ice = Color(0xFFEAF4FF)
val Frost = Color(0xFFB8D4EE)
val Card = Color(0xFF121215)
val Muted = Color(0xFF8E8E93)
val Round = RoundedCornerShape(24.dp)

class MainActivity : ComponentActivity() {
    private var day by mutableStateOf(LocalDate.now().toString())
    override fun onResume() { super.onResume(); day = LocalDate.now().toString() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val store = Store(applicationContext)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Ice, onPrimary = Color.Black, surface = Card, background = Color.Black, secondary = Frost)) {
                Surface(color = Color.Black, contentColor = Color.White) { App(store, day) }
            }
        }
    }
}

@Composable
fun Pill(text: String, main: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.96f else 1f, spring(0.82f, 360f), label = "press")
    val haptic = LocalHapticFeedback.current
    Box(modifier.scale(s).clip(Round).background(if (main) Ice else Card).clickable(source, null) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick()
    }.padding(horizontal = 18.dp, vertical = 13.dp), Alignment.Center) {
        Text(text, color = if (main) Color.Black else Color.White, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun Title(text: String) = Text(text, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)

fun open(context: Context, store: Store, query: String) {
    val spotify = "spotify" in store.strings("app")
    val url = if (spotify) "https://open.spotify.com/search/" + Uri.encode(query) else "https://music.youtube.com/search?q=" + enc(query)
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    if (!spotify) context.packageManager.queryIntentActivities(intent, 0)
        .firstOrNull { it.loadLabel(context.packageManager).toString().contains("mochy", true) }
        ?.let { intent.setClassName(it.activityInfo.packageName, it.activityInfo.name) }
    runCatching { context.startActivity(intent) }.onFailure {
        runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "Open with")) }
    }
}

@Composable
fun App(store: Store, day: String) {
    var tab by remember { mutableIntStateOf(0) }
    var rev by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        AnimatedContent(tab, Modifier.weight(1f), label = "tabs") { t ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                key(rev) {
                    when (t) {
                        0 -> Today(store, day) { rev++ }
                        1 -> Journal(store) { rev++ }
                        else -> Taste(store) { rev++ }
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.CenterHorizontally).padding(8.dp).clip(Round).background(Card).padding(4.dp)) {
            listOf("Today", "Journal", "Taste").forEachIndexed { i, name -> Pill(name, tab == i) { tab = i } }
        }
    }
}

@Composable
fun Today(store: Store, day: String, changed: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var album by remember { mutableStateOf<Album?>(null) }
    var list by remember { mutableStateOf(emptyList<String>()) }
    var loading by remember { mutableStateOf(true) }
    var rating by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf("$day-open" in store.strings("revealed")) }
    LaunchedEffect(day) {
        revealed = "$day-open" in store.strings("revealed")
        album = store.current()?.let { enrich(it).also(store::keep) } ?: store.deal()
        loading = false
        list = tracks(album?.id ?: 0)
    }
    fun replace() {
        if (loading) return
        loading = true
        scope.launch { album = store.deal(); list = tracks(album?.id ?: 0); loading = false }
    }
    Text("${store.streak()} day streak", color = if (revealed) Ice else Muted,
        modifier = Modifier.border(1.dp, if (revealed) Ice.copy(0.25f) else Color(0x14FFFFFF), Round).padding(14.dp, 8.dp))
    val a = album
    if (a == null) {
        Text(if (loading) "" else "You’ve heard every saved album. Pick a genre in Taste and try again online.", color = Muted)
        if (!loading) Pill("Try again") { replace() }
        return
    }
    AnimatedContent(revealed, label = "reveal") { shown ->
        if (!shown) Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            Pill("Reveal today’s album", modifier = Modifier.fillMaxSize()) {
                store.add("revealed", "$day-open"); store.add("days", day); revealed = true
            }
        } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AsyncImage(a.art.ifEmpty { null }, a.title, Modifier.fillMaxWidth().aspectRatio(1f).clip(Round).background(Card))
            Title(a.title)
            Text("${a.artist}, ${a.year}. ${a.genre}", color = Muted)
            if (a.fresh) Text("Something New", color = Frost)
            Pill("Open in " + if ("spotify" in store.strings("app")) "Spotify" else "Mochy", true, Modifier.fillMaxWidth()) { open(context, store, "${a.artist} ${a.title}") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Rate & Log") { rating = true }
                Pill("Copy") {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Album", "${a.artist} — ${a.title}"))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Already Know This") { store.log(a, 0f, ""); replace() }
                Pill("Not For Me") { store.add("badArtists", a.artist); store.add("badGenres", a.genre); replace() }
            }
            list.forEachIndexed { i, song ->
                Text("${i + 1}  $song", Modifier.fillMaxWidth().clickable { open(context, store, "${a.artist} $song") }.padding(vertical = 8.dp))
            }
        }
    }
    if (rating) ModalBottomSheet(onDismissRequest = { rating = false }, containerColor = Card) {
        var stars by remember { mutableFloatStateOf(4f) }
        var note by remember { mutableStateOf("") }
        val haptic = LocalHapticFeedback.current
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("$stars ★", fontSize = 28.sp, color = Frost)
            Slider(stars, { if (it != stars) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); stars = it }, valueRange = 0.5f..5f, steps = 8)
            OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Note") }, shape = Round)
            Pill("Save", true, Modifier.fillMaxWidth()) { store.log(a, stars, note); rating = false; changed() }
        }
    }
}

@Composable
fun Journal(store: Store, changed: () -> Unit) {
    val context = LocalContext.current
    var high by remember { mutableStateOf(false) }
    val all = store.journal()
    val rated = all.map { it.getDouble("stars") }.filter { it > 0 }
    Title("Journal")
    Text("${all.size} logged" + if (rated.isEmpty()) "" else ", %.1f average".format(rated.average()), color = Muted)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("All", !high) { high = false }
        Pill("4+ Stars", high) { high = true }
    }
    all.filter { !high || it.getDouble("stars") >= 4 }.forEach { e ->
        val a = e.album()
        Column(Modifier.fillMaxWidth().clip(Round).background(Card).clickable { open(context, store, "${a.artist} ${a.title}") }.padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AsyncImage(a.art.ifEmpty { null }, a.title, Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)))
                Column {
                    Text(a.title)
                    Text("${a.artist}, ${a.year}", color = Muted)
                    Text((if (e.getDouble("stars") > 0) "${e.getDouble("stars")} ★  " else "") + e.getString("date"), color = Frost)
                }
            }
            if (e.getString("note").isNotEmpty()) Text(e.getString("note"))
            Text("Delete", Modifier.clickable { store.delete(a.key); changed() }.padding(top = 12.dp), color = Muted)
        }
    }
}

@Composable
fun Taste(store: Store, changed: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Title("Taste")
    Text("Explore on purpose", color = Muted)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        genres.forEach { g -> Pill(g, g in store.strings("explore")) { store.toggle("explore", g); changed() } }
    }
    Text("Open music in", color = Muted)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val spotify = "spotify" in store.strings("app")
        Pill("Mochy", !spotify) { if (spotify) store.toggle("app", "spotify"); changed() }
        Pill("Spotify", spotify) { if (!spotify) store.toggle("app", "spotify"); changed() }
    }
    Pill("Erase All Data") { confirm = true }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, containerColor = Card,
        title = { Text("Erase all data?") }, text = { Text("Your journal and history will be removed.") },
        confirmButton = { Pill("Erase", true) { store.erase(); confirm = false; changed() } },
        dismissButton = { Pill("Cancel") { confirm = false } })
}
