package dev.arnold.ahorroextremo

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.text.Normalizer

class Mp3Track(
    val id: Long,
    val title: String,
    val artist: String,
    val uri: Uri,
    val durationMs: Long,
    val sortKey: String,
    val section: Char
)

object Mp3Prefs {
    private fun p(c: Context) = c.getSharedPreferences("mp3", Context.MODE_PRIVATE)

    fun lastUri(c: Context): String? = p(c).getString("lastUri", null)
    fun setLastUri(c: Context, v: String?) {
        val e = p(c).edit()
        if (v == null) e.remove("lastUri") else e.putString("lastUri", v)
        e.apply()
    }

    fun lastTitle(c: Context): String = p(c).getString("lastTitle", "") ?: ""
    fun setLastTitle(c: Context, v: String) {
        p(c).edit().putString("lastTitle", v).apply()
    }

    fun lastArtist(c: Context): String = p(c).getString("lastArtist", "") ?: ""
    fun setLastArtist(c: Context, v: String) {
        p(c).edit().putString("lastArtist", v).apply()
    }

    fun lastPositionMs(c: Context): Int = p(c).getInt("lastPos", 0).coerceAtLeast(0)
    fun setLastPositionMs(c: Context, v: Int) {
        p(c).edit().putInt("lastPos", v.coerceAtLeast(0)).apply()
    }

    fun shuffle(c: Context): Boolean = p(c).getBoolean("shuffle", false)
    fun setShuffle(c: Context, v: Boolean) {
        p(c).edit().putBoolean("shuffle", v).apply()
    }

    fun repeat(c: Context): Boolean = p(c).getBoolean("repeat", false)
    fun setRepeat(c: Context, v: Boolean) {
        p(c).edit().putBoolean("repeat", v).apply()
    }

    fun boostPercent(c: Context): Int = p(c).getInt("boost", 100).coerceIn(100, 150)
    fun setBoostPercent(c: Context, v: Int) {
        p(c).edit().putInt("boost", v.coerceIn(100, 150)).apply()
    }

    fun favorites(c: Context): Set<String> = HashSet(p(c).getStringSet("favorites", emptySet()) ?: emptySet())
    fun isFavorite(c: Context, uri: String): Boolean = uri in favorites(c)
    fun toggleFavorite(c: Context, uri: String): Boolean {
        val s = HashSet(favorites(c))
        val nowFav = if (uri in s) { s -= uri; false } else { s += uri; true }
        p(c).edit().putStringSet("favorites", s).apply()
        return nowFav
    }
}

object Mp3Repository {
    private val ACCENTS = Regex("\\p{InCombiningDiacriticalMarks}+")

    fun normalize(s: String): String {
        val n = Normalizer.normalize(s, Normalizer.Form.NFD)
        return ACCENTS.replace(n, "").lowercase().trim()
    }

    private fun sectionOf(sortKey: String): Char {
        val ch = sortKey.firstOrNull()?.uppercaseChar() ?: '#'
        return if (ch in 'A'..'Z') ch else '#'
    }

    fun formatTime(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val min = totalSec / 60
        val sec = totalSec % 60
        return String.format("%d:%02d", min, sec)
    }

    /** Automatically scans all MP3 and music audio files on the device via MediaStore. */
    fun loadAll(context: Context): List<Mp3Track> {
        val out = ArrayList<Mp3Track>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.IS_MUSIC
        )
        val selection =
            "${MediaStore.Audio.Media.MIME_TYPE} = ? OR ${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ? OR ${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val selectionArgs = arrayOf("audio/mpeg", "%.mp3")

        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val durCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)

                while (cursor.moveToNext()) {
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
                    val disp = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                    val dur = if (durCol >= 0) cursor.getLong(durCol).coerceAtLeast(0L) else 0L
                    val isMp3 = disp.endsWith(".mp3", ignoreCase = true) || mime.equals("audio/mpeg", ignoreCase = true)
                    if (!isMp3 && dur in 1L..4999L) continue

                    val id = cursor.getLong(idCol)
                    val metaTitle = if (titleCol >= 0) cursor.getString(titleCol)?.trim().orEmpty() else ""
                    val rawTitle = when {
                        metaTitle.isNotBlank() && !metaTitle.equals("<unknown>", ignoreCase = true) -> metaTitle
                        disp.isNotBlank() -> disp.substringBeforeLast('.')
                        else -> "Audio"
                    }
                    val metaArtist = if (artistCol >= 0) cursor.getString(artistCol)?.trim().orEmpty() else ""
                    val cleanArtist = if (metaArtist.isBlank() || metaArtist.equals("<unknown>", ignoreCase = true)) {
                        "Biblioteca local"
                    } else {
                        metaArtist
                    }
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    val sk = normalize(rawTitle)
                    out += Mp3Track(id, rawTitle, cleanArtist, uri, dur, sk, sectionOf(sk))
                }
            }
        }
        return out.sortedWith(compareBy<Mp3Track> { it.sortKey }.thenBy { it.title.lowercase() })
    }
}

object Mp3State {
    @Volatile var queue: List<Mp3Track> = emptyList()
    @Volatile var index: Int = -1
    @Volatile var isPlaying: Boolean = false
    @Volatile var durationMs: Int = 0
    @Volatile var positionMs: Int = 0
    @Volatile var currentTitle: String = ""
    @Volatile var currentArtist: String = ""
    @Volatile var boostPercent: Int = 100

    fun currentTrack(): Mp3Track? {
        val q = queue
        val i = index
        return if (i in q.indices) q[i] else null
    }

    private val listeners = ArrayList<() -> Unit>()

    fun addListener(l: () -> Unit) {
        synchronized(listeners) {
            if (l !in listeners) listeners += l
        }
    }

    fun removeListener(l: () -> Unit) {
        synchronized(listeners) { listeners.remove(l) }
    }

    fun notifyChanged() {
        val copy = synchronized(listeners) { ArrayList(listeners) }
        copy.forEach { runCatching { it() } }
    }
}
