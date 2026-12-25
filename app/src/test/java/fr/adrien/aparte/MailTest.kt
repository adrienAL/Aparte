package fr.adrien.aparte

import fr.adrien.aparte.logic.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Base64

class MailTest {
    private val me = "moi@gmail.com"; private val key = FakeSmtp.randomCode()
    private fun simple(t: String = "Bonjour") = Mail.Content(t, t, emptyList())

    @Test fun sendsAndQuits() = FakeSmtp(me, key).use { f ->
        Smtp(f::open).send(me, key, "autre@exemple.fr") { Mail.write(it, me, "autre@exemple.fr", "a-1", simple("été.\n.point seul\n.")) }
        val r = f.mails.single()
        assertEquals("autre@exemple.fr", r.to); assertEquals("été.\n.point seul\n.", FakeSmtp.text(r.raw))
        assertTrue(Smtp(f::open).hello().contains("AUTH LOGIN PLAIN"))
    }

    @Test fun refusals() = FakeSmtp(me, key).use { f ->
        val e = assertThrows(SmtpAuthException::class.java) { Smtp(f::open).send(me, "mauvais", me) { } }
        assertEquals(535, e.code); assertTrue(e.permanent)
        f.dataReply = "421 4.7.0 Try again later"
        assertFalse(assertThrows(SmtpException::class.java) { Smtp(f::open).send(me, key, me) { Mail.write(it, me, me, "x", simple()) } }.permanent)
        f.dataReply = "552 5.3.4 too big"
        assertTrue(assertThrows(SmtpException::class.java) { Smtp(f::open).send(me, key, me) { Mail.write(it, me, me, "x", simple()) } }.permanent)
        f.close()
        assertThrows(IOException::class.java) { Smtp(f::open).send(me, key, me) { } }
        Unit
    }

    @Test fun codesAndAddresses() {
        assertEquals(key, Mail.appCode(" " + key.take(4) + " " + key.substring(4, 8) + "\u00a0" + key.drop(8) + "\n"))
        listOf("", "abcd efgh ijkl", key.dropLast(1), key.dropLast(1) + "1", key + "q").forEach { assertNull(it, Mail.appCode(it)) }
        listOf("a@b.fr", "prenom.nom+x@mail.exemple.com").forEach { assertTrue(it, Mail.validAddress(it)) }
        listOf("a@b", "a b@c.fr", "a@c.fr>\r\nRCPT TO:<z@z.fr", "@c.fr", "").forEach { assertFalse(it, Mail.validAddress(it)) }
    }

    private fun decode(h: String) = Regex("=\\?UTF-8\\?B\\?([^?]*)\\?=(\r\n )?").replace(h) { String(Base64.getDecoder().decode(it.groupValues[1])) }

    @Test fun headers() {
        assertEquals("Rappel simple", Mail.word("Rappel simple"))
        val long = "Réparer l'évier de la cuisine 🔧 puis appeler le plombier très tôt demain matin, promis"
        val w = Mail.word(long)
        assertEquals(long, decode(w)); assertTrue(w.split("\r\n").all { it.length <= 76 })
        assertFalse("pas d'en-tête injecté", Mail.word("a\r\nBcc: x@x.fr").contains('\n'))
    }

    @Test fun contentWithAttachments() {
        val dir = Files.createTempDirectory("mail").toFile()
        File(dir, "p.jpg").writeBytes(ByteArray(70_000) { (it * 7).toByte() }); File(dir, "v.m4a").writeBytes(ByteArray(900)); File(dir, "g.pdf").writeBytes(ByteArray(90_000))
        val (d0, c) = Ops.newConversation(AppData(), "Maison", 0, 1)
        val atts = listOf(Attachment(AttKind.IMAGE, "p.jpg", "Photo", "image/jpeg"), Attachment(AttKind.AUDIO, "v.m4a", "Note vocale", "audio/mp4"), Attachment(AttKind.FILE, "g.pdf", "Garantie été \"1\".pdf", "application/pdf"), Attachment(AttKind.FILE, "absent.txt", "Perdu.txt"))
        val m = Ops.send(d0, c, "Appeler", 5, atts, todo = true).messages.single()
        val x = Mail.content(d0, m, { File(dir, it) }, max = 100_000)
        assertEquals(listOf("Photo.jpg", "Note vocale.m4a"), x.parts.map { it.name })
        assertTrue(x.text.startsWith("[À faire] Appeler")); assertTrue(x.text.contains("Garantie été _1_.pdf (trop lourd")); assertTrue(x.text.contains("Perdu.txt (introuvable)")); assertTrue(x.text.contains("« Maison »"))
        val all = Mail.content(d0, m, { File(dir, it) })
        assertEquals(3, all.parts.size)
        val raw = ByteArrayOutputStream().also { Mail.write(it, me, me, "rappel-1-5", all) }.toByteArray()
        assertTrue(raw.decodeToString().split("\r\n").all { it.length < 998 && !it.startsWith(".") })
        System.getenv("DUMP_MAIL")?.let { File(it).writeBytes(raw); File(dir, "p.jpg").copyTo(File("$it.jpg"), true) }
    }

    @Test fun reminderKeepsChannels() {
        val (d0, c) = Ops.newConversation(AppData(), "Maison", 0, 1)
        val d = Ops.send(d0, c, "x", 5, remindAt = 10, notify = false, email = true)
        val id = d.messages.single().id
        val (f, fired) = Ops.fireDue(d, 20)
        assertTrue(fired.single().email); assertFalse(fired.single().notify)
        val failed = Ops.mailFailed(f, id, true); assertTrue(failed.message(id)!!.mailFailed)
        val again = Ops.remind(failed, setOf(id), 99).message(id)!!
        assertTrue("le report garde l'e-mail", again.email); assertFalse(again.notify); assertFalse(again.mailFailed)
        // Données de la 1.0, sans les nouveaux champs
        val old = AppJson.decodeFromString<AppData>("""{"version":1,"nextId":3,"conversations":[{"id":1,"title":"A"}],"messages":[{"id":2,"conv":1,"text":"t","at":5,"notify":true}],"settings":{"swipeRight":"REPLY","theme":"DARK"}}""")
        assertFalse(old.messages.single().email); assertEquals(1f, old.settings.messageScale); assertEquals(ThemeMode.DARK, old.settings.theme)
    }
}
