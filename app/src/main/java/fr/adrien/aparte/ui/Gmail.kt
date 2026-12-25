@file:OptIn(ExperimentalMaterial3Api::class)

package fr.adrien.aparte.ui

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType

private const val SECURITY = "https://myaccount.google.com/security"
private const val APP_CODES = "https://myaccount.google.com/apppasswords"

sealed interface LinkState {
    data object Idle : LinkState
    data object Sending : LinkState
    data class Ok(val to: String) : LinkState
    data class Failed(val text: String, val fields: Boolean) : LinkState
}

/** Guide pas à pas pour relier Gmail. L'étape est mémorisée pendant les passages sur les pages Google. */
@Composable
fun GmailGuide(vm: AppVm) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val account = vm.mailer.account
    var step by rememberSaveable { mutableIntStateOf(account.step.coerceIn(0, 3)) }
    var address by rememberSaveable { mutableStateOf(account.address.orEmpty()) }
    // Le code n'est volontairement pas enregistré dans l'état de l'écran.
    var code by remember { mutableStateOf("") }
    var checked by remember { mutableStateOf(false) }
    val go = { n: Int -> step = n; account.step = if (n in 1..3) n else 0 }
    val prev = { if (step == 0 || vm.link is LinkState.Ok) { account.step = 0; vm.back() } else if (vm.link != LinkState.Sending) { vm.link = LinkState.Idle; go(step - 1) } }
    BackHandler(onBack = prev)
    fun web(url: String) = try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: ActivityNotFoundException) { vm.toast("Aucun navigateur trouvé. Ouvre cette adresse : $url") }
    val mailOk = Mail.validAddress(address.trim())
    val codeOk = Mail.appCode(code) != null
    val keys = LocalFocusManager.current
    val submit = { checked = true; if (mailOk && codeOk) { keys.clearFocus(); go(4); vm.tryLink(address.trim(), Mail.appCode(code)!!) } }

    Column(Modifier.fillMaxSize().background(p.zone).windowInsetsPadding(WindowInsets.safeDrawing).testTag("guide")) {
        Header("Relier Gmail", prev)
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).semantics { contentDescription = "Étape ${step + 1} sur 5" }, Arrangement.spacedBy(6.dp)) {
            repeat(5) { i ->
                val k by animateFloatAsState(if (i <= step) 1f else 0f, spring(.8f, 300f), label = "étape")
                Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(p.field)) { Box(Modifier.fillMaxHeight().fillMaxWidth(k.coerceIn(0f, 1f)).background(p.action, CircleShape)) }
            }
        }
        AnimatedContent(
            step, Modifier.weight(1f), transitionSpec = {
                val d = if (targetState > initialState) 1 else -1
                (slideInHorizontally(spring(.85f, 380f)) { d * it / 3 } + fadeIn()).togetherWith(slideOutHorizontally(tween(180)) { -d * it / 4 } + fadeOut(tween(140)))
            }, label = "guide",
        ) { n ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 22.dp), Arrangement.spacedBy(14.dp)) {
                when (n) {
                    0 -> {
                        Big("Tes rappels dans ta boîte mail")
                        Para("À l'heure prévue, Aparté t'envoie le message depuis ton propre compte Gmail, avec ses photos, vocaux et fichiers.")
                        Point(Ic.Key, "Un code réservé à Aparté", "Google te donne un code de 16 lettres. Ton mot de passe habituel ne sert jamais ici.")
                        Point(Ic.Lock, "Gardé chiffré sur ce téléphone", "Ce code donne accès à ta boîte. Aparté l'utilise seulement pour envoyer, et il n'est jamais mis dans une sauvegarde.")
                        Point(Ic.Close, "Révocable quand tu veux", "Supprime-le chez Google et l'accès s'arrête. Si tu changes ton mot de passe Google, il faudra créer un nouveau code.")
                    }
                    1 -> {
                        Big("Active la validation en deux étapes")
                        Para("Google ne propose les codes d'application qu'avec cette protection.")
                        Num(1, "Ouvre la page Sécurité de ton compte Google. Si tu as plusieurs comptes, vérifie que c'est le bon.")
                        Num(2, "Touche «\u00a0Validation en deux étapes\u00a0».")
                        Num(3, "Si elle est désactivée, suis les instructions de Google. Si elle est déjà active, il n'y a rien à faire.")
                        BigButton("Ouvrir la page Google", Modifier.fillMaxWidth(), strong = false) { web(SECURITY) }
                    }
                    2 -> {
                        Big("Crée le code pour Aparté")
                        Num(1, "Ouvre la page des mots de passe d'application.")
                        Num(2, "Comme nom d'application, écris «\u00a0Aparté\u00a0», puis touche «\u00a0Créer\u00a0».")
                        Num(3, "Google affiche 16 lettres, comme ci-dessous. Copie-les : elles ne seront plus montrées ensuite.")
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.pinnedZone).padding(vertical = 16.dp).clearAndSetSemantics { contentDescription = "Exemple de code : quatre groupes de quatre lettres" }, Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                            listOf("abcd", "efgh", "ijkl", "mnop").forEach { Text(it, style = title(18), color = p.pinnedInk) }
                        }
                        BigButton("Ouvrir la page des codes", Modifier.fillMaxWidth(), strong = false) { web(APP_CODES) }
                        var help by rememberSaveable { mutableStateOf(false) }
                        MenuRow(if (help) Ic.Down else Ic.Right, "La page n'est pas disponible ?") { help = !help }
                        AnimatedVisibility(help) { Para("Vérifie d'abord que la validation en deux étapes est active. Certains comptes ne permettent pas ces codes : compte d'entreprise bloqué par son administrateur, Protection avancée, ou validation uniquement par clé de sécurité.") }
                    }
                    3 -> {
                        Big("Colle le code ici")
                        Label("Ton adresse Gmail")
                        Field(address, { address = it }, "prenom@gmail.com", Modifier.testTag("adresse"), keyboard = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false, imeAction = ImeAction.Next))
                        if (checked && !mailOk) Wrong("Cette adresse n'est pas complète.")
                        Label("Le code de 16 lettres")
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                            Field(code, { code = it }, "abcd efgh ijkl mnop", Modifier.weight(1f).testTag("code"), submit, KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done))
                            BigButton("Coller", strong = false) {
                                val t = ctx.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
                                if (t.isNullOrBlank()) vm.toast("Rien à coller") else code = t.trim().take(40)
                            }
                        }
                        if (codeOk) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Ic.Done, null, Modifier.size(18.dp), p.ink); Text("16 lettres, c'est bon", color = p.ink, fontSize = 14.sp) }
                        else if (checked) Wrong("Ce n'est pas un code d'application : il contient exactement 16 lettres. N'écris pas ton mot de passe Google habituel.")
                    }
                    else -> LinkResult(vm.link)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 16.dp), Arrangement.spacedBy(10.dp)) {
            val l = vm.link
            when (step) {
                0 -> BigButton("Commencer", Modifier.fillMaxWidth().testTag("suite")) { go(1) }
                1 -> BigButton("C'est activé, continuer", Modifier.fillMaxWidth().testTag("suite")) { go(2) }
                2 -> BigButton("J'ai copié le code", Modifier.fillMaxWidth().testTag("suite")) { go(3) }
                3 -> BigButton("Relier et m'envoyer un test", Modifier.fillMaxWidth().testTag("suite"), onClick = submit)
                else -> when (l) {
                    is LinkState.Ok -> BigButton("Terminé", Modifier.fillMaxWidth().testTag("suite")) { account.step = 0; vm.back() }
                    is LinkState.Failed -> {
                        BigButton("Corriger mes informations", Modifier.fillMaxWidth(), strong = l.fields) { vm.link = LinkState.Idle; go(3) }
                        BigButton("Réessayer", Modifier.fillMaxWidth(), strong = !l.fields) { submit() }
                    }
                    else -> {}
                }
            }
        }
    }
    LaunchedEffect(vm.link) { if (vm.link is LinkState.Ok) { clearClipboard(ctx, code); code = "" } }
}

/** Le code ne doit pas traîner dans le presse-papiers une fois enregistré. */
private fun clearClipboard(ctx: Context, code: String) {
    runCatching {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() ?: return
        if (code.isNotBlank() && Mail.appCode(t) == Mail.appCode(code)) cm.clearPrimaryClip()
    }
}

@Composable
private fun LinkResult(l: LinkState) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(top = 28.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
        val ok by animateFloatAsState(if (l is LinkState.Ok) 1f else 0f, spring(.6f, 160f), label = "relié")
        Box(Modifier.size(96.dp), Alignment.Center) {
            if (l is LinkState.Sending || l is LinkState.Idle) CircularProgressIndicator(Modifier.size(72.dp), p.action, 6.dp, p.field)
            else Canvas(Modifier.fillMaxSize()) {
                val c = if (l is LinkState.Ok) p.action else p.danger
                drawCircle(c, size.minDimension / 2 * if (l is LinkState.Ok) .7f + .3f * ok else 1f)
                val u = size.width / 24f; val st = Stroke(2.2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
                if (l is LinkState.Ok) {
                    val path = Path().apply { moveTo(7f * u, 12.5f * u); lineTo(10.6f * u, 16f * u); lineTo(17f * u, 8.6f * u) }
                    val m = PathMeasure().apply { setPath(path, false) }
                    val out = Path(); m.getSegment(0f, m.length * ok.coerceIn(0f, 1f), out); drawPath(out, p.onAction, style = st)
                } else { drawLine(p.zone, Offset(12f * u, 6.5f * u), Offset(12f * u, 13f * u), st.width, StrokeCap.Round); drawCircle(p.zone, 1.3f * u, Offset(12f * u, 17f * u)) }
            }
        }
        val (head, text) = when (l) {
            is LinkState.Ok -> "Ton compte est relié" to "Gmail a accepté l'e-mail de test envoyé à ${l.to}. Vérifie qu'il est bien arrivé, au besoin dans les spams ou les messages envoyés."
            is LinkState.Failed -> "Ça n'a pas marché" to l.text
            else -> "Envoi du test…" to "Aparté se connecte à Gmail."
        }
        Text(head, style = title(24), color = p.ink, textAlign = TextAlign.Center)
        Text(text, color = p.sub, fontSize = 16.sp, lineHeight = 23.sp, textAlign = TextAlign.Center)
    }
}

@Composable private fun Big(t: String) = Text(t, style = title(26), color = LocalPalette.current.ink)
@Composable private fun Para(t: String) = Text(t, color = LocalPalette.current.sub, fontSize = 16.sp, lineHeight = 23.sp)
@Composable private fun Label(t: String) = Text(t, color = LocalPalette.current.ink, fontWeight = FontWeight.SemiBold)
@Composable private fun Wrong(t: String) = Text(t, color = LocalPalette.current.danger, fontSize = 14.sp, lineHeight = 19.sp)

@Composable
private fun Num(n: Int, t: String) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Box(Modifier.defaultMinSize(30.dp, 30.dp).clip(CircleShape).background(p.field), Alignment.Center) { Text("$n", color = p.ink, fontWeight = FontWeight.SemiBold) }
        Text(t, Modifier.weight(1f).padding(top = 4.dp), color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
    }
}

@Composable
private fun Point(icon: ImageVector, head: String, t: String) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, Modifier.padding(top = 2.dp).size(22.dp), p.ink)
        Column(Modifier.weight(1f)) { Text(head, color = p.ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp); Text(t, color = p.sub, lineHeight = 20.sp) }
    }
}

/** Réglages e-mail : compte, choix par défaut, destinataire. */
@Composable
fun MailSettings(vm: AppVm, d: AppData) {
    val p = LocalPalette.current
    val a = vm.mailer.account
    var menu by remember { mutableStateOf(false) }
    var to by remember { mutableStateOf(false) }
    var off by remember { mutableStateOf(false) }
    if (!a.linked) { Setting("Rappels par e-mail", "Relier Gmail") { vm.openGuide() }; return }
    Row(Modifier.fillMaxWidth().clickable { vm.up { it.copy(settings = it.settings.copy(email = !it.settings.email)) } }.heightIn(min = 54.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text("M'envoyer aussi un e-mail", Modifier.weight(1f), color = p.ink); Toggle(d.settings.email)
    }
    Setting("Envoyer à", a.recipient.orEmpty()) { to = true }
    Setting("Compte Gmail", a.address.orEmpty()) { menu = true }
    if (menu) Sheet({ menu = false }, "Compte Gmail") {
        Text(a.address.orEmpty(), color = p.sub)
        MenuRow(Ic.Mail, "M'envoyer un e-mail de test") { menu = false; vm.retest() }
        MenuRow(Ic.Key, "Revoir le guide ou changer de code") { menu = false; vm.openGuide() }
        MenuRow(Ic.Close, "Délier ce compte", p.danger) { menu = false; off = true }
    }
    if (off) Confirm("Délier ton compte Gmail ?", "Le code est effacé de ce téléphone et les rappels ne partiront plus par e-mail. Pense aussi à le supprimer chez Google.", "Délier", { off = false }) { vm.unlink() }
    if (to) {
        var v by remember { mutableStateOf(a.recipient.orEmpty()) }
        val ok = Mail.validAddress(v.trim())
        val save = { if (ok) { a.sendTo(v.trim()); to = false } }
        AlertDialog(
            { to = false }, containerColor = p.zone, titleContentColor = p.ink, title = { AppText { Text("Envoyer les rappels à") } },
            text = { AppText { Field(v, { v = it }, "adresse@exemple.fr", onDone = save, keyboard = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done)) } },
            confirmButton = { AppText { TextButton(save) { Text("Enregistrer", color = if (ok) p.ink else p.sub) } } },
            dismissButton = { AppText { TextButton({ to = false }) { Text("Annuler", color = p.sub) } } },
        )
    }
}

val SCALES = listOf(.85f to "Petite", 1f to "Normale", 1.15f to "Grande", 1.3f to "Plus grande", 1.5f to "Très grande")
private fun nearest(v: Float) = SCALES.indices.minBy { kotlin.math.abs(SCALES[it].first - v) }
fun scaleLabel(s: Settings) = SCALES[nearest(s.appScale)].second.let { if (nearest(s.appScale) == nearest(s.messageScale)) it else "Personnalisée" }

/** Deux tailles indépendantes. L'aperçu suit le doigt, le réglage s'applique au lâcher. */
@Composable
fun TextSizes(vm: AppVm, d: AppData, onClose: () -> Unit) {
    val p = LocalPalette.current
    val s = d.settings
    var app by remember { mutableIntStateOf(nearest(s.appScale)) }
    var msg by remember { mutableIntStateOf(nearest(s.messageScale)) }
    Sheet(onClose, "Taille du texte") {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
            Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(24.dp)).background(p.field).padding(14.dp), Alignment.Center) {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    Scaled(SCALES[app].first) { Text("Courses", style = title(19), color = p.ink, maxLines = 1) }
                    Scaled(SCALES[msg].first) {
                        Box(Modifier.align(Alignment.End).clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)).background(p.message).padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text("Citrons, piles, papier cadeau", color = onColor(p.message), maxLines = 2)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Size("Appli", "Titres, listes et menus", app, "taille-appli", { app = it }) { vm.up { it.copy(settings = it.settings.copy(appScale = SCALES[app].first)) } }
            Size("Messages", "Bulles et zone d'écriture", msg, "taille-messages", { msg = it }) { vm.up { it.copy(settings = it.settings.copy(messageScale = SCALES[msg].first)) } }
        }
    }
}

@Composable
private fun Size(name: String, what: String, index: Int, tag: String, onMove: (Int) -> Unit, onDone: () -> Unit) {
    val p = LocalPalette.current
    val haptic = LocalHapticFeedback.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(name, color = p.ink, fontWeight = FontWeight.SemiBold); Text(what, color = p.sub, fontSize = 13.sp) }
        Text(SCALES[index].second, color = p.ink)
    }
    Slider(
        index.toFloat(), { v -> val i = (v + .5f).toInt().coerceIn(SCALES.indices); if (i != index) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onMove(i) } },
        Modifier.semantics { contentDescription = "Taille : $name"; stateDescription = SCALES[index].second }.testTag(tag), onValueChangeFinished = onDone,
        valueRange = 0f..SCALES.lastIndex.toFloat(), steps = SCALES.size - 2,
        colors = SliderDefaults.colors(thumbColor = p.action, activeTrackColor = p.action, inactiveTrackColor = p.field, activeTickColor = p.onAction, inactiveTickColor = p.sub),
    )
}
