package fr.adrien.aparte.logic

const val ZONE_MIN = 150
const val ZONE_MAX = 1400

/** Toutes les modifications des données : fonctions pures, testées sans Android. */
object Ops {
    private val order = compareBy<Message>({ it.at }, { it.id })

    fun thread(d: AppData, conv: Long): List<Message> = d.messages.filter { it.conv == conv }.sortedWith(order)

    fun pinned(d: AppData): List<Message> {
        val archived = d.conversations.filter { it.archived }.map { it.id }.toSet()
        return d.messages.filter { it.pinned && it.conv !in archived }.sortedWith(order)
    }

    /** Conversations actives, la plus récemment utilisée en premier. */
    fun active(d: AppData): List<Conversation> {
        val last = HashMap<Long, Long>()
        d.messages.forEach { last[it.conv] = maxOf(last[it.conv] ?: 0, it.at) }
        return d.conversations.filter { !it.archived }.sortedByDescending { maxOf(last[it.id] ?: 0, it.createdAt) }
    }

    fun newConversation(d: AppData, title: String, color: Int, now: Long): Pair<AppData, Long> {
        val id = d.nextId
        val c = Conversation(id, title.trim().ifEmpty { "Sans titre" }, color, createdAt = now)
        return d.copy(nextId = id + 1, conversations = d.conversations + c) to id
    }

    fun editConversation(d: AppData, id: Long, title: String, color: Int) = d.copy(conversations = d.conversations.map {
        if (it.id == id) it.copy(title = title.trim().ifEmpty { it.title }, color = color) else it
    })

    fun archive(d: AppData, id: Long, on: Boolean) = d.copy(
        conversations = d.conversations.map { if (it.id == id) it.copy(archived = on) else it },
        zones = if (on) d.zones.map { if (it.conv == id) it.copy(conv = null) else it } else d.zones,
    )

    fun deleteConversation(d: AppData, id: Long) = d.copy(
        conversations = d.conversations.filter { it.id != id },
        messages = d.messages.filter { it.conv != id },
        zones = d.zones.map { if (it.conv == id) it.copy(conv = null) else it },
    )

    fun send(
        d: AppData, conv: Long, text: String, now: Long, attachments: List<Attachment> = emptyList(),
        todo: Boolean = false, replyTo: Long? = null, remindAt: Long? = null, notify: Boolean = true, email: Boolean = false,
    ): AppData {
        val t = text.trim()
        if (t.isEmpty() && attachments.isEmpty() || d.conv(conv) == null) return d
        val m = Message(d.nextId, conv, t, now, todo = todo, replyTo = replyTo, attachments = attachments, remindAt = remindAt, notify = notify, email = email)
        return d.copy(nextId = d.nextId + 1, messages = d.messages + m)
    }

    private fun on(d: AppData, ids: Set<Long>, f: (Message) -> Message) =
        d.copy(messages = d.messages.map { if (it.id in ids) f(it) else it })

    private fun all(d: AppData, ids: Set<Long>, p: (Message) -> Boolean) = d.messages.filter { it.id in ids }.all(p)

    fun togglePin(d: AppData, ids: Set<Long>): AppData { val v = !all(d, ids) { it.pinned }; return on(d, ids) { it.copy(pinned = v) } }
    fun unpin(d: AppData, ids: Set<Long>) = on(d, ids) { it.copy(pinned = false) }
    fun toggleTodo(d: AppData, ids: Set<Long>): AppData {
        val v = !all(d, ids) { it.todo }
        return on(d, ids) { it.copy(todo = v, done = it.done && v) }
    }
    fun toggleDone(d: AppData, id: Long) = on(d, setOf(id)) { if (it.todo) it.copy(done = !it.done) else it }
    fun flip(d: AppData, ids: Set<Long>) = on(d, ids) { it.copy(left = !it.left) }
    fun edit(d: AppData, id: Long, text: String) = on(d, setOf(id)) {
        val t = text.trim()
        if (t == it.text || t.isEmpty() && it.attachments.isEmpty()) it else it.copy(text = t, edited = true)
    }
    fun move(d: AppData, ids: Set<Long>, conv: Long) = if (d.conv(conv) == null) d else on(d, ids) { it.copy(conv = conv) }
    fun delete(d: AppData, ids: Set<Long>) = d.copy(messages = d.messages.filter { it.id !in ids })

    /** Sans précision, le message garde ses choix de notification et d'e-mail. */
    fun remind(d: AppData, ids: Set<Long>, at: Long?, notify: Boolean? = null, email: Boolean? = null) =
        on(d, ids) { it.copy(remindAt = at, notify = notify ?: it.notify, email = email ?: it.email, mailFailed = false) }
    fun mailFailed(d: AppData, id: Long, failed: Boolean) = if (d.message(id)?.mailFailed == failed) d else on(d, setOf(id)) { it.copy(mailFailed = failed) }
    fun nextDue(d: AppData): Long? = d.messages.mapNotNull { it.remindAt }.minOrNull()

    /** Messages échus : renvoyés à la fin de leur conversation, rappel effacé. */
    fun fireDue(d: AppData, now: Long): Pair<AppData, List<Message>> {
        val due = d.messages.filter { it.remindAt != null && it.remindAt <= now }.sortedBy { it.remindAt }
        if (due.isEmpty()) return d to emptyList()
        var out = d
        val base = maxOf(now, (d.messages.filter { m -> due.any { it.conv == m.conv } }.maxOfOrNull { it.at } ?: 0) + 1)
        due.forEachIndexed { i, m -> out = on(out, setOf(m.id)) { it.copy(at = base + i, remindAt = null) } }
        return out to due.map { out.message(it.id)!! }
    }

    fun defaultHeight(t: ZoneType) = when (t) { ZoneType.PINNED -> 220; ZoneType.LIST -> 236; ZoneType.THREAD -> 380 }

    fun addZone(d: AppData, type: ZoneType, conv: Long? = null) =
        d.copy(nextId = d.nextId + 1, zones = d.zones + Zone(d.nextId, type, conv, defaultHeight(type)))
    fun removeZone(d: AppData, id: Long) = d.copy(zones = d.zones.filter { it.id != id })
    fun setZone(d: AppData, id: Long, type: ZoneType, conv: Long?) =
        d.copy(zones = d.zones.map { if (it.id == id) it.copy(type = type, conv = if (type == ZoneType.THREAD) conv else null) else it })
    fun resizeZone(d: AppData, id: Long, h: Int) =
        d.copy(zones = d.zones.map { if (it.id == id) it.copy(height = h.coerceIn(ZONE_MIN, ZONE_MAX)) else it })
    fun moveZone(d: AppData, from: Int, to: Int): AppData {
        if (from !in d.zones.indices || to !in d.zones.indices) return d
        val l = d.zones.toMutableList(); l.add(to, l.removeAt(from)); return d.copy(zones = l)
    }

    fun search(d: AppData, q: String): List<Message> {
        val k = fold(q.trim()); if (k.isEmpty()) return emptyList()
        return d.messages.filter { m -> fold(m.text).contains(k) || m.attachments.any { fold(it.name).contains(k) } }.sortedWith(order).reversed()
    }

    fun fold(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    fun mediaFiles(d: AppData): Set<String> = d.messages.flatMap { m -> m.attachments.map { it.file } }.toSet()

    /** Résumé d'une ligne (liste, notification, réponse). */
    fun preview(m: Message): String {
        if (m.text.isNotEmpty()) return m.text.replace('\n', ' ')
        val a = m.attachments.firstOrNull() ?: return ""
        return when (a.kind) {
            AttKind.IMAGE -> if (m.attachments.size > 1) "${m.attachments.size} pièces jointes" else "Photo"
            AttKind.AUDIO -> "Vocal, ${duration(a.durationMs)}"
            AttKind.FILE -> a.name.ifEmpty { "Fichier" }
        }
    }
}

fun duration(ms: Long): String { val s = (ms + 500) / 1000; return "${s / 60}:${(s % 60).toString().padStart(2, '0')}" }
