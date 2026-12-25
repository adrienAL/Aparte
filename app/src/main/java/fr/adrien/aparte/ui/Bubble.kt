package fr.adrien.aparte.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.adrien.aparte.logic.AppData
import fr.adrien.aparte.logic.AttKind
import fr.adrien.aparte.logic.Attachment
import fr.adrien.aparte.logic.Message
import fr.adrien.aparte.logic.Ops
import fr.adrien.aparte.logic.Swipe
import fr.adrien.aparte.logic.When
import fr.adrien.aparte.logic.duration
import fr.adrien.aparte.logic.links
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

import kotlin.math.sin

val Swipe.label get() = when (this) {
    Swipe.NONE -> "Rien"; Swipe.REPLY -> "Répondre"; Swipe.PIN -> "Épingler"; Swipe.TODO -> "À faire"; Swipe.SIDE -> "Changer de côté"
    Swipe.REMIND -> "Rappel"; Swipe.COPY -> "Copier"; Swipe.DELETE -> "Supprimer"
}
val Swipe.icon get() = when (this) {
    Swipe.NONE -> Ic.Close; Swipe.REPLY -> Ic.Reply; Swipe.PIN -> Ic.Pin; Swipe.TODO -> Ic.Todo; Swipe.SIDE -> Ic.Swap
    Swipe.REMIND -> Ic.Bell; Swipe.COPY -> Ic.Copy; Swipe.DELETE -> Ic.Trash
}

/** Une ligne de conversation : glissement, sélection, bulle. [pinnedZone] : affichée dans une zone Épinglés. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageRow(vm: AppVm, d: AppData, m: Message, pinnedZone: Boolean, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val selConv = if (pinnedZone) null else m.conv
    val sel = vm.selection?.takeIf { it.conv == selConv && (pinnedZone || it.conv != null) }
    val selected = sel != null && m.id in sel.ids
    var details by remember(m.id) { mutableStateOf(false) }

    val flash = remember(m.id) { Animatable(0f) }
    val focused = !pinnedZone && vm.focus == m.id
    LaunchedEffect(focused) { if (focused) { flash.snapTo(1f); flash.animateTo(0f, tween(1800, 500)); if (vm.focus == m.id) vm.focus = null } }
    val hl by animateColorAsState(if (selected) p.select else p.select.copy(alpha = 0f), label = "sélection")

    // Arrivée d'un nouveau message : il jaillit de la zone d'écriture.
    val arrive = remember(m.id) { Animatable(if (!pinnedZone && m.id >= vm.freshFrom && System.currentTimeMillis() - m.createdAt < 1500) 0f else 1f) }
    LaunchedEffect(m.id) { if (arrive.value < 1f) arrive.animateTo(1f, spring(.68f, 380f)) }

    val drag = remember(m.id) { Animatable(0f) }
    val limit = with(density) { 64.dp.toPx() }
    val s = d.settings
    var armed by remember(m.id) { mutableStateOf(false) }
    val copy: (Set<Long>) -> Unit = { ids -> copyMessages(ctx, vm.media, d.messages.filter { it.id in ids }) }

    Box(
        modifier.fillMaxWidth().background(hl).background(p.select.copy(alpha = flash.value * .8f)).testTag("msg-${m.id}")
            .draggable(
                rememberDraggableState { dx ->
                    val a = if (drag.value + dx > 0) s.swipeRight else s.swipeLeft
                    val t = if (a == Swipe.NONE) 0f else drag.value + dx * (1f - (abs(drag.value) / (limit * 2.2f)).coerceIn(0f, .9f))
                    scope.launch { drag.snapTo(t) }
                    val now = abs(t) > limit
                    if (now != armed) { armed = now; if (now) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                },
                Orientation.Horizontal, enabled = sel == null,
                onDragStopped = {
                    val a = if (drag.value > 0) s.swipeRight else s.swipeLeft
                    if (armed) vm.swipe(a, m.conv, m.id, copy, pinnedZone)
                    armed = false
                    drag.animateTo(0f, spring(.62f, 500f))
                },
            )
            .combinedClickable(
                interactionSource = null, indication = null,
                onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.toggleSelect(selConv, m.id) },
                onClick = { if (sel != null) vm.toggleSelect(selConv, m.id) else if (pinnedZone) vm.open(m.conv, msg = m.id) else details = !details },
            )
            .padding(horizontal = 14.dp, vertical = 3.dp),
    ) {
        if (drag.value != 0f) {
            val right = drag.value > 0
            val a = if (right) s.swipeRight else s.swipeLeft
            val k = (abs(drag.value) / limit).coerceIn(0f, 1f)
            val pop by animateFloatAsState(if (armed) 1.15f else .8f, spring(.45f, 600f), label = "glisse")
            Box(
                Modifier.align(if (right) Alignment.CenterStart else Alignment.CenterEnd).size(38.dp).graphicsLayer { alpha = k; scaleX = k * pop; scaleY = k * pop }
                    .clip(CircleShape).background(if (armed) p.action else p.field),
                contentAlignment = Alignment.Center,
            ) { Icon(if (a == Swipe.PIN && m.pinned) Ic.Unpin else a.icon, null, Modifier.size(20.dp), if (armed) p.onAction else p.ink) }
        }
        val bias by animateFloatAsState(if (m.left) -1f else 1f, spring(.75f, 300f), label = "côté")
        Column(
            Modifier.align(BiasAlignment(bias, 0f)).offset { IntOffset(drag.value.roundToInt(), 0) }.graphicsLayer {
                val a = arrive.value
                alpha = (a * 1.6f).coerceIn(0f, 1f); scaleX = .55f + .45f * a; scaleY = scaleX
                translationY = (1f - a) * 46.dp.toPx(); transformOrigin = TransformOrigin(1f, 1f)
            },
            horizontalAlignment = if (m.left) Alignment.Start else Alignment.End,
        ) {
            MessageText { Bubble(vm, d, m, pinnedZone, selecting = sel != null) }
            AnimatedVisibility(details && !pinnedZone, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                val t = When.local(m.at)
                Text(
                    When.short(t, LocalDateTime.now()).let { if (':' in it) it else "$it, ${When.time(t)}" } + if (m.edited) ", modifié" else "",
                    Modifier.padding(horizontal = 8.dp, vertical = 2.dp), color = p.sub, fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun Bubble(vm: AppVm, d: AppData, m: Message, pinnedZone: Boolean, selecting: Boolean) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val base = when { m.pinned && !(pinnedZone && m.left) -> p.pinned; m.pinned -> p.faded(p.pinned); m.left -> p.leftBubble; else -> p.message }
    val target = if (m.todo && m.done) (if (m.left && !m.pinned) p.field else p.faded(base)) else base
    val bg by animateColorAsState(target, tween(380), label = "bulle")
    val fg = onColor(bg)
    val maxW = (LocalConfiguration.current.screenWidthDp.dp - 40.dp) * .8f
    val rl by animateFloatAsState(if (m.left) 6f else 20f, label = "coin")
    val rr by animateFloatAsState(if (m.left) 20f else 6f, label = "coin")
    val strike by animateFloatAsState(if (m.todo && m.done) 1f else 0f, tween(420, easing = FastOutSlowInEasing), label = "barré")

    Row(
        Modifier.widthIn(max = maxW).clip(RoundedCornerShape(20.dp, 20.dp, rr.dp, rl.dp)).background(bg).padding(horizontal = 14.dp, vertical = 10.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        if (m.todo) Check(m.done, fg, "Tâche ${Ops.preview(m)}") {
            haptic.performHapticFeedback(if (m.done) HapticFeedbackType.TextHandleMove else HapticFeedbackType.LongPress)
            vm.up { Ops.toggleDone(it, m.id) }
        }
        val icon = if (m.pinned && !pinnedZone && !m.todo) Ic.Pin else null
        if (icon != null) {
            val drop = remember { Animatable(0f) }
            LaunchedEffect(Unit) { drop.animateTo(1f, spring(.42f, 420f)) }
            Icon(icon, "Épinglé", Modifier.size(18.dp).graphicsLayer { translationY = (drop.value - 1f) * 10.dp.toPx(); rotationZ = (1f - drop.value) * 40f; alpha = drop.value.coerceIn(0f, 1f) }, fg)
        }
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (m.replyTo != null) {
                val q = d.message(m.replyTo)
                Column(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(fg.copy(alpha = .13f))
                        .clickable(enabled = !selecting && q != null) { q?.let { vm.open(it.conv, msg = it.id) } }.padding(horizontal = 10.dp, vertical = 6.dp),
                ) { Text(q?.let { Ops.preview(it) } ?: "Message supprimé", color = fg, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            val images = m.attachments.filter { it.kind == AttKind.IMAGE }
            if (images.isNotEmpty()) Images(vm, images, selecting)
            m.attachments.filter { it.kind == AttKind.AUDIO }.forEach { Voice(vm, it, fg, selecting) }
            m.attachments.filter { it.kind == AttKind.FILE }.forEach { a ->
                Row(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(fg.copy(alpha = .13f)).clickable(enabled = !selecting) { vm.media.open(ctx, a) }.padding(10.dp),
                    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
                ) {
                    Icon(Ic.File, null, Modifier.size(22.dp), fg)
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(a.name.ifEmpty { "Fichier" }, color = fg, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(sizeText(a.size), color = fg, fontSize = 12.sp)
                    }
                }
            }
            if (m.text.isNotEmpty()) {
                var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
                val found = remember(m.text) { links(m.text) }
                val body = remember(m.text, selecting, fg) {
                    buildAnnotatedString {
                        var i = 0
                        for (l in found) {
                            append(m.text.substring(i, l.start))
                            val st = SpanStyle(textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Medium)
                            if (selecting) { pushStyle(st); append(m.text.substring(l.start, l.end)); pop() }
                            else withLink(LinkAnnotation.Url(l.url, TextLinkStyles(st))) { append(m.text.substring(l.start, l.end)) }
                            i = l.end
                        }
                        append(m.text.substring(i))
                    }
                }
                Text(
                    body, color = fg, onTextLayout = { layout = it },
                    modifier = Modifier.drawWithContent {
                        drawContent()
                        val t = layout
                        if (strike > 0f && t != null) {
                            // Le trait parcourt le texte ligne après ligne.
                            var left = strike * (0 until t.lineCount).sumOf { (t.getLineRight(it) - t.getLineLeft(it)).toDouble() }.toFloat()
                            for (l in 0 until t.lineCount) {
                                val w = t.getLineRight(l) - t.getLineLeft(l)
                                val x = t.getLineLeft(l)
                                val y = t.getLineTop(l) + (t.getLineBottom(l) - t.getLineTop(l)) * .54f
                                if (left > 0f) drawLine(fg, Offset(x, y), Offset(x + minOf(w, left), y), 1.6.dp.toPx(), StrokeCap.Round)
                                left -= w
                            }
                        }
                    },
                )
            }
            if (m.remindAt != null) Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Clock, null, Modifier.size(14.dp), fg)
                Text("Prévu " + When.sentence(When.local(m.remindAt), LocalDateTime.now()), color = fg, fontSize = 12.sp, lineHeight = 16.sp)
                if (m.email) Icon(Ic.Mail, "aussi par e-mail", Modifier.size(14.dp), fg)
            }
            if (m.mailFailed) Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Mail, null, Modifier.size(14.dp), fg); Text("E-mail non envoyé", color = fg, fontSize = 12.sp, lineHeight = 16.sp)
            }
            if (pinnedZone) d.conv(m.conv)?.let { Text(it.title, color = fg, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

fun sizeText(b: Long) = when { b >= 1_048_576 -> "${(b / 104857.6).roundToInt() / 10.0} Mo".replace('.', ','); b >= 1024 -> "${b / 1024} Ko"; else -> "$b octets" }

/** Case à cocher ronde : la coche se trace et quelques éclats partent quand c'est fait. */
@Composable
fun Check(done: Boolean, color: Color, label: String, onToggle: () -> Unit) {
    val k by animateFloatAsState(if (done) 1f else 0f, if (done) spring(.7f, 260f) else tween(160), label = "coche")
    val burst = remember { Animatable(1f) }
    var before by remember { mutableStateOf(done) }
    LaunchedEffect(done) { if (done && !before) { burst.snapTo(0f); burst.animateTo(1f, tween(620, easing = LinearOutSlowInEasing)) }; before = done }
    val accent = LocalPalette.current.accent
    Canvas(
        Modifier.size(24.dp).clickable(interactionSource = null, indication = null, role = Role.Checkbox, onClick = onToggle)
            .semantics { contentDescription = label + if (done) ", faite" else ", à faire" }.testTag("coche"),
    ) {
        val c = center; val r = size.minDimension * .42f
        val pop = 1f + sin(burst.value * PI.toFloat()) * .16f
        drawCircle(lerp(color.copy(alpha = 0f), color, k.coerceIn(0f, 1f)), r * pop * k.coerceIn(0f, 1f), c, alpha = .22f)
        drawCircle(color, r * pop, c, style = Stroke(2.dp.toPx()))
        if (k > 0f) {
            val u = size.width / 24f
            val path = Path().apply { moveTo(7.6f * u, 12.4f * u); lineTo(10.8f * u, 15.6f * u); lineTo(16.4f * u, 9f * u) }
            val pm = PathMeasure().apply { setPath(path, false) }
            val out = Path(); pm.getSegment(0f, pm.length * k.coerceIn(0f, 1f), out)
            drawPath(out, color, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (burst.value < 1f) for (i in 0 until 8) {
            val a = i * PI.toFloat() / 4 + .3f
            val dist = r * (1.2f + 1.5f * burst.value)
            drawCircle(if (i % 2 == 0) accent else color, (1f - burst.value) * 2.6.dp.toPx(), Offset(c.x + cos(a) * dist, c.y + sin(a) * dist))
        }
    }
}

@Composable
fun rememberBitmap(vm: AppVm, name: String, max: Int): Bitmap? {
    val b by produceState(vm.media.cached(name, max), name, max) { if (value == null) value = withContext(Dispatchers.IO) { vm.media.bitmap(name, max) } }
    return b
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun Images(vm: AppVm, list: List<Attachment>, selecting: Boolean) {
    val p = LocalPalette.current
    val one = list.size == 1
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp), maxItemsInEachRow = 2) {
        list.forEach { a ->
            val b = rememberBitmap(vm, a.file, 720)
            val ratio = (a.width.coerceAtLeast(1) / a.height.coerceAtLeast(1).toFloat()).coerceIn(.6f, 1.9f)
            val mod = if (one) Modifier.width(if (ratio < 1f) 180.dp else 230.dp).aspectRatio(ratio) else Modifier.size(112.dp)
            Box(mod.clip(RoundedCornerShape(14.dp)).background(p.field).clickable(enabled = !selecting) { vm.viewer = a }) {
                if (b != null) Image(b.asImageBitmap(), a.name.ifEmpty { "Photo" }, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}

@Composable
private fun Voice(vm: AppVm, a: Attachment, fg: Color, selecting: Boolean) {
    val pl = vm.player
    val mine = pl.current == a.file
    val prog = if (mine) pl.progress else 0f
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(fg.copy(alpha = .15f)).clickable(enabled = !selecting) { pl.toggle(a.file) }, contentAlignment = Alignment.Center) {
            Icon(if (mine && pl.playing) Ic.Pause else Ic.Play, if (mine && pl.playing) "Pause" else "Écouter la note vocale", Modifier.size(18.dp), fg)
        }
        Canvas(Modifier.width(132.dp).height(30.dp).pointerInput(mine, selecting) { if (mine && !selecting) detectTapGestures { pl.seek(a.file, (it.x / size.width).coerceIn(0f, 1f)) } }) {
            wave(a.levels, fg, prog)
        }
        Text(duration(if (mine) (a.durationMs * prog).toLong() else a.durationMs), color = fg, fontSize = 12.sp)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.wave(levels: List<Int>, c: Color, prog: Float) {
    if (levels.isEmpty()) return
    val step = size.width / levels.size
    levels.forEachIndexed { i, l ->
        val h = (size.height * l / 100f).coerceAtLeast(3.dp.toPx())
        val on = (i + .5f) / levels.size <= prog
        drawRoundRect(c.copy(alpha = if (prog == 0f || on) 1f else .4f), Offset(i * step, (size.height - h) / 2), Size(step * .6f, h), CornerRadius(step))
    }
}
