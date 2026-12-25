@file:OptIn(ExperimentalFoundationApi::class, ExperimentalSharedTransitionApi::class)

package fr.adrien.aparte.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.focus.focusRequester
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
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt

val ZoneType.label get() = when (this) { ZoneType.PINNED -> "Épinglés"; ZoneType.LIST -> "Conversations"; ZoneType.THREAD -> "Fil ouvert" }
val ZoneType.icon get() = when (this) { ZoneType.PINNED -> Ic.Pin; ZoneType.LIST -> Ic.ListI; ZoneType.THREAD -> Ic.Chat }

@Composable
fun App(vm: AppVm) {
    val d by vm.data.collectAsState()
    AparteTheme(d.settings) {
        val p = LocalPalette.current
        BackHandler(vm.selection != null || vm.stack.size > 1) { if (vm.selection != null) vm.selection = null else vm.back() }
        // Une conversation supprimée ailleurs ne doit pas rester ouverte.
        val r = vm.route
        LaunchedEffect(r, d.conversations) { if (r is Route.Conv && d.conv(r.id) == null) vm.back() }
        Box(Modifier.fillMaxSize().background(p.page)) {
            SharedTransitionLayout {
                AnimatedContent(
                    vm.route, transitionSpec = {
                        val deeper = initialState == Route.Home
                        (fadeIn(tween(260)) + if (deeper) scaleIn(spring(1f, 420f), .96f) else scaleIn(spring(1f, 420f), 1.03f))
                            .togetherWith(fadeOut(tween(180))).using(SizeTransform(clip = false))
                    }, label = "écran",
                ) { route ->
                    CompositionLocalProvider(LocalShared provides this@SharedTransitionLayout, LocalVisibility provides this) {
                        when (route) {
                            Route.Home -> Home(vm, d)
                            is Route.Conv -> ConversationScreen(vm, d, route)
                            Route.Organise -> Organise(vm, d)
                            Route.Options -> Options(vm, d)
                            Route.Archived -> Archived(vm, d)
                            Route.Search -> Search(vm, d)
                            Route.Gmail -> GmailGuide(vm)
                        }
                    }
                }
            }
            if (vm.route == Route.Home) SelectionBar(vm, d, Modifier.align(Alignment.BottomCenter))
        }
        vm.schedule?.let { ScheduleSheet(vm, d, it) }
        vm.viewer?.let { Viewer(vm, it) }
        vm.confirmDelete?.let { ids ->
            Confirm(
                if (ids.size == 1) "Supprimer ce message ?" else "Supprimer ${ids.size} messages ?", "La suppression est définitive.", "Supprimer",
                { vm.confirmDelete = null },
            ) { vm.up { Ops.delete(it, ids) }; vm.selection = null }
        }
        vm.moveTo?.let { ids -> PickConversation(vm, d, "Déplacer vers", { vm.moveTo = null }) { c -> vm.up { Ops.move(it, ids, c) } } }
        vm.incoming?.let { inc ->
            PickConversation(vm, d, "Ajouter à", { vm.incoming = null }) { c ->
                if (inc.text.isNotBlank()) vm.drafts[c] = listOf(vm.drafts[c].orEmpty(), inc.text).filter { it.isNotBlank() }.joinToString("\n")
                vm.attach(c, inc.uris); vm.home(); vm.open(c)
            }
        }
    }
}

/** Choisir une conversation existante ou en créer une. */
@Composable
fun PickConversation(vm: AppVm, d: AppData, title: String, onClose: () -> Unit, onPick: (Long) -> Unit) {
    val p = LocalPalette.current
    var create by remember { mutableStateOf(false) }
    if (create) ConversationDialog(null, onClose) { t, c -> onPick(vm.newConversation(t, c)) }
    else Sheet(onClose, title) {
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            item { MenuRow(Ic.Plus, "Nouvelle conversation") { create = true } }
            items(Ops.active(d), { it.id }) { c ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onPick(c.id); onClose() }.heightIn(min = 56.dp).padding(horizontal = 2.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) { Avatar(c); Text(c.title, color = p.ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@Composable
fun Home(vm: AppVm, d: AppData) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    val options = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.go(Route.Options) }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onLongPress = { options() }) }.testTag("accueil")) {
        if (d.zones.isEmpty()) Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
        ) {
            Text("Aparté", style = title(40), color = p.ink)
            Text("Une conversation avec toi-même. Compose ta page avec les zones de ton choix.", color = p.sub, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            BigButton("Ajouter une zone", icon = Ic.Plus, modifier = Modifier.testTag("premiere-zone")) { vm.go(Route.Options) }
            Text("Plus tard, reste appuyé entre deux zones pour retrouver ces options.", color = p.sub, fontSize = 13.sp, textAlign = TextAlign.Center)
        } else Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding()
                .verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 12.dp).padding(top = 6.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            d.zones.forEach { z -> key(z.id) { ZoneCard(vm, d, z) } }
            Row(Modifier.fillMaxWidth().padding(bottom = if (vm.selection != null) 200.dp else 6.dp), Arrangement.Center) {
                IconBtn(Ic.Plus, "Ajouter une zone") { vm.go(Route.Options) }
                IconBtn(Ic.Resize, "Organiser les zones") { vm.go(Route.Organise) }
                IconBtn(Ic.Search, "Rechercher") { vm.go(Route.Search) }
                IconBtn(Ic.Gear, "Réglages") { vm.go(Route.Options) }
            }
        }
    }
}

@Composable
private fun ZoneCard(vm: AppVm, d: AppData, z: Zone) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf(false) }
    var create by remember { mutableStateOf(false) }
    val c = d.conv(z.conv)
    val key = "zone-${z.id}"
    val pinned = z.type == ZoneType.PINNED
    val ink = if (pinned) p.pinnedInk else p.ink
    val view = LocalConfiguration.current.screenHeightDp
    Column(
        Modifier.fillMaxWidth().height(z.height.coerceAtMost((view - 60).coerceAtLeast(ZONE_MIN)).dp).shared(key).clip(RoundedCornerShape(28.dp)).background(if (pinned) p.pinnedZone else p.zone)
            .pointerInput(Unit) { detectTapGestures(onLongPress = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.go(Route.Organise) }) }
            .testTag(key),
    ) {
        Row(
            Modifier.fillMaxWidth().then(
                if (c != null) Modifier.combinedClickable(onClickLabel = "Ouvrir en plein écran", onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.go(Route.Organise) }) { vm.open(c.id, key) } else Modifier,
            ).padding(start = 16.dp, end = 4.dp, top = 6.dp).heightIn(min = 46.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            if (c != null) Avatar(c, 30.dp) else Icon(z.type.icon, null, Modifier.size(20.dp), ink)
            Text(c?.title ?: z.type.label, Modifier.weight(1f), style = title(19), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (z.type == ZoneType.LIST) IconBtn(Ic.Plus, "Nouvelle conversation") { create = true }
            IconBtn(Ic.Dots, "Options de la zone ${c?.title ?: z.type.label}", tint = ink) { menu = true }
        }
        when (z.type) {
            ZoneType.PINNED -> {
                val list = remember(d.messages, d.conversations) { Ops.pinned(d).asReversed() }
                if (list.isEmpty()) Hint("Les messages que tu épingles apparaissent ici.", ink)
                else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 10.dp)) {
                    items(list, { it.id }) { MessageRow(vm, d, it, true, Modifier.animateItem()) }
                }
            }
            ZoneType.LIST -> ConversationRows(vm, d, key) { create = true }
            ZoneType.THREAD -> if (c == null) Column(Modifier.fillMaxSize().padding(16.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                BigButton("Choisir une conversation", strong = false) { pick = true }
            } else {
                Box(Modifier.weight(1f)) { MessageList(vm, d, c.id) }
                Composer(vm, d, c.id, Modifier.padding(horizontal = 10.dp).padding(top = 4.dp, bottom = 10.dp))
            }
        }
    }
    if (menu) Sheet({ menu = false }, c?.title ?: z.type.label) {
        if (z.type == ZoneType.THREAD) {
            if (c != null) MenuRow(Ic.Chat, "Ouvrir en plein écran") { menu = false; vm.open(c.id, key) }
            MenuRow(Ic.Swap, "Changer la conversation affichée") { menu = false; pick = true }
        }
        ZoneType.entries.filter { it != z.type }.forEach { t ->
            MenuRow(t.icon, "Transformer en zone «\u00a0${t.label}\u00a0»") { menu = false; if (t == ZoneType.THREAD) pick = true else vm.up { Ops.setZone(it, z.id, t, null) } }
        }
        MenuRow(Ic.Resize, "Déplacer ou redimensionner") { menu = false; vm.go(Route.Organise) }
        if (c != null) MenuRow(Ic.Box, "Archiver la conversation") { menu = false; vm.up { Ops.archive(it, c.id, true) } }
        MenuRow(Ic.Close, "Supprimer la zone", p.danger) { menu = false; vm.up { Ops.removeZone(it, z.id) } }
        if (z.type != ZoneType.LIST) Text("Supprimer une zone ne supprime aucun message.", Modifier.padding(6.dp), color = p.sub, fontSize = 13.sp)
    }
    if (pick) PickConversation(vm, d, "Conversation affichée", { pick = false }) { id -> vm.up { Ops.setZone(it, z.id, ZoneType.THREAD, id) } }
    if (create) ConversationDialog(null, { create = false }) { t, k -> vm.open(vm.newConversation(t, k)) }
}

@Composable
private fun Hint(text: String, color: Color) = Box(Modifier.fillMaxSize().padding(20.dp), Alignment.Center) { Text(text, color = color, textAlign = TextAlign.Center) }

@Composable
private fun ConversationRows(vm: AppVm, d: AppData, zone: String, onCreate: () -> Unit) {
    val p = LocalPalette.current
    val list = remember(d.conversations, d.messages) { Ops.active(d) }
    val last = remember(d.messages) { d.messages.groupBy { it.conv }.mapValues { (_, l) -> l.maxWith(compareBy({ it.at }, { it.id })) } }
    val tasks = remember(d.messages) { d.messages.filter { it.todo }.groupBy { it.conv }.mapValues { (_, l) -> l.count { it.done } to l.size } }
    if (list.isEmpty()) Column(Modifier.fillMaxSize().padding(16.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        BigButton("Nouvelle conversation", icon = Ic.Plus, strong = false, onClick = onCreate)
    } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
        items(list, { it.id }) { c ->
            val m = last[c.id]
            Row(
                Modifier.animateItem().fillMaxWidth().clickable { vm.open(c.id) }.heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 5.dp).testTag("conv-${c.title}"),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Avatar(c)
                Column(Modifier.weight(1f)) {
                    Text(c.title, color = p.ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m?.let { Ops.preview(it) } ?: "Aucun message", color = p.sub, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (m != null) Text(When.short(When.local(m.at), LocalDateTime.now()), color = p.sub, fontSize = 12.sp, lineHeight = 16.sp)
                    tasks[c.id]?.let { (a, n) -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Ic.Done, "Tâches faites", Modifier.size(12.dp), p.sub); Text("$a/$n", color = p.sub, fontSize = 12.sp, lineHeight = 16.sp) } }
                }
            }
        }
    }
}

/** Page réduite pour tenir à l'écran : déplacer les zones, tirer les poignées. */
@Composable
fun Organise(vm: AppVm, d: AppData) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(start = 20.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Organiser", Modifier.weight(1f), style = title(24), color = p.ink)
            Box(Modifier.testTag("termine")) { BigButton("Terminé") { vm.home() } }
        }
        Text("Toute la page est réduite pour tenir à l'écran. Glisse une zone pour la déplacer, tire sa poignée pour l'agrandir.", Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp), color = p.sub)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val gap = 14.dp; val minH = 72.dp
            val n = d.zones.size
            val room = maxHeight - 72.dp - gap * n
            val total = d.zones.sumOf { it.height }.coerceAtLeast(1)
            val fit = (room.value / total).coerceIn(.05f, .8f)
            var frozen by remember { mutableStateOf<Float?>(null) }
            val scale by animateFloatAsState(frozen ?: fit, spring(.9f, 300f), label = "échelle")
            val overflow = minH * n + gap * n + 72.dp > maxHeight
            val list = rememberLazyListState()
            var dragged by remember { mutableStateOf<Long?>(null) }
            var offset by remember { mutableFloatStateOf(0f) }
            var resized by remember { mutableStateOf<Long?>(null) }
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 36.dp), list, verticalArrangement = Arrangement.spacedBy(gap),
                contentPadding = PaddingValues(bottom = 16.dp), userScrollEnabled = dragged == null && resized == null,
            ) {
                itemsIndexed(d.zones, { _, z -> z.id }) { _, z ->
                    val me = dragged == z.id
                    val lift by animateFloatAsState(if (me) 1.04f else 1f, spring(.6f, 500f), label = "soulève")
                    val active = resized == z.id
                    val ring by animateColorAsState(if (active || me) p.accent else p.accent.copy(alpha = 0f), label = "contour")
                    val pinned = z.type == ZoneType.PINNED
                    val ink = if (pinned) p.pinnedInk else p.ink
                    val c = d.conv(z.conv)
                    val drag: suspend PointerInputScope.() -> Unit = {
                        val start: (Offset) -> Unit = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); dragged = z.id; offset = 0f }
                        val move: (PointerInputChange, Offset) -> Unit = { ch, dy ->
                            ch.consume(); offset += dy.y
                            val info = list.layoutInfo.visibleItemsInfo
                            val cur = info.firstOrNull { it.key == z.id }
                            if (cur != null) {
                                val top = cur.offset + offset
                                val bottom = top + cur.size
                                val zones = vm.data.value.zones
                                val i = zones.indexOfFirst { it.id == z.id }
                                // Le bord de la zone doit dépasser le milieu de sa voisine. On attend que la liste ait été redessinée
                                // après un échange, sinon les positions mesurées sont périmées.
                                if (cur.index == i) {
                                    val down = info.firstOrNull { it.index == i + 1 && i < zones.lastIndex }?.takeIf { bottom > it.offset + it.size / 2 }
                                    val up = info.firstOrNull { it.index == i - 1 }?.takeIf { top < it.offset + it.size / 2 }
                                    val other = down ?: up
                                    if (other != null) {
                                        val sp = with(density) { gap.toPx() }
                                        offset += if (down != null) -(other.size + sp) else other.size + sp
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
                                        vm.up { Ops.moveZone(it, i, other.index) }
                                    }
                                }
                            }
                        }
                        val end = { dragged = null; offset = 0f }
                        if (overflow) detectDragGesturesAfterLongPress(start, end, end, move) else detectDragGestures(start, end, end, move)
                    }
                    Box(
                        Modifier.zIndex(if (me) 1f else 0f).then(if (me) Modifier else Modifier.animateItem()).fillMaxWidth()
                            .graphicsLayer { translationY = if (me) offset else 0f; scaleX = lift; scaleY = lift }
                            .height(maxOf(minH, (z.height * scale).dp)).shared("zone-${z.id}", 24.dp).clip(RoundedCornerShape(24.dp))
                            .background(if (pinned) p.pinnedZone else p.zone).border(3.dp, ring, RoundedCornerShape(24.dp))
                            .pointerInput(z.id, overflow, block = drag).testTag("org-${z.id}"),
                    ) {
                        AppText(1.2f) { Column(Modifier.fillMaxSize()) {
                            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp).height(48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                                if (c != null) Avatar(c, 26.dp) else Icon(z.type.icon, null, Modifier.size(19.dp), ink)
                                Text(c?.title ?: z.type.label, Modifier.weight(1f), style = title(17), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                SizeLabel(z.height, ink) { h -> vm.up { Ops.resizeZone(it, z.id, h) } }
                                IconBtn(Ic.Close, "Retirer la zone ${c?.title ?: z.type.label}", tint = ink) { vm.up { Ops.removeZone(it, z.id) } }
                            }
                            Sketch(vm, d, z, ink)
                        } }
                        Box(
                            Modifier.align(Alignment.BottomCenter).size(120.dp, 28.dp).pointerInput(z.id) {
                                detectVerticalDragGestures(
                                    onDragStart = { frozen = fit; resized = z.id; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                    onDragEnd = { frozen = null; resized = null }, onDragCancel = { frozen = null; resized = null },
                                ) { ch, dy ->
                                    ch.consume()
                                    acc += dy / density.density / (frozen ?: fit)
                                    val whole = acc.toInt()
                                    if (whole != 0) { acc -= whole; vm.up { x -> Ops.resizeZone(x, z.id, (x.zones.firstOrNull { it.id == z.id }?.height ?: 300) + whole) } }
                                }
                            }.semantics { contentDescription = "Redimensionner ${c?.title ?: z.type.label}" }.testTag("poignee-${z.id}"),
                            Alignment.BottomCenter,
                        ) {
                            val w by animateDpAsState(if (active) 72.dp else 44.dp, spring(.5f, 400f), label = "poignée")
                            Box(Modifier.padding(bottom = 7.dp).size(w, 6.dp).clip(CircleShape).background(if (active) p.accent else ink.copy(alpha = .45f)))
                        }
                    }
                }
                item("ajouter") {
                    val dash = p.sub
                    Row(
                        Modifier.animateItem().fillMaxWidth().height(56.dp).clip(RoundedCornerShape(24.dp)).clickable { vm.go(Route.Options) }.drawBehind {
                            drawRoundRect(dash, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 14f))), cornerRadius = CornerRadius(24.dp.toPx()))
                        }, Arrangement.Center, Alignment.CenterVertically,
                    ) { Icon(Ic.Plus, null, Modifier.size(20.dp), p.ink); Spacer(Modifier.width(8.dp)); Text("Ajouter une zone", color = p.ink, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}

/** Reste d'un déplacement de poignée, en dp non entiers (un seul geste à la fois). */
private var acc = 0f

private val SIZES = listOf(210 to "Petite", 320 to "Moyenne", 500 to "Grande", 1400 to "Plein écran")

@Composable
private fun SizeLabel(h: Int, ink: Color, onSize: (Int) -> Unit) {
    val i = SIZES.indices.minBy { kotlin.math.abs(SIZES[it].first.coerceAtMost(720) - h.coerceAtMost(720)) }
    val screen = LocalConfiguration.current.screenHeightDp - 60
    Text(
        SIZES[i].second, Modifier.clip(CircleShape).clickable(onClickLabel = "Changer la taille") { onSize(SIZES[(i + 1) % SIZES.size].first.coerceAtMost(screen)) }.padding(horizontal = 8.dp, vertical = 8.dp),
        color = ink, fontSize = 13.sp, maxLines = 1,
    )
}

/** Aperçu du contenu en miniature : on reconnaît ses messages à leur place et à leur couleur. */
@Composable
private fun Sketch(vm: AppVm, d: AppData, z: Zone, ink: Color) {
    val p = LocalPalette.current
    val msgs = remember(d.messages, z) { (if (z.type == ZoneType.PINNED) Ops.pinned(d) else z.conv?.let { Ops.thread(d, it) } ?: emptyList()).takeLast(12).reversed() }
    val convs = remember(d.conversations, z) { if (z.type == ZoneType.LIST) Ops.active(d) else emptyList() }
    Canvas(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 20.dp).clipToBounds()) {
        val h = 12.dp.toPx(); val g = 6.dp.toPx(); val r = CornerRadius(h / 2)
        if (z.type == ZoneType.LIST) convs.forEachIndexed { i, c ->
            val y = i * (h + g + 2.dp.toPx())
            if (y + h <= size.height) {
                drawRoundRect(AVATARS[c.color.mod(AVATARS.size)].first, Offset(0f, y), Size(h, h), CornerRadius(h * .36f))
                drawRoundRect(ink.copy(alpha = .22f), Offset(h + g, y + h * .2f), Size(size.width * (.3f + .05f * (c.title.length % 6)), h * .6f), r)
            }
        } else msgs.forEachIndexed { i, m ->
            val y = if (z.type == ZoneType.PINNED) i * (h + g) else size.height - (i + 1) * (h + g)
            val w = size.width * (.28f + .4f * (m.text.length.coerceAtMost(40) / 40f))
            if (y >= -1f && y + h <= size.height) drawRoundRect(if (m.pinned) p.pinned else if (m.left) p.leftBubble else p.message, Offset(if (m.left) 0f else size.width - w, y), Size(w, h), r)
        }
    }
}

@Composable
fun Options(vm: AppVm, d: AppData) {
    val p = LocalPalette.current
    var pick by remember { mutableStateOf(false) }
    var choose by remember { mutableStateOf<Boolean?>(null) }
    var theme by remember { mutableStateOf(false) }
    var restore by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(false) }
    val s = d.settings
    val set = { f: (Settings) -> Settings -> vm.up { it.copy(settings = f(it.settings)) } }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { it?.let(vm::export) }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::import) }
    Column(Modifier.fillMaxSize().background(p.zone).windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Ajouter une zone", Modifier.weight(1f), style = title(24), color = p.ink)
            IconBtn(Ic.Close, "Fermer", onClick = vm::back)
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(Ic.Pin, "Épinglés", "Tous les messages épinglés, réunis", p.pinnedZone, p.pinnedInk) { vm.addZone(ZoneType.PINNED) }
            Tile(Ic.ListI, "Conversations", "La liste, pour ouvrir ou créer", p.field, p.ink) { vm.addZone(ZoneType.LIST) }
            Tile(Ic.Chat, "Fil ouvert", "Une conversation toujours affichée", p.message, onColor(p.message)) { pick = true }
        }
        Text("Réglages", Modifier.padding(top = 26.dp, bottom = 4.dp), style = title(21), color = p.ink)
        Setting("Glisser un message à droite", s.swipeRight.label) { choose = true }
        Setting("Glisser un message à gauche", s.swipeLeft.label) { choose = false }
        Tints("Couleur des messages", MESSAGE_TINTS, s.messageColor) { i -> set { it.copy(messageColor = i) } }
        Tints("Couleur des épinglés", PINNED_TINTS, s.pinnedColor) { i -> set { it.copy(pinnedColor = i) } }
        Setting("Thème", s.theme.label) { theme = true }
        Row(Modifier.fillMaxWidth().clickable { set { it.copy(notify = !it.notify) } }.heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Notifier les rappels", Modifier.weight(1f), color = p.ink); Toggle(s.notify)
        }
        MailSettings(vm, d)
        Setting("Taille du texte", scaleLabel(s)) { size = true }
        Setting("Conversations archivées", d.conversations.count { it.archived }.toString()) { vm.go(Route.Archived) }
        Text("Sauvegarde", Modifier.padding(top = 22.dp, bottom = 4.dp), style = title(21), color = p.ink)
        Text("Tes notes restent sur ce téléphone, sauf les rappels que tu t'envoies par e-mail. Exporte un fichier pour garder une copie ou changer d'appareil. Ton compte Gmail n'y figure pas.", color = p.sub, fontSize = 14.sp)
        Row(Modifier.padding(top = 12.dp, bottom = 28.dp), Arrangement.spacedBy(10.dp)) {
            BigButton("Exporter", Modifier.weight(1f), strong = false) { save.launch("aparte-${LocalDate.now()}.zip") }
            BigButton("Restaurer", Modifier.weight(1f), strong = false) { if (d.messages.isEmpty()) load.launch(arrayOf("*/*")) else restore = true }
        }
    }
    if (pick) PickConversation(vm, d, "Conversation à afficher", { pick = false }) { vm.addZone(ZoneType.THREAD, it) }
    choose?.let { right ->
        Sheet({ choose = null }, if (right) "Glisser à droite" else "Glisser à gauche") {
            Swipe.entries.forEach { a ->
                val on = a == if (right) s.swipeRight else s.swipeLeft
                MenuRow(a.icon, a.label, trailing = { if (on) Icon(Ic.Done, "Choisi", Modifier.size(20.dp), p.ink) }) { set { if (right) it.copy(swipeRight = a) else it.copy(swipeLeft = a) }; choose = null }
            }
        }
    }
    if (theme) Sheet({ theme = false }, "Thème") {
        ThemeMode.entries.forEach { t -> MenuRow(if (t == s.theme) Ic.Done else Ic.Todo, t.label) { set { it.copy(theme = t) }; theme = false } }
    }
    if (size) TextSizes(vm, d) { size = false }
    if (restore) Confirm("Remplacer tes notes ?", "Les conversations actuelles seront remplacées par celles de la sauvegarde.", "Choisir le fichier", { restore = false }) { load.launch(arrayOf("*/*")) }
}

private val ThemeMode.label get() = when (this) { ThemeMode.SYSTEM -> "Comme le téléphone"; ThemeMode.LIGHT -> "Clair"; ThemeMode.DARK -> "Sombre" }

@Composable
private fun Tile(icon: ImageVector, name: String, text: String, bg: Color, fg: Color, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(bg).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 13.dp).testTag("zone-$name"),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) { Icon(icon, null, Modifier.size(24.dp), fg); Column { Text(name, color = fg, fontWeight = FontWeight.SemiBold); Text(text, color = fg, fontSize = 13.sp, lineHeight = 17.sp) } }

@Composable
fun Setting(name: String, value: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 54.dp).padding(vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), color = p.ink); Text(value, Modifier.widthIn(max = 190.dp), color = p.sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Icon(Ic.Right, null, Modifier.size(16.dp), p.sub)
    }
}

@Composable
private fun Tints(name: String, list: List<Tint>, index: Int, onPick: (Int) -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
        Text(name, color = p.ink)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            list.forEachIndexed { i, t ->
                val c = if (p.dark) t.dark else t.light
                val k by animateFloatAsState(if (i == index) 1f else .8f, spring(.45f, 500f), label = "teinte")
                Box(Modifier.size(48.dp).graphicsLayer { scaleX = k; scaleY = k }.clip(RoundedCornerShape(17.dp)).background(c).clickable { onPick(i) }.semantics { contentDescription = t.name; selected = i == index }, Alignment.Center) {
                    if (i == index) Icon(Ic.Done, null, Modifier.size(22.dp), onColor(c))
                }
            }
        }
    }
}

@Composable
fun Archived(vm: AppVm, d: AppData) {
    val p = LocalPalette.current
    val list = d.conversations.filter { it.archived }
    Column(Modifier.fillMaxSize().background(p.zone).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Header("Conversations archivées", vm::back)
        if (list.isEmpty()) Hint("Aucune conversation archivée.", p.sub)
        LazyColumn { items(list, { it.id }) { c ->
            Row(Modifier.animateItem().fillMaxWidth().clickable { vm.open(c.id) }.padding(start = 20.dp, end = 12.dp).heightIn(min = 64.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Avatar(c); Text(c.title, Modifier.weight(1f), color = p.ink, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Chip("Désarchiver", false) { vm.up { Ops.archive(it, c.id, false) } }
            }
        } }
    }
}

@Composable
fun Search(vm: AppVm, d: AppData) {
    val p = LocalPalette.current
    var q by rememberSaveable { mutableStateOf("") }
    val found = remember(q, d.messages) { Ops.search(d, q) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxSize().background(p.zone).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Header("Rechercher", vm::back)
        Field(q, { q = it }, "Un mot, un nom de fichier", Modifier.padding(horizontal = 16.dp).focusRequester(focus).testTag("recherche"))
        if (q.isNotBlank() && found.isEmpty()) Hint("Rien ne correspond à «\u00a0${q.trim()}\u00a0».", p.sub)
        LazyColumn(contentPadding = PaddingValues(vertical = 10.dp)) { items(found, { it.id }) { m ->
            val c = d.conv(m.conv)
            Row(Modifier.animateItem().fillMaxWidth().clickable { vm.open(m.conv, msg = m.id) }.padding(horizontal = 16.dp, vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                if (c != null) Avatar(c)
                Column(Modifier.weight(1f)) {
                    Text(Ops.preview(m), color = p.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${c?.title.orEmpty()}, ${When.day(When.local(m.at).toLocalDate(), LocalDate.now()).replaceFirstChar { it.lowercase() }}", color = p.sub, fontSize = 13.sp)
                }
            }
        } }
    }
}

/** Photo en plein écran : pincer pour zoomer, toucher pour fermer. */
@Composable
fun Viewer(vm: AppVm, a: Attachment) {
    val ctx = LocalContext.current
    androidx.compose.ui.window.Dialog({ vm.viewer = null }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val b = rememberBitmap(vm, a.file, 2400)
        var zoom by remember { mutableFloatStateOf(1f) }
        var pan by remember { mutableStateOf(Offset.Zero) }
        val show = remember { Animatable(.9f) }
        LaunchedEffect(Unit) { show.animateTo(1f, spring(.7f, 400f)) }
        Box(Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (zoom > 1f) { zoom = 1f; pan = Offset.Zero } else zoom = 2.5f }, onTap = { vm.viewer = null }) }
            .pointerInput(Unit) { detectTransformGestures { _, dp, dz, _ ->
                zoom = (zoom * dz).coerceIn(1f, 6f)
                val mx = size.width * (zoom - 1) / 2; val my = size.height * (zoom - 1) / 2
                pan = Offset((pan.x + dp.x).coerceIn(-mx, mx), (pan.y + dp.y).coerceIn(-my, my))
            } }) {
            if (b != null) Image(b.asImageBitmap(), a.name.ifEmpty { "Photo" }, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom * show.value; scaleY = scaleX; translationX = pan.x; translationY = pan.y }, contentScale = ContentScale.Fit)
            Row(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(8.dp)) {
                IconBtn(Ic.Send, "Ouvrir dans une autre appli", tint = Color.White, bg = Color(0x66000000)) { vm.media.open(ctx, a) }
                Spacer(Modifier.width(8.dp))
                IconBtn(Ic.Close, "Fermer", tint = Color.White, bg = Color(0x66000000)) { vm.viewer = null }
            }
        }
    }
}
