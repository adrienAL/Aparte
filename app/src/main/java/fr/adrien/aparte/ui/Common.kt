@file:OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)

package fr.adrien.aparte.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.adrien.aparte.data.Media
import fr.adrien.aparte.logic.Conversation
import fr.adrien.aparte.logic.Message

val LocalShared = compositionLocalOf<SharedTransitionScope?> { null }
val LocalVisibility = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Une zone garde son identité d'un écran à l'autre : elle se transforme au lieu de disparaître. */
@Composable
fun Modifier.shared(key: String, radius: Dp = 28.dp): Modifier {
    val s = LocalShared.current ?: return this
    val v = LocalVisibility.current ?: return this
    if (key.isEmpty()) return this
    return with(s) {
        this@shared.sharedBounds(
            rememberSharedContentState(key), v,
            boundsTransform = { _, _ -> spring(dampingRatio = .86f, stiffness = 420f) },
            clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(radius)),
        )
    }
}

@Composable
fun IconBtn(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = LocalPalette.current.ink, bg: Color = Color.Transparent, size: Dp = 44.dp, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val k by animateFloatAsState(if (pressed) .86f else 1f, spring(Spring.DampingRatioMediumBouncy, 700f), label = "appui")
    Box(
        modifier.size(size).graphicsLayer { scaleX = k; scaleY = k }.clip(CircleShape).background(bg)
            .clickable(src, ripple(), role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(22.dp), tint) }
}

@Composable
fun Avatar(c: Conversation, size: Dp = 38.dp) {
    val (bg, fg) = AVATARS[c.color.mod(AVATARS.size)]
    Box(Modifier.size(size).clip(RoundedCornerShape(size * .36f)).background(bg), contentAlignment = Alignment.Center) {
        Text(c.title.take(1).uppercase(), color = fg, fontWeight = FontWeight.SemiBold, fontSize = with(LocalDensity.current) { (size * .4f).toSp() })
    }
}

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, strong: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current
    val fg = if (strong) p.onAction else p.ink
    Row(
        modifier.clip(CircleShape).background(if (strong) p.action else p.field).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp).padding(horizontal = 22.dp, vertical = 12.dp),
        Arrangement.Center, Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp), fg); Spacer(Modifier.width(8.dp)) }
        Text(text, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, textAlign = TextAlign.Center)
    }
}

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val bg by animateColorAsState(if (on) p.action else p.field, label = "puce")
    val fg by animateColorAsState(if (on) p.onAction else p.ink, label = "puce")
    Box(
        Modifier.clip(CircleShape).background(bg).clickable(role = Role.Button, onClick = onClick).semantics { selected = on }
            .heightIn(min = 44.dp).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = fg, fontWeight = FontWeight.Medium, maxLines = 1) }
}

@Composable
fun Sheet(onClose: () -> Unit, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    ModalBottomSheet(
        onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.zone, contentColor = p.ink,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
    ) {
        AppText { Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            if (title != null) Text(title, style = title(22), modifier = Modifier.padding(bottom = 10.dp))
            content()
        } }
    }
}

@Composable
fun MenuRow(icon: ImageVector, text: String, tint: Color = LocalPalette.current.ink, trailing: @Composable (() -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 6.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint)
        Text(text, Modifier.weight(1f), color = tint)
        trailing?.invoke()
    }
}

@Composable
fun Confirm(title: String, text: String, action: String, onClose: () -> Unit, onOk: () -> Unit) {
    val p = LocalPalette.current
    AlertDialog(
        onClose, containerColor = p.zone, titleContentColor = p.ink, textContentColor = p.sub, title = { AppText { Text(title) } }, text = { AppText { Text(text) } },
        confirmButton = { AppText { TextButton({ onClose(); onOk() }, Modifier.testTag("confirmer")) { Text(action, color = p.danger) } } },
        dismissButton = { AppText { TextButton(onClose) { Text("Annuler", color = p.ink) } } },
    )
}

/** Création ou modification d'une conversation : titre et couleur. */
@Composable
fun ConversationDialog(start: Conversation?, onClose: () -> Unit, onOk: (String, Int) -> Unit) {
    val p = LocalPalette.current
    var name by rememberSaveable { mutableStateOf(start?.title.orEmpty()) }
    var color by rememberSaveable { mutableStateOf(start?.color ?: (System.currentTimeMillis() % AVATARS.size).toInt()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val ok = { if (name.isNotBlank()) { onOk(name, color); onClose() } }
    AlertDialog(
        onClose, containerColor = p.zone, titleContentColor = p.ink,
        title = { AppText { Text(if (start == null) "Nouvelle conversation" else "Modifier la conversation") } },
        text = {
            AppText { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Field(name, { name = it }, "Titre", Modifier.focusRequester(focus).testTag("titre"), ok)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AVATARS.chunked(4).forEachIndexed { r, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEachIndexed { i, (bg, fg) ->
                                val n = r * 4 + i
                                Box(
                                    Modifier.size(48.dp).clip(RoundedCornerShape(17.dp)).background(bg).clickable { color = n }
                                        .semantics { selected = n == color; contentDescription = "Couleur ${n + 1}" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (n == color) Text(name.trim().take(1).uppercase().ifEmpty { "A" }, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
                                }
                            }
                        }
                    }
                }
            } }
        },
        confirmButton = { AppText { TextButton(ok, Modifier.testTag("valider")) { Text(if (start == null) "Créer" else "Enregistrer", color = if (name.isBlank()) p.sub else p.ink) } } },
        dismissButton = { AppText { TextButton(onClose) { Text("Annuler", color = p.sub) } } },
    )
}

@Composable
fun Field(value: String, onValue: (String) -> Unit, hint: String, modifier: Modifier = Modifier, onDone: () -> Unit = {},
    keyboard: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
) {
    val p = LocalPalette.current
    BasicTextField(
        value, onValue, modifier.fillMaxWidth(), singleLine = true, textStyle = androidx.compose.material3.MaterialTheme.typography.bodyLarge.copy(color = p.ink, fontSize = 16.sp),
        cursorBrush = SolidColor(p.ink), keyboardOptions = keyboard,
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        decorationBox = { inner ->
            Box(Modifier.clip(RoundedCornerShape(18.dp)).background(p.field).padding(horizontal = 16.dp, vertical = 14.dp)) {
                if (value.isEmpty()) Text(hint, color = p.sub, fontSize = 16.sp)
                inner()
            }
        },
    )
}

@Composable
fun Header(title: String, onBack: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        IconBtn(Ic.Back, "Retour", onClick = onBack)
        Text(title, Modifier.weight(1f), style = title(22), maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}

fun copyMessages(ctx: Context, media: Media, list: List<Message>) {
    val text = list.map { it.text }.filter { it.isNotEmpty() }.joinToString("\n")
    val clip = if (text.isNotEmpty()) ClipData.newPlainText("Aparté", text) else {
        val a = list.firstNotNullOfOrNull { it.attachments.firstOrNull() } ?: return
        ClipData.newUri(ctx.contentResolver, a.name, media.uri(media.file(a.file)))
    }
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}
