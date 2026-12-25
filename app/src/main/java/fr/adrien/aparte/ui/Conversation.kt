@file:OptIn(ExperimentalFoundationApi::class)

package fr.adrien.aparte.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import fr.adrien.aparte.logic.*
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt

private sealed interface Item {
    val key: Any
    data class Msg(val m: Message) : Item { override val key get() = m.id }
    data class Day(val d: LocalDate) : Item { override val key get() = "jour-${d.toEpochDay()}" }
}

/** Messages d'une conversation, le plus récent en bas. */
@Composable
fun MessageList(vm: AppVm, d: AppData, conv: Long, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val items = remember(d.messages, conv) {
        val l = Ops.thread(d, conv).asReversed()
        buildList<Item> {
            l.forEachIndexed { i, m ->
                add(Item.Msg(m))
                val day = When.local(m.at).toLocalDate()
                if (i == l.lastIndex || When.local(l[i + 1].at).toLocalDate() != day) add(Item.Day(day))
            }
        }
    }
    val state = rememberLazyListState()
    val last = (items.firstOrNull() as? Item.Msg)?.m?.id
    var seen by remember(conv) { mutableStateOf(last) }
    LaunchedEffect(last) { if (last != null && last != seen) { seen = last; if (vm.focus == null) state.animateScrollToItem(0) } }
    val focus = vm.focus
    LaunchedEffect(focus, items.size) {
        val i = if (focus == null) -1 else items.indexOfFirst { it is Item.Msg && it.m.id == focus }
        if (i >= 0) { delay(120); state.animateScrollToItem((i - 2).coerceAtLeast(0)) }
    }
    if (items.isEmpty()) Box(modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
        Text("Écris-toi un premier message", color = p.sub, textAlign = TextAlign.Center)
    } else LazyColumn(modifier.fillMaxSize().testTag("fil"), state, contentPadding = PaddingValues(vertical = 8.dp), reverseLayout = true) {
        items(items, { it.key }, { it::class }) { it ->
            when (it) {
                is Item.Msg -> MessageRow(vm, d, it.m, false, Modifier.animateItem(fadeInSpec = null, placementSpec = spring(.82f, 420f), fadeOutSpec = tween(180)))
                is Item.Day -> Text(
                    When.day(it.d, LocalDate.now()), Modifier.animateItem().fillMaxWidth().padding(vertical = 8.dp),
                    color = p.sub, fontSize = 12.sp, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Zone d'écriture : texte, pièces jointes, photo, vocal, réponse, modification, mode à faire. */
@Composable
fun Composer(vm: AppVm, d: AppData, conv: Long, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val keys = LocalFocusManager.current
    val draft = vm.drafts[conv].orEmpty()
    val pending = vm.pending[conv].orEmpty()
    val editing = vm.editing[conv]
    val todo = vm.todoMode[conv] == true
    var menu by remember { mutableStateOf(false) }
    var shot by rememberSaveable { mutableStateOf("") }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { vm.attach(conv, it) }
    val doc = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.attach(conv, it) }
    val cam = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok && shot.isNotEmpty()) vm.attachPhoto(conv, shot) }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (!ok) vm.toast("Autorise le micro pour enregistrer une note vocale") }
    val micAllowed = { ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED }
    val recording = vm.recorder.conv == conv
    val canSend = draft.isNotBlank() || pending.isNotEmpty() || editing != null
    fun finishVoice(keep: Boolean) {
        val a = vm.recorder.stop(keep)
        if (a != null) vm.send(conv, extra = a)
    }

    Column(modifier.fillMaxWidth()) {
        val reply = d.message(vm.replying[conv])
        AnimatedVisibility(reply != null || editing != null, enter = expandVertically(spring(.8f, 500f)) + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            var shown by remember { mutableStateOf("") }
            val now = if (editing != null) "Modification du message" else reply?.let { Ops.preview(it) }
            if (now != null) shown = now
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (editing != null) Ic.Edit else Ic.Reply, if (editing != null) null else "Réponse à", Modifier.size(18.dp), p.sub)
                Text(shown, Modifier.weight(1f).padding(horizontal = 10.dp), color = p.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconBtn(Ic.Close, "Annuler", tint = p.sub) { if (editing != null) vm.cancelEdit(conv) else vm.replying.remove(conv) }
            }
        }
        AnimatedVisibility(pending.isNotEmpty() || vm.copying > 0, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            LazyRow(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                items(pending, { it.file }) { a ->
                    Box(Modifier.animateItem()) {
                        Box(Modifier.size(72.dp).clip(RoundedCornerShape(16.dp)).background(p.field), Alignment.Center) {
                            val b = if (a.kind == AttKind.IMAGE) rememberBitmap(vm, a.file, 720) else null
                            if (b != null) Image(b.asImageBitmap(), a.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            else Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Ic.File, null, Modifier.size(20.dp), p.ink)
                                Text(a.name, color = p.ink, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            }
                        }
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(3.dp).size(26.dp).clip(CircleShape).background(p.action).clickable { vm.pending[conv] = pending - a },
                            Alignment.Center,
                        ) { Icon(Ic.Close, "Retirer", Modifier.size(14.dp), p.onAction) }
                    }
                }
                if (vm.copying > 0) item { Box(Modifier.size(72.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), p.ink, 2.dp) } }
            }
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(p.field).padding(6.dp), verticalAlignment = Alignment.Bottom) {
            AnimatedContent(recording, Modifier.weight(1f), transitionSpec = { (fadeIn() + slideInHorizontally { it / 4 }).togetherWith(fadeOut()) }, label = "vocal") { rec ->
                if (rec) RecordingBar(vm) { finishVoice(false) }
                else Row(verticalAlignment = Alignment.Bottom) {
                    IconBtn(if (todo) Ic.Done else Ic.Plus, if (todo) "Mode à faire actif, options" else "Joindre ou changer de mode", tint = if (todo) p.onAction else p.ink, bg = if (todo) p.action else Color.Transparent) { menu = true }
                    Box(Modifier.weight(1f)) { MessageText { BasicTextField(
                        draft, { vm.drafts[conv] = it }, Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("ecrire"), maxLines = 6,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = p.ink, fontSize = 16.sp), cursorBrush = SolidColor(p.ink),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        decorationBox = { inner ->
                            Box(Modifier.padding(horizontal = 6.dp, vertical = 11.dp), Alignment.CenterStart) {
                                if (draft.isEmpty()) Text(if (todo) "Tâche à faire" else "Note pour moi", color = p.sub, fontSize = 16.sp, maxLines = 1)
                                inner()
                            }
                        },
                    ) } }
                    AnimatedVisibility(draft.isEmpty() && editing == null, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                        IconBtn(Ic.Camera, "Prendre une photo") {
                            val f = vm.media.newFile("jpg"); f.createNewFile(); shot = f.name
                            runCatching { cam.launch(vm.media.uri(f)) }.onFailure { vm.toast("Aucun appareil photo disponible") }
                        }
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
            val mode = if (recording || canSend) 1 else 0
            val k by animateFloatAsState(if (recording) 1.12f else 1f, spring(.4f, 400f), label = "micro")
            Box(
                Modifier.size(44.dp).graphicsLayer { scaleX = k; scaleY = k }.clip(CircleShape).background(if (recording) p.accent else p.action)
                    .then(
                        if (mode == 1) Modifier.combinedClickable(
                            onClickLabel = "Envoyer", role = Role.Button,
                            onLongClick = if (recording || editing != null) null else ({ haptic.performHapticFeedback(HapticFeedbackType.LongPress); keys.clearFocus(); vm.schedule = Schedule(conv) }),
                            onLongClickLabel = "Planifier",
                        ) { if (recording) finishVoice(true) else vm.send(conv) }.testTag("envoyer")
                        // Le micro démarre au contact : relâcher après un appui long envoie, un appui bref laisse l'enregistrement tourner.
                        else Modifier.semantics { role = Role.Button; onClick("Enregistrer une note vocale") { if (micAllowed()) vm.recorder.start(conv) else mic.launch(Manifest.permission.RECORD_AUDIO); true } }
                            .testTag("micro"),
                    )
                    .pointerInput(conv, canSend) {
                        if (canSend) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (vm.recorder.conv != null) return@awaitEachGesture
                            down.consume()
                            if (!micAllowed()) { mic.launch(Manifest.permission.RECORD_AUDIO); return@awaitEachGesture }
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            if (!vm.recorder.start(conv)) { vm.toast("Le micro n'est pas disponible"); return@awaitEachGesture }
                            val t0 = System.currentTimeMillis()
                            var cancelled = false
                            while (true) {
                                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                c.consume()
                                if (!cancelled && c.position.x - down.position.x < -90.dp.toPx()) { cancelled = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress); finishVoice(false) }
                                if (!c.pressed) break
                            }
                            if (!cancelled && System.currentTimeMillis() - t0 > 600) finishVoice(true)
                        }
                    },
                Alignment.Center,
            ) {
                AnimatedContent(mode, transitionSpec = { (scaleIn(spring(.5f, 500f), .3f) + fadeIn()).togetherWith(scaleOut(targetScale = .3f) + fadeOut()) }, label = "bouton") {
                    if (it == 1) Icon(if (editing != null) Ic.Edit else Ic.Send, "Envoyer", Modifier.size(22.dp), if (recording) Color(0xFF2B0F02) else p.onAction)
                    else Icon(Ic.Mic, "Note vocale", Modifier.size(22.dp), p.onAction)
                }
            }
        }
    }
    if (menu) Sheet({ menu = false }) {
        MenuRow(Ic.Image, "Photo de la galerie") { menu = false; pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        MenuRow(Ic.File, "Fichier (PDF, document…)") { menu = false; doc.launch(arrayOf("*/*")) }
        MenuRow(Ic.Done, "Tout envoyer comme tâche à faire", trailing = { Toggle(todo) }) { vm.todoMode[conv] = !todo }
    }
}

@Composable
fun Toggle(on: Boolean) {
    val p = LocalPalette.current
    Switch(on, null, colors = SwitchDefaults.colors(checkedTrackColor = p.action, checkedThumbColor = p.onAction, uncheckedTrackColor = p.field, uncheckedThumbColor = p.sub, uncheckedBorderColor = p.sub))
}

@Composable
private fun RecordingBar(vm: AppVm, onCancel: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().height(44.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        IconBtn(Ic.Trash, "Annuler l'enregistrement", tint = p.danger, onClick = onCancel)
        Text(duration(vm.recorder.elapsed), color = p.ink, fontWeight = FontWeight.SemiBold)
        val levels = vm.recorder.levels
        Canvas(Modifier.weight(1f).height(32.dp)) {
            val step = 5.dp.toPx(); val n = (size.width / step).toInt()
            val shown = levels.takeLast(n)
            shown.forEachIndexed { i, l ->
                val h = size.height * l / 100f
                val x = size.width - (shown.size - i) * step
                drawRoundRect(p.accent, Offset(x, (size.height - h) / 2), Size(3.dp.toPx(), h), CornerRadius(3.dp.toPx()))
            }
        }
    }
}

/** Options des messages sélectionnés, à la place de la zone d'écriture. */
@Composable
fun SelectionBar(vm: AppVm, d: AppData, modifier: Modifier = Modifier) {
    var kept by remember { mutableStateOf<Selection?>(null) }
    val s = vm.selection
    if (s != null) kept = s
    AnimatedVisibility(
        s != null, modifier,
        enter = slideInVertically(spring(.78f, 420f)) { it } + fadeIn(), exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(200)),
    ) {
        val sel = kept ?: return@AnimatedVisibility
        val msgs = d.messages.filter { it.id in sel.ids }
        val ctx = LocalContext.current
        val zone = sel.conv == null
        val one = msgs.singleOrNull()
        val bg = if (LocalPalette.current.dark) Color(0xFF223742) else Color(0xFF14303D)
        val end = { vm.selection = null }
        AppText(1.15f) { Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(bg).pointerInput(Unit) { detectTapGestures { } }
                .navigationBarsPadding().padding(horizontal = 10.dp).padding(top = 6.dp, bottom = 10.dp).testTag("actions"),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Ic.Close, "Quitter la sélection", tint = Color.White, onClick = end)
                AnimatedContent(sel.ids.size, transitionSpec = { (slideInVertically { it } + fadeIn()).togetherWith(slideOutVertically { -it } + fadeOut()) }, label = "nombre") {
                    Text(if (it == 1) "1 message" else "$it messages", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.weight(1f))
                if (one != null && !zone) IconBtn(Ic.Edit, "Modifier", tint = Color.White) { vm.startEdit(one.conv, one.id); end() }
            }
            val pinned = msgs.isNotEmpty() && msgs.all { it.pinned }
            val todo = msgs.isNotEmpty() && msgs.all { it.todo }
            Row {
                Act(if (pinned) Ic.Unpin else Ic.Pin, if (pinned) "Désépingler" else "Épingler") { vm.up { Ops.togglePin(it, sel.ids) }; end() }
                Act(Ic.Swap, "Changer de côté") { vm.up { Ops.flip(it, sel.ids) }; end() }
                Act(Ic.Reply, "Répondre", enabled = one != null && !zone) { vm.editing.remove(one!!.conv)?.let { vm.drafts.remove(one.conv) }; vm.replying[one.conv] = one.id; end() }
                Act(if (todo) Ic.Text else Ic.Todo, if (todo) "En texte" else "À faire") { vm.up { Ops.toggleTodo(it, sel.ids) }; end() }
            }
            Row {
                Act(Ic.Bell, "Rappel") { msgs.firstOrNull()?.let { vm.schedule = Schedule(it.conv, sel.ids) }; end() }
                Act(Ic.Copy, "Copier") { copyMessages(ctx, vm.media, msgs.sortedBy { it.at }); if (Build.VERSION.SDK_INT < 33) vm.toast("Copié"); end() }
                Act(Ic.Chat, "Déplacer vers") { vm.moveTo = sel.ids; end() }
                if (zone) Act(Ic.Trash, "Retirer", Color(0xFFFFB9A8)) { vm.up { Ops.unpin(it, sel.ids) }; end() }
                else Act(Ic.Trash, "Supprimer", Color(0xFFFFB9A8)) { vm.confirmDelete = sel.ids }
            }
        } }
    }
}

@Composable
private fun RowScope.Act(icon: ImageVector, label: String, tint: Color = Color.White, enabled: Boolean = true, onClick: () -> Unit) {
    val c = if (enabled) tint else Color(0xFF8FA9B6)
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 66.dp).padding(vertical = 8.dp),
        Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(22.dp), c)
        Text(label, color = c, fontSize = 12.sp, lineHeight = 14.sp, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** Une conversation en plein écran. */
@Composable
fun ConversationScreen(vm: AppVm, d: AppData, r: Route.Conv) {
    val p = LocalPalette.current
    val c = d.conv(r.id) ?: return
    var menu by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().shared(r.origin).background(p.zone).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            IconBtn(Ic.Back, "Retour", onClick = vm::back)
            Avatar(c)
            Text(c.title, Modifier.weight(1f), style = title(21), maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconBtn(Ic.Dots, "Options de la conversation") { menu = true }
        }
        Box(Modifier.weight(1f)) { MessageList(vm, d, c.id) }
        val selecting = vm.selection != null
        Box(if (selecting) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))) {
            if (!selecting) Composer(vm, d, c.id, Modifier.padding(horizontal = 12.dp).padding(top = 6.dp, bottom = 12.dp))
            SelectionBar(vm, d)
        }
    }
    if (menu) Sheet({ menu = false }, c.title) {
        MenuRow(Ic.Edit, "Renommer ou changer la couleur") { menu = false; edit = true }
        MenuRow(Ic.Search, "Rechercher") { menu = false; vm.go(Route.Search) }
        MenuRow(Ic.Box, if (c.archived) "Désarchiver" else "Archiver") { menu = false; val on = !c.archived; vm.up { Ops.archive(it, c.id, on) }; if (on) vm.back() }
        MenuRow(Ic.Trash, "Supprimer la conversation", p.danger) { menu = false; del = true }
    }
    if (edit) ConversationDialog(c, { edit = false }) { t, k -> vm.up { Ops.editConversation(it, c.id, t, k) } }
    if (del) Confirm("Supprimer « ${c.title} » ?", "Tous ses messages et ses fichiers seront supprimés définitivement.", "Supprimer", { del = false }) { vm.back(); vm.up { Ops.deleteConversation(it, c.id) } }
}

/** Choix de la date et de l'heure : raccourcis et roulettes. */
@Composable
fun ScheduleSheet(vm: AppVm, d: AppData, s: Schedule) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val start = remember { LocalDateTime.now() }
    val presets = remember { When.presets(start) }
    val existing = s.ids.singleOrNull()?.let { d.message(it) }
    var at by remember { mutableStateOf(existing?.remindAt?.let { When.local(it) }?.takeIf { it.isAfter(start) } ?: presets.first { it.label == "Demain matin" }.at) }
    var notify by remember { mutableStateOf(existing?.takeIf { it.remindAt != null }?.notify ?: d.settings.notify) }
    val linked = vm.mailer.account.linked
    var email by remember { mutableStateOf(existing?.takeIf { it.remindAt != null }?.email ?: d.settings.email) }
    val days = remember { List(366) { start.toLocalDate().plusDays(it.toLong()) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (!ok) vm.toast("Les notifications sont refusées : le message reviendra dans la conversation, sans alerte.") }
    val past = !at.isAfter(LocalDateTime.now())
    val close = { vm.schedule = null }
    Sheet(close, if (s.ids.isEmpty()) "Me le renvoyer plus tard" else "Me le rappeler") {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { presets.forEach { x -> Chip(x.label, at == x.at) { at = x.at } } }
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.field)) {
                Box(Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 8.dp).height(44.dp).clip(RoundedCornerShape(16.dp)).background(p.zone))
                AppText(1.25f) { Row(Modifier.padding(horizontal = 12.dp)) {
                    Wheel(days.map { When.day(it, start.toLocalDate()) }, days.indexOf(at.toLocalDate()).coerceAtLeast(0), "Jour", Modifier.weight(2.2f)) { at = days[it].atTime(at.toLocalTime()) }
                    Wheel(List(24) { "$it h" }, at.hour, "Heure", Modifier.weight(1f)) { at = at.withHour(it) }
                    Wheel(List(12) { (it * 5).toString().padStart(2, '0') }, at.minute / 5, "Minutes", Modifier.weight(1f)) { at = at.withMinute(it * 5) }
                } }
            }
            Column {
                MenuRow(Ic.Bell, "Notification sur le téléphone", trailing = { Toggle(notify) }) { notify = !notify }
                MenuRow(Ic.Mail, "E-mail", trailing = { if (linked) Toggle(email) else Text("Relier Gmail", color = p.sub, fontSize = 14.sp) }) { if (linked) email = !email else vm.openGuide(s) }
                if (s.ids.isEmpty()) { val t = vm.todoMode[s.conv] == true; MenuRow(Ic.Todo, "Mode à faire", trailing = { Toggle(t) }) { vm.todoMode[s.conv] = !t } }
                if (d.messages.any { it.id in s.ids && it.remindAt != null }) MenuRow(Ic.Close, "Annuler le rappel", p.danger) { vm.up { Ops.remind(it, s.ids, null) }; close() }
            }
            BigButton(if (past) "Choisis une heure à venir" else (if (s.ids.isEmpty()) "Planifier pour " else "Rappeler ") + When.sentence(at, LocalDateTime.now()), Modifier.fillMaxWidth().testTag("planifier"), strong = !past) {
                if (at.isAfter(LocalDateTime.now())) {
                    if ((notify || email && linked) && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                    val ms = When.millis(at)
                    if (s.ids.isEmpty()) vm.send(s.conv, ms, notify, email && linked) else vm.up { Ops.remind(it, s.ids, ms, notify, email && linked) }
                    close()
                }
            }
        }
    }
}

@Composable
private fun Wheel(items: List<String>, index: Int, label: String, modifier: Modifier, onIndex: (Int) -> Unit) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    val state = rememberLazyListState(index)
    val rowPx = with(LocalDensity.current) { 44.dp.toPx() }
    val center by remember { derivedStateOf { (state.firstVisibleItemIndex + (state.firstVisibleItemScrollOffset / rowPx).roundToInt()).coerceIn(0, items.lastIndex) } }
    val report by rememberUpdatedState(onIndex)
    var auto by remember { mutableStateOf(false) }
    LaunchedEffect(index) { if (center != index) { auto = true; try { state.animateScrollToItem(index) } finally { auto = false } } }
    LaunchedEffect(Unit) {
        var moved = false
        snapshotFlow { Triple(state.isScrollInProgress, center, auto) }.collect { (moving, c, a) ->
            if (a) { moved = false; return@collect }
            if (moving) { if (moved) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); moved = true } else if (moved) { moved = false; report(c) }
        }
    }
    // Le défilement restant ne doit pas fermer la fenêtre.
    val stop = remember { object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = available
        override suspend fun onPostFling(consumed: Velocity, available: Velocity) = available
    } }
    LazyColumn(
        modifier.height(132.dp).nestedScroll(stop).semantics { contentDescription = "$label : ${items[index]}" }, state,
        contentPadding = PaddingValues(vertical = 44.dp), flingBehavior = androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior(state), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(items.size) { i ->
            Box(Modifier.fillMaxWidth().height(44.dp).graphicsLayer {
                val off = (i - state.firstVisibleItemIndex) - state.firstVisibleItemScrollOffset / rowPx
                val k = kotlin.math.abs(off).coerceIn(0f, 1f)
                scaleX = 1.12f - .16f * k; scaleY = scaleX; alpha = 1f - .3f * k; rotationX = -28f * off.coerceIn(-1f, 1f)
            }, Alignment.Center) {
                Text(items[i], color = p.ink, fontWeight = if (i == center) FontWeight.SemiBold else FontWeight.Normal, fontSize = 16.sp, maxLines = 1)
            }
        }
    }
}
