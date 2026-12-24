package dev.arnold.ahorroextremo

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.text.Collator
import java.util.Locale

/** A single MP3 track. */
class Track(val id: Long, val title: String, val uri: Uri, val durationMs: Long)

/** Shared in-process player state, mirrored to SharedPreferences for the widget. */
object PlayerState {
@Volatile var queue: List<Track> = emptyList()
@Volatile var index: Int = -1
@Volatile var playing: Boolean = false
@Volatile var positionMs: Int = 0
@Volatile var durationMs: Int = 0
@Volatile var volumePercent: Int = 0
@Volatile var repeat: Boolean = false
@Volatile var shuffle: Boolean = false

fun current(): Track? = queue.getOrNull(index)
}

/** Loads MP3 files from MediaStore, sorted by name with letter headers. */
object Mp3Library {
fun hasPermission(c: Context): Boolean {
val perm = if (android.os.Build.VERSION.SDK_INT >= 33)
android.Manifest.permission.READ_MEDIA_AUDIO
else
android.Manifest.permission.READ_EXTERNAL_STORAGE
return c.checkSelfPermission(perm) == android.content.pm.PackageManager.PERMISSION_GRANTED
}

fun requiredPermission(): String =
if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO
else android.Manifest.permission.READ_EXTERNAL_STORAGE

fun load(c: Context): List<Track> {
val out = ArrayList<Track>()
val cols = arrayOf(
MediaStore.Audio.Media._ID,
MediaStore.Audio.Media.DISPLAY_NAME,
MediaStore.Audio.Media.DURATION
)
val sel = MediaStore.Audio.Media.MIME_TYPE + " = ?"
val args = arrayOf("audio/mpeg")
val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
runCatching {
c.contentResolver.query(uri, cols, sel, args, null)?.use { cur ->
val idI = cur.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
val nameI = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
val durI = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
while (cur.moveToNext()) {
val id = cur.getLong(idI)
val name = cur.getString(nameI) ?: "audio.mp3"
if (!name.lowercase().endsWith(".mp3")) continue
val title = name.replace(Regex("\\.mp3$", RegexOption.IGNORE_CASE), "")
val dur = cur.getLong(durI)
out += Track(id, title, ContentUris.withAppendedId(uri, id), dur)
}
}
}
val coll = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.PRIMARY }
out.sortWith { a, b -> coll.compare(a.title, b.title) }
return out
}

fun headerOf(title: String): String {
val c = title.trim().firstOrNull() ?: return "#"
return if (c.isLetter()) c.uppercaseChar().toString() else "#"
}
}
