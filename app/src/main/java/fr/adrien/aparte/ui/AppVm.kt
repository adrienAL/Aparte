package fr.adrien.aparte.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.adrien.aparte.AparteApp
import fr.adrien.aparte.logic.AppData
import fr.adrien.aparte.logic.Attachment
import fr.adrien.aparte.logic.Ops
import fr.adrien.aparte.logic.SmtpAuthException
import fr.adrien.aparte.logic.SmtpException
import fr.adrien.aparte.logic.Swipe
import fr.adrien.aparte.logic.ZoneType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Route {
    data object Home : Route
    data class Conv(val id: Long, val origin: String) : Route
    data object Organise : Route
    data object Options : Route
    data object Archived : Route
    data object Search : Route
    data object Gmail : Route
}

/** [conv] nul : sélection faite dans une zone Épinglés. */
data class Selection(val conv: Long?, val ids: Set<Long>)

/** Fenêtre de planification : nouveau message ([ids] vide) ou rappel sur des messages existants. */
data class Schedule(val conv: Long, val ids: Set<Long> = emptySet())

data class Incoming(val text: String, val uris: List<Uri>)

class AppVm(app: Application) : AndroidViewModel(app) {
    private val a = app as AparteApp
    val store = a.store
    val media = a.media
    val recorder = a.recorder
    val player = a.player
    val mailer = a.mailer
    var link by mutableStateOf<LinkState>(LinkState.Idle)
    /** Planification mise de côté pendant le guide Gmail. */
    private var pausedSchedule: Schedule? = null
    val data = store.data
    private val prefs = app.getSharedPreferences("brouillons", Context.MODE_PRIVATE)

    val stack = mutableStateListOf<Route>(Route.Home)
    val route get() = stack.last()
    var selection by mutableStateOf<Selection?>(null)
    var schedule by mutableStateOf<Schedule?>(null)
    var viewer by mutableStateOf<Attachment?>(null)
    var incoming by mutableStateOf<Incoming?>(null)
    /** Message à montrer (réponse touchée, notification, recherche). */
    var focus by mutableStateOf<Long?>(null)
    var confirmDelete by mutableStateOf<Set<Long>?>(null)
    var moveTo by mutableStateOf<Set<Long>?>(null)
    /** Identifiants inférieurs à cette valeur : déjà affichés, pas d'animation d'arrivée. */
    var freshFrom by mutableStateOf(Long.MAX_VALUE)

    val drafts = mutableStateMapOf<Long, String>()
    val pending = mutableStateMapOf<Long, List<Attachment>>()
    val replying = mutableStateMapOf<Long, Long>()
    val editing = mutableStateMapOf<Long, Long>()
    val todoMode = mutableStateMapOf<Long, Boolean>()
    var copying by mutableStateOf(0)

    init { prefs.all.forEach { (k, v) -> k.toLongOrNull()?.let { drafts[it] = v as String } } }

    fun saveDrafts() {
        prefs.edit().clear().apply { drafts.forEach { (k, v) -> if (v.isNotBlank() && k !in editing) putString(k.toString(), v) } }.apply()
        viewModelScope.launch(Dispatchers.IO) { store.flush() }
    }

    fun up(f: (AppData) -> AppData) = store.update(f)

    fun go(r: Route) { selection = null; if (route != r) stack.add(r) }
    fun back() {
        selection = null
        if (route == Route.Gmail) { schedule = pausedSchedule; pausedSchedule = null }
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
    fun home() { selection = null; pausedSchedule = null; while (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun open(conv: Long, origin: String = "", msg: Long? = null) {
        focus = msg
        val r = route
        if (r is Route.Conv && r.id == conv) { selection = null; return }
        go(Route.Conv(conv, origin))
    }

    fun newConversation(title: String, color: Int): Long {
        var id = 0L
        up { val (d, i) = Ops.newConversation(it, title, color, System.currentTimeMillis()); id = i; d }
        return id
    }

    fun send(conv: Long, remindAt: Long? = null, notify: Boolean = true, email: Boolean = false, extra: Attachment? = null) {
        val text = if (extra == null) drafts[conv].orEmpty() else ""
        editing[conv]?.let { id ->
            up { Ops.edit(it, id, text) }
            editing.remove(conv); drafts.remove(conv); return
        }
        val atts = if (extra != null) listOf(extra) else pending[conv].orEmpty()
        if (text.isBlank() && atts.isEmpty()) return
        freshFrom = data.value.nextId
        up { Ops.send(it, conv, text, System.currentTimeMillis(), atts, todoMode[conv] == true, replying[conv], remindAt, notify, email) }
        if (extra == null) { drafts.remove(conv); pending.remove(conv) }
        replying.remove(conv)
    }

    fun startEdit(conv: Long, id: Long) {
        val m = data.value.message(id) ?: return
        replying.remove(conv); editing[conv] = id; drafts[conv] = m.text
    }
    fun cancelEdit(conv: Long) { editing.remove(conv); drafts.remove(conv) }

    fun attach(conv: Long, uris: List<Uri>) {
        if (uris.isEmpty()) return
        copying++
        viewModelScope.launch {
            for (u in uris) {
                val r = withContext(Dispatchers.IO) { runCatching { media.copyIn(u) } }
                r.onSuccess { pending[conv] = pending[conv].orEmpty() + it }.onFailure { toast("Impossible de lire ce fichier") }
            }
            copying--
        }
    }

    fun attachPhoto(conv: Long, name: String) = viewModelScope.launch {
        val f = media.file(name)
        if (f.length() == 0L) { f.delete(); return@launch }
        val at = withContext(Dispatchers.IO) { media.describe(f, "Photo", "image/jpeg") }
        pending[conv] = pending[conv].orEmpty() + at
    }

    /** Appli quittée pendant un vocal : l'enregistrement est gardé dans la zone d'écriture, prêt à envoyer. */
    fun parkVoice() {
        val c = recorder.conv ?: return
        recorder.stop(true)?.let { pending[c] = pending[c].orEmpty() + it }
    }

    fun openGuide(from: Schedule? = null) { link = LinkState.Idle; schedule = null; pausedSchedule = from; go(Route.Gmail) }

    /** Le compte n'est enregistré que si Gmail a accepté l'e-mail de test. */
    fun tryLink(address: String, code: String) {
        if (link == LinkState.Sending) return
        link = LinkState.Sending
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { mailer.test(address, code, address); mailer.account.link(address, code) } }
            link = r.fold({ up { it.copy(settings = it.settings.copy(email = true)) }; LinkState.Ok(address) }, { explain(it) })
        }
    }

    fun retest() = viewModelScope.launch {
        val to = mailer.account.recipient ?: return@launch
        toast("Envoi du test…")
        val r = withContext(Dispatchers.IO) { runCatching { mailer.test(mailer.account.address!!, mailer.account.code() ?: throw SmtpAuthException(535, "code illisible"), to) } }
        toast(r.fold({ "Gmail a accepté l'e-mail envoyé à $to" }, { explain(it).text }))
    }

    private fun explain(e: Throwable): LinkState.Failed = when {
        e is SmtpAuthException -> LinkState.Failed("Gmail a refusé le code. Vérifie l'adresse, et que le code vient du même compte. S'il a déjà été supprimé, crée-en un nouveau.", true)
        e is SmtpException && e.permanent -> LinkState.Failed("Gmail a refusé l'envoi (erreur ${e.code}). Vérifie l'adresse.", true)
        e is SmtpException -> LinkState.Failed("Gmail est momentanément indisponible (erreur ${e.code}). Réessaie dans quelques minutes.", false)
        else -> LinkState.Failed("Impossible de joindre Gmail. Vérifie ta connexion Internet. Certains réseaux d'entreprise bloquent aussi l'envoi d'e-mails.", false)
    }

    fun unlink() { mailer.cancelAll(); mailer.account.unlink(); up { it.copy(settings = it.settings.copy(email = false)) } }

    fun toast(t: String) = Toast.makeText(getApplication(), t, Toast.LENGTH_LONG).show()

    fun toggleSelect(conv: Long?, id: Long) {
        val s = selection
        val ids = if (s == null || s.conv != conv) setOf(id) else if (id in s.ids) s.ids - id else s.ids + id
        selection = if (ids.isEmpty()) null else Selection(conv, ids)
    }

    fun swipe(action: Swipe, conv: Long, id: Long, copy: (Set<Long>) -> Unit, pinnedZone: Boolean) {
        val ids = setOf(id)
        when (action) {
            Swipe.NONE -> {}
            Swipe.REPLY -> if (pinnedZone) open(conv, msg = id) else { editing.remove(conv)?.let { drafts.remove(conv) }; replying[conv] = id }
            Swipe.PIN -> up { Ops.togglePin(it, ids) }
            Swipe.TODO -> up { Ops.toggleTodo(it, ids) }
            Swipe.SIDE -> up { Ops.flip(it, ids) }
            Swipe.REMIND -> schedule = Schedule(conv, ids)
            Swipe.COPY -> copy(ids)
            Swipe.DELETE -> if (pinnedZone) up { Ops.unpin(it, ids) } else confirmDelete = ids
        }
    }

    fun addZone(t: ZoneType, conv: Long? = null) { up { Ops.addZone(it, t, conv) }; home() }

    fun export(uri: Uri) = viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) { runCatching { getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { store.export(it) } }.isSuccess }
        toast(if (ok) "Sauvegarde enregistrée" else "La sauvegarde n'a pas pu être écrite")
    }

    fun import(uri: Uri) = viewModelScope.launch {
        val r = withContext(Dispatchers.IO) { runCatching { getApplication<Application>().contentResolver.openInputStream(uri)!!.use { store.import(it) }; mailer.cancelAll() } }
        if (r.isSuccess) { drafts.clear(); pending.clear(); replying.clear(); editing.clear(); home(); toast("Sauvegarde restaurée") }
        else toast("Ce fichier n'est pas une sauvegarde Aparté lisible. Rien n'a été modifié.")
    }
}
