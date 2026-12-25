package fr.adrien.aparte.logic

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

val AppJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

/** Sauvegarde : une archive zip avec aparte.json et les pièces jointes. */
object Backup {
    private const val DATA = "aparte.json"

    fun write(out: OutputStream, data: AppData, media: File) = ZipOutputStream(out.buffered()).use { zip ->
        zip.putNextEntry(ZipEntry(DATA)); zip.write(AppJson.encodeToString(data).toByteArray()); zip.closeEntry()
        Ops.mediaFiles(data).sorted().forEach { name ->
            val f = File(media, name)
            if (f.isFile) { zip.putNextEntry(ZipEntry("media/$name")); f.inputStream().use { it.copyTo(zip) }; zip.closeEntry() }
        }
    }

    /** Lit l'archive : les fichiers vont dans [into], les données sont renvoyées. Échoue sans rien remplacer. */
    fun read(input: InputStream, into: File): AppData {
        var data: AppData? = null
        into.mkdirs()
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name == DATA) data = AppJson.decodeFromString<AppData>(zip.readBytes().decodeToString())
                else if (e.name.startsWith("media/")) {
                    val name = e.name.removePrefix("media/")
                    if (safeName(name)) File(into, name).outputStream().use { zip.copyTo(it) }
                }
            }
        }
        val d = data ?: throw IOException("Ce fichier n'est pas une sauvegarde Aparté")
        return d.copy(messages = d.messages.map { m -> m.copy(attachments = m.attachments.filter { safeName(it.file) }) })
    }

    fun safeName(n: String) = n.isNotEmpty() && n != "." && n != ".." && n.none { it == '/' || it == '\\' }
}
