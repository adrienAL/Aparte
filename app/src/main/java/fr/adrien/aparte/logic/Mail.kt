package fr.adrien.aparte.logic

import java.io.BufferedReader
import java.io.FilterOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Socket
import java.net.URLEncoder
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale

/** Réponse négative du serveur. [code] 534, 535… : identifiants refusés. */
open class SmtpException(val code: Int, text: String) : IOException("$code $text") {
    /** 5xx : inutile de réessayer. 4xx : refus momentané. */
    val permanent get() = code >= 500
}
class SmtpAuthException(code: Int, text: String) : SmtpException(code, text)

/** Client SMTP minimal : une connexion déjà chiffrée, un message, un destinataire. */
class Smtp(private val open: () -> Socket) {
    fun send(user: String, secret: String, to: String, write: (OutputStream) -> Unit) = open().use { s ->
        val out = s.getOutputStream().buffered(32 * 1024)
        val inp = s.getInputStream().bufferedReader()
        fun line(t: String) { out.write((t + "\r\n").toByteArray()); out.flush() }
        expect(inp, 220)
        line("EHLO aparte"); expect(inp, 250)
        line("AUTH PLAIN " + Base64.getEncoder().encodeToString("\u0000$user\u0000$secret".toByteArray()))
        reply(inp).let { (c, t) -> if (c != 235) throw if (c >= 500) SmtpAuthException(c, t) else SmtpException(c, t) }
        line("MAIL FROM:<$user>"); expect(inp, 250)
        line("RCPT TO:<$to>"); expect(inp, 250)
        line("DATA"); expect(inp, 354)
        // Le contenu est entièrement en base64 ou en en-têtes : aucune ligne ne commence par un point.
        write(out)
        line("\r\n."); expect(inp, 250)
        runCatching { line("QUIT") }
        Unit
    }

    /** Vérifie la connexion chiffrée et l'accueil du serveur, sans identifiants. Renvoie ses capacités. */
    fun hello(): String = open().use { s ->
        val inp = s.getInputStream().bufferedReader()
        expect(inp, 220)
        s.getOutputStream().apply { write("EHLO aparte\r\n".toByteArray()); flush() }
        val t = expect(inp, 250)
        runCatching { s.getOutputStream().apply { write("QUIT\r\n".toByteArray()); flush() } }
        t
    }

    private fun expect(i: BufferedReader, code: Int): String { val (c, t) = reply(i); if (c != code) throw SmtpException(c, t); return t }

    private fun reply(i: BufferedReader): Pair<Int, String> {
        val sb = StringBuilder()
        while (true) {
            val l = i.readLine() ?: throw IOException("Connexion fermée par le serveur")
            if (l.length < 3) throw IOException("Réponse inattendue du serveur")
            sb.append(l.drop(4)).append('\n')
            if (l.length == 3 || l[3] != '-') return (l.take(3).toIntOrNull() ?: throw IOException("Réponse inattendue du serveur")) to sb.toString().trim()
        }
    }

    private fun java.io.InputStream.bufferedReader() = BufferedReader(InputStreamReader(this, Charsets.UTF_8))
}

/** Composition de l'e-mail d'un rappel. */
object Mail {
    /** Gmail accepte 25 Mo par e-mail ; le base64 ajoute un peu plus d'un tiers. */
    const val MAX_FILES = 18L * 1024 * 1024

    class Part(val name: String, val mime: String, val file: File)
    class Content(val subject: String, val text: String, val parts: List<Part>)

    private val ADDRESS = Regex("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+")
    fun validAddress(a: String) = ADDRESS.matches(a)

    /** Google affiche le code en quatre groupes de quatre lettres. Nul si ce n'est pas un code d'application. */
    fun appCode(s: String): String? = s.filterNot { it.isWhitespace() || it == '\u00a0' }.takeIf { c -> c.length == 16 && c.all { it in 'a'..'z' || it in 'A'..'Z' } }

    fun content(d: AppData, m: Message, file: (String) -> File, max: Long = MAX_FILES): Content {
        val conv = d.conv(m.conv)?.title.orEmpty()
        val parts = ArrayList<Part>(); val left = ArrayList<String>()
        var total = 0L
        for (a in m.attachments) {
            val f = file(a.file); val name = fileName(a)
            if (!f.isFile) left += "$name (introuvable)"
            else if (total + f.length() > max) left += "$name (trop lourd pour un e-mail)"
            else { total += f.length(); parts += Part(name, a.mime.ifEmpty { "application/octet-stream" }, f) }
        }
        val text = buildString {
            if (m.todo) append(if (m.done) "[Fait] " else "[À faire] ")
            append(m.text.ifEmpty { Ops.preview(m) })
            if (left.isNotEmpty()) append("\n\nResté dans l'appli :\n").append(left.joinToString("\n") { "- $it" })
            append("\n\n--\nRappel d'Aparté, conversation « $conv »")
        }
        return Content("Rappel : " + Ops.preview(m).let { if (it.length > 80) it.take(79).trimEnd() + "…" else it }, text, parts)
    }

    fun fileName(a: Attachment): String {
        val n = a.name.ifEmpty { "Fichier" }.replace(Regex("[\\p{Cntrl}/\\\\\"]"), "_")
        val ext = a.file.substringAfterLast('.', "")
        return if (ext.isEmpty() || n.substringAfterLast('.', "").length in 1..5) n else "$n.$ext"
    }

    fun write(out: OutputStream, from: String, to: String, id: String, c: Content, now: ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault())) {
        fun l(s: String = "") = out.write((s + "\r\n").toByteArray(Charsets.UTF_8))
        val b = "aparte-${id.filter { it.isLetterOrDigit() }}-limite"
        l("From: ${word("Aparté")} <$from>"); l("To: <$to>"); l("Subject: ${word(c.subject)}")
        l("Date: " + now.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm:ss Z", Locale.US)))
        l("Message-ID: <$id@aparte.app>"); l("MIME-Version: 1.0")
        l("Content-Type: multipart/mixed; boundary=\"$b\""); l()
        l("--$b"); l("Content-Type: text/plain; charset=UTF-8"); l("Content-Transfer-Encoding: base64"); l()
        base64(out) { it.write(c.text.replace("\r\n", "\n").replace("\n", "\r\n").toByteArray()) }
        for (p in c.parts) {
            val ascii = java.text.Normalizer.normalize(p.name, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").map { if (it.code in 32..126 && it != '"') it else '_' }.joinToString("")
            val enc = URLEncoder.encode(p.name, "UTF-8").replace("+", "%20").replace("*", "%2A")
            val mime = p.mime.takeIf { it.matches(Regex("[\\w.+-]+/[\\w.+-]+")) } ?: "application/octet-stream"
            l("--$b"); l("Content-Type: $mime"); l("Content-Transfer-Encoding: base64")
            if (ascii == p.name) l("Content-Disposition: attachment; filename=\"$ascii\"")
            else { l("Content-Disposition: attachment; filename=\"$ascii\";"); l(" filename*=UTF-8''$enc") }
            l()
            base64(out) { o -> p.file.inputStream().use { it.copyTo(o) } }
        }
        l("--$b--")
    }

    private fun base64(out: OutputStream, f: (OutputStream) -> Unit) {
        val keep = object : FilterOutputStream(out) {
            override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
            override fun close() = Unit
        }
        Base64.getMimeEncoder().wrap(keep).use(f)
        out.write("\r\n".toByteArray())
    }

    /** En-tête non ASCII (RFC 2047), découpé sans couper un caractère. Les retours à la ligne sont neutralisés. */
    fun word(s: String): String {
        val t = s.replace(Regex("\\p{Cntrl}+"), " ")
        if (t.all { it.code in 32..126 } && t.length < 70 && !t.contains("=?")) return t
        val chunks = ArrayList<String>(); var cur = StringBuilder(); var n = 0
        var i = 0
        while (i < t.length) {
            val cp = String(Character.toChars(t.codePointAt(i))); val k = cp.toByteArray().size
            if (n + k > 42) { chunks += cur.toString(); cur = StringBuilder(); n = 0 }
            cur.append(cp); n += k; i += cp.length
        }
        chunks += cur.toString()
        return chunks.joinToString("\r\n ") { "=?UTF-8?B?" + Base64.getEncoder().encodeToString(it.toByteArray()) + "?=" }
    }
}
