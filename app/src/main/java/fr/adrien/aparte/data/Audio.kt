package fr.adrien.aparte.data

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.adrien.aparte.logic.AttKind
import fr.adrien.aparte.logic.Attachment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.sqrt

/** Enregistrement d'une note vocale, avec le niveau sonore pour dessiner l'onde. */
class Recorder(private val context: Context, private val scope: CoroutineScope, private val media: Media) {
    var conv by mutableStateOf<Long?>(null); private set
    var elapsed by mutableLongStateOf(0L); private set
    val levels = mutableStateListOf<Int>()
    private var rec: MediaRecorder? = null
    private var file: File? = null
    private var start = 0L
    private var job: Job? = null

    fun start(convId: Long): Boolean {
        if (rec != null) return false
        val f = media.newFile("m4a")
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44100); r.setAudioEncodingBitRate(96000)
            r.setOutputFile(f.absolutePath); r.prepare(); r.start()
        } catch (e: Exception) { Log.w("Aparte", "Micro indisponible", e); r.release(); f.delete(); return false }
        rec = r; file = f; start = SystemClock.elapsedRealtime(); levels.clear(); elapsed = 0; conv = convId
        job = scope.launch {
            while (true) {
                delay(80)
                elapsed = SystemClock.elapsedRealtime() - start
                val a = runCatching { r.maxAmplitude }.getOrDefault(0)
                levels.add((sqrt(a / 32767f) * 100).toInt().coerceIn(4, 100))
            }
        }
        return true
    }

    fun stop(keep: Boolean): Attachment? {
        val r = rec ?: return null
        val f = file!!
        job?.cancel(); rec = null; file = null; conv = null
        val ms = SystemClock.elapsedRealtime() - start
        val ok = runCatching { r.stop() }.isSuccess
        r.release()
        if (!keep || !ok || ms < 500) { f.delete(); return null }
        val bars = 32
        val l = levels.toList()
        val shape = if (l.isEmpty()) List(bars) { 20 } else List(bars) { i ->
            val a = i * l.size / bars; val b = maxOf(a + 1, (i + 1) * l.size / bars); l.subList(a, minOf(b, l.size).coerceAtLeast(a + 1)).max()
        }
        return Attachment(AttKind.AUDIO, f.name, "Note vocale", "audio/mp4", f.length(), durationMs = ms, levels = shape)
    }
}

/** Lecture d'une note vocale à la fois. */
class Player(private val scope: CoroutineScope, private val media: Media) {
    var current by mutableStateOf<String?>(null); private set
    var playing by mutableStateOf(false); private set
    var progress by mutableFloatStateOf(0f); private set
    private var mp: MediaPlayer? = null
    private var job: Job? = null

    fun toggle(name: String) {
        val p = mp
        if (p != null && current == name) {
            if (playing) { p.pause(); playing = false; job?.cancel() } else { p.start(); playing = true; follow(p) }
            return
        }
        stop()
        val n = MediaPlayer()
        try { n.setDataSource(media.file(name).absolutePath); n.prepare() } catch (e: Exception) { n.release(); return }
        n.setOnCompletionListener { stop() }
        mp = n; current = name; n.start(); playing = true; follow(n)
    }

    fun seek(name: String, f: Float) { if (current == name) mp?.let { it.seekTo((it.duration * f).toInt()); progress = f } }

    private fun follow(p: MediaPlayer) {
        job?.cancel()
        job = scope.launch { while (playing) { progress = runCatching { p.currentPosition / p.duration.coerceAtLeast(1).toFloat() }.getOrDefault(0f); delay(33) } }
    }

    fun stop() { job?.cancel(); mp?.release(); mp = null; current = null; playing = false; progress = 0f }
}
