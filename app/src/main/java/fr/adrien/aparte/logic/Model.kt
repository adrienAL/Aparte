package fr.adrien.aparte.logic

import kotlinx.serialization.Serializable

@Serializable
data class Conversation(val id: Long, val title: String, val color: Int = 0, val archived: Boolean = false, val createdAt: Long = 0)

@Serializable
enum class AttKind { IMAGE, AUDIO, FILE }

/** Pièce jointe : [file] est le nom du fichier dans files/media. */
@Serializable
data class Attachment(
    val kind: AttKind, val file: String, val name: String = "", val mime: String = "", val size: Long = 0,
    val width: Int = 0, val height: Int = 0, val durationMs: Long = 0, val levels: List<Int> = emptyList(),
)

/** [at] donne la place dans la conversation ; un rappel échu ramène le message à la fin. */
@Serializable
data class Message(
    val id: Long, val conv: Long, val text: String = "", val at: Long, val createdAt: Long = at,
    val left: Boolean = false, val pinned: Boolean = false, val todo: Boolean = false, val done: Boolean = false,
    val replyTo: Long? = null, val attachments: List<Attachment> = emptyList(),
    val remindAt: Long? = null, val notify: Boolean = true, val edited: Boolean = false,
    /** Rappel envoyé aussi par e-mail ; [mailFailed] : le dernier envoi a échoué pour de bon. */
    val email: Boolean = false, val mailFailed: Boolean = false,
)

@Serializable
enum class ZoneType { PINNED, LIST, THREAD }

@Serializable
data class Zone(val id: Long, val type: ZoneType, val conv: Long? = null, val height: Int = 300)

@Serializable
enum class Swipe { NONE, REPLY, PIN, TODO, SIDE, REMIND, COPY, DELETE }

@Serializable
enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
data class Settings(
    val swipeRight: Swipe = Swipe.REPLY, val swipeLeft: Swipe = Swipe.PIN,
    val messageColor: Int = 0, val pinnedColor: Int = 0,
    val theme: ThemeMode = ThemeMode.SYSTEM, val notify: Boolean = true,
    /** Choix par défaut des nouveaux rappels ; tailles de texte, 1 = normale. */
    val email: Boolean = false, val appScale: Float = 1f, val messageScale: Float = 1f,
)

@Serializable
data class AppData(
    val version: Int = 1, val nextId: Long = 1,
    val conversations: List<Conversation> = emptyList(), val messages: List<Message> = emptyList(),
    val zones: List<Zone> = emptyList(), val settings: Settings = Settings(),
) {
    fun conv(id: Long?) = conversations.firstOrNull { it.id == id }
    fun message(id: Long?) = messages.firstOrNull { it.id == id }
}
