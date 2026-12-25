package fr.adrien.aparte

import fr.adrien.aparte.logic.*
import org.junit.Assert.*
import org.junit.Test

class OpsTest {
    private fun base(): Triple<AppData, Long, Long> {
        val (a, x) = Ops.newConversation(AppData(), " Maison ", 1, 10)
        val (b, y) = Ops.newConversation(a, "", 2, 20)
        return Triple(b, x, y)
    }
    private fun three(): Pair<AppData, List<Long>> {
        val (d, c, _) = base()
        var e = d
        listOf("un", "deux", "trois").forEachIndexed { i, t -> e = Ops.send(e, c, t, 100L + i) }
        return e to Ops.thread(e, c).map { it.id }
    }

    @Test fun conversations() {
        val (d, c, e) = base()
        assertEquals("Maison", d.conv(c)!!.title); assertEquals("Sans titre", d.conv(e)!!.title)
        assertEquals(listOf(e, c), Ops.active(d).map { it.id })
        assertEquals("la plus récemment utilisée passe devant", listOf(c, e), Ops.active(Ops.send(d, c, "x", 99)).map { it.id })
        assertEquals("un titre vide ne remplace rien", "Maison", Ops.editConversation(d, c, "  ", 3).conv(c)!!.title)
    }

    @Test fun sendIgnoresEmptyAndUnknown() {
        val (d, c, _) = base()
        assertSame(d, Ops.send(d, c, "  \n", 5)); assertSame(d, Ops.send(d, 999, "x", 5))
        val m = Ops.thread(Ops.send(d, c, " salut ", 5, todo = true), c).single()
        assertEquals("salut", m.text); assertTrue(m.todo); assertFalse("à droite par défaut", m.left)
    }

    @Test fun togglesOnMixedSelection() {
        val (d, ids) = three()
        val one = Ops.togglePin(d, setOf(ids[0]))
        val all = Ops.togglePin(one, ids.toSet())
        assertTrue("sélection mixte : tout est épinglé", all.messages.all { it.pinned })
        assertTrue(Ops.togglePin(all, ids.toSet()).messages.none { it.pinned })
        val todo = Ops.toggleDone(Ops.toggleTodo(d, ids.toSet()), ids[1])
        assertTrue(todo.message(ids[1])!!.done)
        assertFalse("redevenu texte, plus barré", Ops.toggleTodo(todo, ids.toSet()).message(ids[1])!!.done)
        assertFalse("un texte ne se coche pas", Ops.toggleDone(d, ids[0]).message(ids[0])!!.done)
        assertTrue(Ops.flip(d, setOf(ids[2])).message(ids[2])!!.left)
    }

    @Test fun dueMessagesReturnToTheEnd() {
        val (d, ids) = three()
        val r = Ops.remind(Ops.remind(d, setOf(ids[0]), 500), setOf(ids[1]), 400)
        assertEquals(400L, Ops.nextDue(r))
        assertTrue(Ops.fireDue(r, 399).second.isEmpty())
        val (f, fired) = Ops.fireDue(r, 1000)
        assertEquals(listOf(ids[1], ids[0]), fired.map { it.id })
        val c = d.message(ids[0])!!.conv
        assertEquals(listOf(ids[2], ids[1], ids[0]), Ops.thread(f, c).map { it.id })
        assertNull(Ops.nextDue(f)); assertEquals("date de création gardée", 100L, f.message(ids[0])!!.createdAt)
        // Horloge reculée : le message revient quand même en dernier.
        val late = Ops.fireDue(Ops.remind(d, setOf(ids[0]), 50), 60).first
        assertEquals(ids[0], Ops.thread(late, c).last().id)
    }

    @Test fun archiveAndDelete() {
        val (d, ids) = three()
        val c = d.message(ids[0])!!.conv
        val z = Ops.addZone(Ops.togglePin(d, setOf(ids[0])), ZoneType.THREAD, c)
        val a = Ops.archive(z, c, true)
        assertNull(a.zones.single().conv); assertTrue(Ops.pinned(a).isEmpty()); assertEquals(3, a.messages.size)
        assertEquals(1, Ops.pinned(Ops.archive(a, c, false)).size)
        val x = Ops.deleteConversation(z, c)
        assertTrue(x.messages.isEmpty()); assertNull(x.zones.single().conv); assertNull(x.conv(c))
        assertEquals(2, Ops.delete(d, setOf(ids[1])).messages.size)
    }

    @Test fun moveAndEdit() {
        val (d, ids) = three()
        val other = d.conversations.first { it.id != d.message(ids[0])!!.conv }.id
        assertEquals(1, Ops.thread(Ops.move(d, setOf(ids[0]), other), other).size)
        assertSame(d, Ops.move(d, setOf(ids[0]), 12345))
        assertTrue(Ops.edit(d, ids[0], "neuf").message(ids[0])!!.edited)
        assertEquals("un", Ops.edit(d, ids[0], " ").message(ids[0])!!.text)
    }

    @Test fun zones() {
        var d = AppData()
        ZoneType.entries.forEach { d = Ops.addZone(d, it) }
        val ids = d.zones.map { it.id }
        assertEquals(3, ids.toSet().size)
        assertEquals(listOf(ids[1], ids[2], ids[0]), Ops.moveZone(d, 0, 2).zones.map { it.id })
        assertSame(d, Ops.moveZone(d, 0, 9))
        assertEquals(ZONE_MIN, Ops.resizeZone(d, ids[0], 1).zones[0].height)
        assertEquals(ZONE_MAX, Ops.resizeZone(d, ids[0], 99999).zones[0].height)
        val (e, c) = Ops.newConversation(d, "A", 0, 1)
        assertEquals(c, Ops.setZone(e, ids[0], ZoneType.THREAD, c).zones[0].conv)
        assertNull("seul un fil garde une conversation", Ops.setZone(e, ids[0], ZoneType.LIST, c).zones[0].conv)
    }

    @Test fun searchIgnoresAccents() {
        val (d, c, _) = base()
        val e = Ops.send(Ops.send(d, c, "Réparer l'évier", 1), c, "", 2, listOf(Attachment(AttKind.FILE, "f1", "Facture été.pdf")))
        assertEquals(1, Ops.search(e, "EVIER").size); assertEquals(1, Ops.search(e, "ete").size); assertTrue(Ops.search(e, " ").isEmpty())
        assertEquals("Facture été.pdf", Ops.preview(Ops.thread(e, c).last()))
        assertEquals("0:24", duration(23_800)); assertEquals("1:05", duration(65_000))
    }
}
