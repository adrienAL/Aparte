package fr.adrien.aparte

import fr.adrien.aparte.logic.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TextTest {
    @Test fun findsLinks() {
        fun u(s: String) = links(s).map { it.url }
        assertEquals(listOf("https://a.fr/x?y=1"), u("Voir https://a.fr/x?y=1."))
        assertEquals(listOf("https://www.lemonde.fr"), u("(www.lemonde.fr)"))
        assertEquals(listOf("https://fr.wikipedia.org/wiki/Aparté_(théâtre)"), u("https://fr.wikipedia.org/wiki/Aparté_(théâtre)"))
        assertEquals(listOf("mailto:a.b@exemple.fr"), u("écrire à a.b@exemple.fr"))
        assertEquals(listOf("https://leboncoin.fr/ad/1"), u("leboncoin.fr/ad/1"))
        assertTrue(u("Prix 12.50 euros, fin.Puis suite").isEmpty())
        links("voir https://a.fr, ok").single().let { assertEquals("https://a.fr", "voir https://a.fr, ok".substring(it.start, it.end)) }
    }

    @Test fun presets() {
        val thursday = LocalDateTime.of(2026, 12, 24, 16, 53, 20)
        val p = When.presets(thursday).associate { it.label to it.at }
        assertEquals(LocalDateTime.of(2026, 12, 24, 17, 55), p["Dans 1 h"])
        assertEquals(LocalDateTime.of(2026, 12, 24, 19, 0), p["Ce soir"])
        assertEquals(LocalDateTime.of(2026, 12, 25, 9, 0), p["Demain matin"])
        assertEquals(LocalDateTime.of(2026, 12, 28, 9, 0), p["Lundi"])
        assertNull(When.presets(thursday.withHour(20)).firstOrNull { it.label == "Ce soir" })
        val sunday = LocalDateTime.of(2026, 12, 27, 10, 0)
        assertNull("lundi est déjà demain", When.presets(sunday).firstOrNull { it.label == "Lundi" })
        assertTrue(When.presets(sunday).all { it.at.minute % 5 == 0 && it.at.isAfter(sunday) })
        assertEquals(LocalDateTime.of(2027, 1, 1, 0, 0), When.roundUp(LocalDateTime.of(2026, 12, 31, 23, 56)))
    }

    @Test fun days() {
        val t = LocalDate.of(2026, 12, 24)
        assertEquals("Aujourd'hui", When.day(t, t)); assertEquals("Hier", When.day(t.minusDays(1), t)); assertEquals("Demain", When.day(t.plusDays(1), t))
        assertTrue(When.day(LocalDate.of(2026, 12, 21), t).startsWith("Lun"))
        assertEquals("demain à 9:00", When.sentence(LocalDateTime.of(2026, 12, 25, 9, 0), t.atTime(12, 0)))
        assertEquals("16:42", When.short(t.atTime(16, 42), t.atTime(17, 0)))
        assertTrue(When.day(LocalDate.of(2025, 3, 2), t).endsWith("2025"))
    }

    private fun tmp() = Files.createTempDirectory("aparte").toFile()

    @Test fun backupRoundTrip() {
        val media = tmp(); File(media, "a.jpg").writeBytes(ByteArray(5000) { it.toByte() }); File(media, "orphelin.jpg").writeText("x")
        val (d, c) = Ops.newConversation(AppData(), "Idées", 3, 1)
        val e = Ops.addZone(Ops.send(d, c, "été ✓", 5, listOf(Attachment(AttKind.IMAGE, "a.jpg", "a", "image/jpeg", 5000, 10, 20))), ZoneType.THREAD, c)
        val out = ByteArrayOutputStream(); Backup.write(out, e, media)
        val into = tmp()
        assertEquals(e, Backup.read(ByteArrayInputStream(out.toByteArray()), into))
        assertEquals(listOf("a.jpg"), into.list()!!.toList()); assertArrayEquals(File(media, "a.jpg").readBytes(), File(into, "a.jpg").readBytes())
    }

    @Test fun backupRejectsTraps() {
        assertThrows(Exception::class.java) { Backup.read(ByteArrayInputStream("pas un zip".toByteArray()), tmp()) }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("media/../../pirate.txt")); z.write(1); z.closeEntry()
            z.putNextEntry(ZipEntry("aparte.json")); z.write("""{"messages":[{"id":1,"conv":1,"at":1,"attachments":[{"kind":"FILE","file":"../x"}]}],"champInconnu":2}""".toByteArray()); z.closeEntry()
        }
        val into = File(tmp(), "a/b")
        val d = Backup.read(ByteArrayInputStream(out.toByteArray()), into)
        assertTrue(d.messages.single().attachments.isEmpty()); assertFalse(File(into.parentFile!!.parentFile, "pirate.txt").exists()); assertEquals(0, into.list()!!.size)
    }
}
