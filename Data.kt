package com.spin.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate

data class Album(val artist: String, val title: String, val year: String, val genre: String, val art: String = "", val id: Long = 0, val fresh: Boolean = false) {
    val key get() = "$artist|$title".lowercase()
    fun json() = JSONObject().put("artist", artist).put("title", title).put("year", year).put("genre", genre).put("art", art).put("id", id).put("fresh", fresh)
}
fun JSONObject.album() = Album(getString("artist"), getString("title"), getString("year"), getString("genre"), optString("art"), optLong("id"), optBoolean("fresh"))

val genres = listOf("Indie Rock", "Alternative", "Hard Rock", "Post-Grunge", "Classic Rock", "Psychedelic Pop", "Hip-Hop", "Jazz", "Neo-Soul", "Electronic", "Ambient", "Shoegaze", "City Pop", "Funk", "Acoustic Folk")

val offline = """
Radiohead;In Rainbows;2007;Alternative
Jeff Buckley;Grace;1994;Alternative
The Strokes;Is This It;2001;Indie Rock
Arcade Fire;Funeral;2004;Indie Rock
Led Zeppelin;Led Zeppelin IV;1971;Hard Rock
AC/DC;Back in Black;1980;Hard Rock
Foo Fighters;The Colour and the Shape;1997;Post-Grunge
Fleetwood Mac;Rumours;1977;Classic Rock
The Beatles;Abbey Road;1969;Classic Rock
Tame Impala;Currents;2015;Psychedelic Pop
Kendrick Lamar;To Pimp a Butterfly;2015;Hip-Hop
A Tribe Called Quest;The Low End Theory;1991;Hip-Hop
Miles Davis;Kind of Blue;1959;Jazz
John Coltrane;A Love Supreme;1965;Jazz
D'Angelo;Voodoo;2000;Neo-Soul
Erykah Badu;Baduizm;1997;Neo-Soul
Daft Punk;Discovery;2001;Electronic
Massive Attack;Mezzanine;1998;Electronic
Brian Eno;Ambient 1: Music for Airports;1978;Ambient
My Bloody Valentine;Loveless;1991;Shoegaze
Tatsuro Yamashita;For You;1982;City Pop
Stevie Wonder;Innervisions;1973;Funk
Nick Drake;Pink Moon;1972;Acoustic Folk
Lorde;Melodrama;2017;Pop
Marvin Gaye;What's Going On;1971;Soul
""".trim().lines().map { val p = it.split(";"); Album(p[0], p[1], p[2], p[3]) }

fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

private suspend fun results(url: String): List<JSONObject> = withContext(Dispatchers.IO) {
    runCatching {
        val c = URL(url).openConnection().apply { connectTimeout = 5000; readTimeout = 5000 }
        val a = JSONObject(c.getInputStream().bufferedReader().use { it.readText() }).getJSONArray("results")
        List(a.length()) { a.getJSONObject(it) }
    }.getOrDefault(emptyList())
}

private fun JSONObject.remote() = Album(optString("artistName"), optString("collectionName"), optString("releaseDate").take(4),
    optString("primaryGenreName"), optString("artworkUrl100").replace("100x100", "600x600"), optLong("collectionId"))

suspend fun enrich(a: Album): Album {
    if (a.id != 0L) return a
    val hit = results("https://itunes.apple.com/search?entity=album&limit=10&term=" + enc("${a.artist} ${a.title}"))
        .map { it.remote() }.firstOrNull { it.artist.equals(a.artist, true) && it.title.startsWith(a.title, true) }
    return if (hit == null) a else a.copy(art = hit.art, id = hit.id)
}

suspend fun tracks(id: Long): List<String> = if (id == 0L) emptyList() else
    results("https://itunes.apple.com/lookup?entity=song&id=$id").filter { it.optString("wrapperType") == "track" }.map { it.optString("trackName") }

class Store(context: Context) {
    private val p = context.getSharedPreferences("spin", Context.MODE_PRIVATE)
    fun strings(k: String): Set<String> = p.getStringSet(k, emptySet())!!.toSet()
    fun add(k: String, v: String) = p.edit().putStringSet(k, strings(k) + v).apply()
    fun toggle(k: String, v: String) = p.edit().putStringSet(k, if (v in strings(k)) strings(k) - v else strings(k) + v).apply()

    fun journal(): List<JSONObject> = JSONArray(p.getString("journal", "[]")).let { a -> List(a.length()) { a.getJSONObject(it) } }
    private fun save(list: List<JSONObject>) = p.edit().putString("journal", JSONArray(list).toString()).apply()
    fun log(a: Album, stars: Float, note: String) {
        add("seen", a.key); add("days", LocalDate.now().toString())
        save(listOf(a.json().put("stars", stars.toDouble()).put("note", note).put("date", LocalDate.now().toString())) + journal().filter { it.album().key != a.key })
    }
    fun delete(key: String) = save(journal().filter { it.album().key != key })

    fun current(): Album? = p.getString("drop", null)?.takeIf { p.getString("day", "") == LocalDate.now().toString() }?.let { JSONObject(it).album() }
    fun keep(a: Album) = p.edit().putString("day", LocalDate.now().toString()).putString("drop", a.json().toString()).apply()

    suspend fun deal(): Album? {
        val seen = strings("seen")
        val explore = strings("explore")
        var fresh: Album? = null
        if (explore.isNotEmpty() && (1..4).random() == 1) {
            val g = explore.random()
            fresh = results("https://itunes.apple.com/search?entity=album&limit=50&term=" + enc(g))
                .map { it.remote().copy(genre = g, fresh = true) }.filter { it.key !in seen }.randomOrNull()
        }
        val liked = journal().filter { it.getDouble("stars") >= 4 }.map { it.album() }
        val pool = offline.filter { it.key !in seen }.flatMap { a ->
            var w = 4
            if (liked.any { it.artist == a.artist }) w += 8
            if (liked.any { it.genre == a.genre }) w += 4
            if (a.artist in strings("badArtists")) w = 1
            else if (a.genre in strings("badGenres")) w = 2
            List(w) { a }
        }
        val pick = fresh ?: pool.randomOrNull() ?: return null
        add("seen", pick.key)
        return enrich(pick).also { keep(it) }
    }

    fun streak(): Int {
        val days = strings("days")
        var d = LocalDate.now()
        if (d.toString() !in days) d = d.minusDays(1)
        var n = 0
        while (d.toString() in days) { n++; d = d.minusDays(1) }
        return n
    }
    fun erase() = p.edit().clear().apply()
}
