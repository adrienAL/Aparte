package fr.adrien.aparte.data

import android.content.Context
import android.util.Log
import fr.adrien.aparte.logic.AppData
import fr.adrien.aparte.logic.AppJson
import fr.adrien.aparte.logic.Backup
import fr.adrien.aparte.logic.Ops
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Données de l'appli : un fichier JSON écrit en entier (fichier temporaire puis renommage),
 * avec la version précédente gardée en secours.
 */
class Store(context: Context) {
    private val dir = context.filesDir
    val media = File(dir, "media").apply { mkdirs() }
    private val main = File(dir, "aparte.json")
    private val bak = File(dir, "aparte.bak.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dirty = Channel<Unit>(Channel.CONFLATED)
    private val writeLock = Any()
    private var written: AppData? = null

    private val state = MutableStateFlow(load())
    val data: StateFlow<AppData> = state

    /** Appelé après chaque changement (planification des rappels). */
    @Volatile var onChange: ((AppData, AppData) -> Unit)? = null

    init {
        scope.launch { for (u in dirty) { delay(200); flush() } }
        scope.launch { cleanMedia() }
    }

    private fun parse(f: File) = AppJson.decodeFromString<AppData>(f.readText())

    private fun load(): AppData {
        for (f in listOf(main, bak)) {
            if (!f.isFile) continue
            runCatching { return parse(f).also { written = it } }.onFailure {
                Log.e("Aparte", "Lecture de ${f.name} impossible", it)
                f.copyTo(File(dir, "illisible-${System.currentTimeMillis()}-${f.name}"), overwrite = true)
            }
        }
        return AppData()
    }

    fun update(f: (AppData) -> AppData) {
        val (old, new) = synchronized(this) { val o = state.value; val n = f(o); state.value = n; o to n }
        if (old !== new) { dirty.trySend(Unit); onChange?.invoke(old, new) }
    }

    fun flush() = synchronized(writeLock) {
        val d = state.value
        if (d === written) return@synchronized
        runCatching {
            val tmp = File(dir, "aparte.tmp")
            FileOutputStream(tmp).use { it.write(AppJson.encodeToString(d).toByteArray()); it.fd.sync() }
            if (main.isFile) main.copyTo(bak, overwrite = true)
            check(tmp.renameTo(main)) { "renommage impossible" }
            written = d
        }.onFailure { Log.e("Aparte", "Enregistrement impossible", it) }
        Unit
    }

    /** Supprime les fichiers qui ne sont plus dans aucun message (gardés un jour, brouillons compris). */
    private fun cleanMedia() {
        val used = Ops.mediaFiles(state.value)
        val limit = System.currentTimeMillis() - 86_400_000
        media.listFiles()?.filter { it.name !in used && it.lastModified() < limit }?.forEach { it.delete() }
    }

    fun export(out: OutputStream) = Backup.write(out, state.value, media)

    /** Remplace toutes les données par celles de l'archive, seulement si elle est lisible en entier. */
    fun import(input: InputStream) {
        val tmp = File(dir, "import").apply { deleteRecursively() }
        try {
            val d = Backup.read(input, tmp)
            tmp.listFiles()?.forEach { it.copyTo(File(media, it.name), overwrite = true) }
            update { d }
            flush()
        } finally { tmp.deleteRecursively() }
    }
}
