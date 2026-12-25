package fr.adrien.aparte.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import fr.adrien.aparte.logic.AttKind
import fr.adrien.aparte.logic.Attachment
import java.io.File
import java.io.IOException
import java.util.UUID

/** Pièces jointes : copie dans files/media, vignettes, ouverture dans une autre appli. */
class Media(private val context: Context, val dir: File) {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun file(name: String) = File(dir, name)
    fun newFile(ext: String) = File(dir, UUID.randomUUID().toString() + if (ext.isEmpty()) "" else ".$ext")
    fun uri(f: File): Uri = FileProvider.getUriForFile(context, "fr.adrien.aparte.files", f)

    fun copyIn(uri: Uri): Attachment {
        val cr = context.contentResolver
        var name = ""
        runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) name = it.getString(0).orEmpty() }
        }
        if (name.isEmpty()) name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        val mime = cr.getType(uri) ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
        val ext = name.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.take(8)
            .ifEmpty { MimeTypeMap.getSingleton().getExtensionFromMimeType(mime).orEmpty() }
        val f = newFile(ext)
        try {
            (cr.openInputStream(uri) ?: throw IOException("Fichier illisible")).use { i -> f.outputStream().use { i.copyTo(it) } }
        } catch (e: Exception) { f.delete(); throw e }
        return describe(f, name, mime)
    }

    fun describe(f: File, name: String, mime: String): Attachment {
        if (mime.startsWith("image/")) {
            val b = runCatching { decode(f, 720) }.getOrNull()
            if (b != null) return Attachment(AttKind.IMAGE, f.name, name, mime, f.length(), b.width, b.height)
        }
        return Attachment(AttKind.FILE, f.name, name, mime, f.length())
    }

    private fun decode(f: File, max: Int): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val big = maxOf(info.size.width, info.size.height)
        if (big > max) {
            val k = max / big.toFloat()
            d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
        }
    }

    fun cached(name: String, max: Int): Bitmap? = cache.get("$name@$max")
    fun bitmap(name: String, max: Int): Bitmap? = cached(name, max) ?: runCatching { decode(file(name), max) }.getOrNull()?.also { cache.put("$name@$max", it) }

    fun open(ctx: Context, a: Attachment) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(file(a.file)), a.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { ctx.startActivity(i) } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, "Aucune appli installée ne sait ouvrir ce fichier", Toast.LENGTH_LONG).show()
        }
    }
}
