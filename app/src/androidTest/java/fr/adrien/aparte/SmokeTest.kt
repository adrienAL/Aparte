package fr.adrien.aparte

import android.app.NotificationManager
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.provider.MediaStore
import android.util.Log
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import fr.adrien.aparte.logic.*
import fr.adrien.aparte.ui.AppVm
import fr.adrien.aparte.ui.Incoming
import fr.adrien.aparte.ui.Route
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime

/** Parcours complet sur émulateur, avec captures d'écran. */
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    @get:Rule(order = 0) val perm: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.RECORD_AUDIO)
    @get:Rule(order = 1) val rule = createEmptyComposeRule()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app get() = inst.targetContext.applicationContext as AparteApp
    private val data get() = app.store.data.value

    @Before fun launch() {
        inst.targetContext.getSharedPreferences("brouillons", 0).edit().clear().commit()
        app.store.update { AppData() }
        app.mailer.account.unlink()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        rule.waitForIdle()
    }
    @After fun close() { scenario.close() }

    private fun vm(f: (AppVm) -> Unit) { scenario.onActivity { f(it.vm) }; rule.waitForIdle() }
    private fun up(f: (AppData) -> AppData) = vm { it.up(f) }
    private fun shot(name: String) { rule.waitForIdle(); Thread.sleep(350); shotNow(name) }
    private fun shotNow(name: String) {
        runCatching {
            val bmp = inst.uiAutomation.takeScreenshot()
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.png"); put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/factory-tests/aparte")
            }
            val cr = inst.targetContext.contentResolver
            cr.openOutputStream(cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.onFailure { Log.w("SmokeTest", "capture $name", it) }
    }
    private fun has(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun wait(what: String, ms: Long = 8000, f: () -> Boolean) { try { rule.waitUntil(ms) { f() } } catch (e: ComposeTimeoutException) { fail("Délai dépassé : $what") } }
    private fun write(t: String) = rule.onNodeWithTag("ecrire").performTextInput(t)

    /** Contenu de démonstration proche de la maquette. */
    private fun demo(): Triple<Long, Long, Long> {
        var a = 0L; var b = 0L; var c = 0L
        val now = System.currentTimeMillis(); val h = 3_600_000L
        up { d0 ->
            var d = Ops.newConversation(d0, "Idées", 2, now - 60 * h).let { c = it.second; it.first }
            d = Ops.newConversation(d, "Courses", 1, now - 50 * h).let { b = it.second; it.first }
            d = Ops.newConversation(d, "Maison", 0, now - 40 * h).let { a = it.second; it.first }
            fun say(conv: Long, t: String, ago: Long, todo: Boolean = false, reply: Long? = null, at: Long? = null): Long { d = Ops.send(d, conv, t, now - ago, todo = todo, replyTo = reply, remindAt = at); return d.nextId - 1 }
            val x = say(a, "Peinture du couloir : blanc ou vert ?", 26 * h)
            say(a, "Vert, mais seulement en bas", 25 * h, reply = x)
            say(a, "Le vert de la cuisine rend bien le soir", 25 * h - 1).let { d = Ops.flip(d, setOf(it)) }
            say(a, "Purger les radiateurs", 5000, true).let { d = Ops.toggleDone(d, it) }
            say(a, "Le code du portail change le 1er janvier", 4000).let { d = Ops.togglePin(d, setOf(it)) }
            say(a, "Commander le filtre de la hotte sur https://exemple.fr/filtres", 3000, true)
            say(a, "Appeler pour le chauffe-eau", 2000, at = When.millis(LocalDateTime.now().plusDays(1).withHour(9).withMinute(0)))
            say(b, "Prendre le grand sac", 9000).let { d = Ops.flip(d, setOf(it)) }
            say(b, "Café en grains", 8000, true).let { d = Ops.toggleDone(d, it) }; say(b, "Citrons, piles, papier cadeau", 7000, true)
            val i = say(c, "Une seule idée par note, pas plus", 30 * h); d = Ops.flip(Ops.togglePin(d, setOf(i)), setOf(i))
            d = Ops.addZone(d, ZoneType.PINNED); d = Ops.addZone(d, ZoneType.LIST); Ops.addZone(d, ZoneType.THREAD, b)
        }
        return Triple(a, b, c)
    }

    @Test fun firstRunThenWrite() {
        shot("01-premier-lancement")
        rule.onNodeWithTag("premiere-zone").performClick()
        rule.onNodeWithTag("zone-Conversations").performClick()
        assertEquals(ZoneType.LIST, data.zones.single().type)
        rule.onNodeWithText("Nouvelle conversation").performClick()
        rule.onNodeWithTag("titre").performTextInput("Maison")
        shot("02-nouvelle-conversation")
        rule.onNodeWithTag("valider").performClick()
        wait("conversation ouverte") { rule.onAllNodesWithTag("ecrire").fetchSemanticsNodes().isNotEmpty() }
        write("Mesurer la fenêtre")
        rule.onNodeWithTag("envoyer").performClick()
        wait("message affiché") { has("Mesurer la fenêtre") && data.messages.size == 1 }
        // Envoi planifié par appui long
        write("Rappeler le plombier")
        rule.onNodeWithTag("envoyer").performTouchInput { longClick() }
        wait("fenêtre de planification") { has("Me le renvoyer plus tard") }
        shot("03-planifier")
        rule.onNodeWithTag("planifier").performScrollTo().performClick()
        wait("message planifié") { data.messages.any { it.remindAt != null } }
        assertTrue(has("Prévu demain à 9:00"))
        // À faire puis coché, depuis la sélection
        val id = data.messages.first().id
        rule.onNodeWithTag("msg-$id").performTouchInput { longClick(center.copy(x = 30f)) }
        rule.onNodeWithTag("actions").assertExists()
        rule.onNodeWithText("À faire").performClick()
        rule.onNodeWithTag("coche").performClick()
        assertTrue(data.message(id)!!.done)
        // Glisser à droite : répondre
        rule.onNodeWithTag("msg-$id").performTouchInput { swipe(Offset30(10f, centerY), Offset30(width * .7f, centerY), 400) }
        write("Fait hier soir"); rule.onNodeWithTag("envoyer").performClick()
        wait("réponse") { data.messages.any { it.replyTo == id } }
        // Glisser à gauche : épingler
        rule.onNodeWithTag("msg-$id").performTouchInput { swipe(Offset30(width - 10f, centerY), Offset30(width * .3f, centerY), 400) }
        wait("épinglé") { data.message(id)!!.pinned }
        shot("04-conversation")
        app.store.flush()
        assertTrue(java.io.File(inst.targetContext.filesDir, "aparte.json").readText().contains("Fait hier soir"))
    }

    @Suppress("FunctionName") private fun Offset30(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x, y)

    @Test fun zonesSelectionAndOrganise() {
        val (a, _, _) = demo()
        shot("05-accueil")
        rule.onNodeWithTag("conv-Maison").performClick()
        wait("plein écran") { has("chauffe-eau") }
        shot("06-plein-ecran")
        val ids = Ops.thread(data, a).map { it.id }.takeLast(4)
        rule.onNodeWithTag("msg-${ids[0]}").performTouchInput { longClick(center.copy(x = 30f)) }
        ids.drop(1).take(2).forEach { rule.onNodeWithTag("msg-$it").performTouchInput { click(center.copy(x = 30f)) } }
        shot("07-selection")
        rule.onNodeWithText("Supprimer").performClick()
        wait("confirmation") { has("Supprimer 3 messages ?") }
        rule.onNodeWithText("Annuler").performClick()
        vm { it.home() }
        // Organiser : déplacer puis agrandir
        val z = data.zones.map { it.id }
        rule.onNodeWithTag("zone-${z[1]}").performTouchInput { longClick(androidx.compose.ui.geometry.Offset(width * .3f, 40f)) }
        wait("mode organiser") { has("Organiser") }
        shot("08-organiser")
        rule.onNodeWithTag("org-${z[0]}").performTouchInput {
            down(androidx.compose.ui.geometry.Offset(width / 2f, 60f)); repeat(20) { moveBy(androidx.compose.ui.geometry.Offset(0f, 18f)) }
        }
        rule.waitForIdle()
        shot("08b-deplacement")
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
        assertEquals("la zone est passée sous sa voisine", listOf(z[1], z[0], z[2]), data.zones.map { it.id })
        val before = data.zones.last().height
        val lastId = data.zones.last().id
        rule.onNodeWithTag("poignee-$lastId").performTouchInput { down(center); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(0f, 12f)) }; up() }
        assertTrue("la zone a grandi", data.zones.first { it.id == lastId }.height > before)
        shot("09-organise")
        rule.onNodeWithText("Terminé").performClick()
        vm { it.go(Route.Options) }
        shot("10-options")
        vm { it.go(Route.Search) }
        rule.onNodeWithTag("recherche").performTextInput("CAFE")
        wait("résultat") { has("Café en grains") }
        shot("11-recherche")
        vm { it.home() }
        // Épinglés : retirer ne supprime pas le message
        val pin = Ops.pinned(data).last()
        vm { it.toggleSelect(null, pin.id) }
        shot("12-selection-epingles")
        rule.onNodeWithText("Retirer").performClick()
        assertFalse(data.message(pin.id)!!.pinned)
        // Thème sombre
        up { it.copy(settings = it.settings.copy(theme = ThemeMode.DARK)) }
        shot("13-accueil-sombre")
        vm { it.open(a) }
        shot("14-conversation-sombre")
        scenario.recreate(); rule.waitForIdle()
        assertTrue("l'écran survit à la rotation", has("chauffe-eau"))
    }

    /** L'émulateur coupe les animations : on les réactive ici pour vérifier les transitions image par image. */
    @Test fun animations() {
        fun scale(v: Int) { inst.uiAutomation.executeShellCommand("settings put global animator_duration_scale $v").close(); Thread.sleep(500) }
        scenario.close(); scale(1)
        try {
            scenario = ActivityScenario.launch(MainActivity::class.java)
            val (a, _, _) = demo()
            fun frames(name: String, steps: Int = 2) {
                rule.mainClock.autoAdvance = false
                repeat(steps) { rule.mainClock.advanceTimeBy(96); Thread.sleep(150); shotNow("$name-$it") }
                rule.mainClock.autoAdvance = true; rule.waitForIdle()
            }
            fun act(name: String, f: (AppVm) -> Unit) { rule.mainClock.autoAdvance = false; scenario.onActivity { f(it.vm) }; rule.mainClock.advanceTimeByFrame(); frames(name) }
            val zone = data.zones.last()
            act("18-ouverture") { it.open(zone.conv!!, "zone-${zone.id}") }
            act("19-envoi") { it.drafts[zone.conv!!] = "Un message qui arrive"; it.send(zone.conv) }
            val t = Ops.thread(data, zone.conv!!).first { it.todo && !it.done }.id
            act("20-coche") { it.up { d -> Ops.toggleDone(d, t) } }
            act("21-retour") { it.back() }
            act("22-organiser") { it.go(Route.Organise) }
            act("retour-accueil") { it.home() }
            act("ouverture-liste") { it.open(a) }
            vm { it.up { d -> Ops.deleteConversation(d, a) } }
            wait("retour après suppression") { data.conv(a) == null && rule.onAllNodesWithTag("accueil").fetchSemanticsNodes().isNotEmpty() }
        } finally { scale(0) }
    }

    @Test fun gmailGuideAndEmailReminder() {
        val (a, _, _) = demo()
        val good = FakeSmtp.randomCode()
        val fake = FakeSmtp("adrien.test@gmail.com", good)
        val real = app.mailer.open
        // Dialogue réel avec Gmail, sans identifiants : vérifie le chiffrement et le certificat. Ignoré sans réseau.
        val hello = runCatching { Smtp(real).hello() }
        hello.onSuccess { assertTrue(it, it.contains("AUTH")) }.onFailure { Log.w("SmokeTest", "Gmail injoignable d'ici", it) }
        shot(if (hello.isSuccess) "29-serveur-gmail-joint-en-tls" else "29-serveur-gmail-injoignable-${hello.exceptionOrNull()!!.javaClass.simpleName}")
        app.mailer.open = fake::open
        try {
            vm { it.go(Route.Options) }
            rule.onNodeWithText("Relier Gmail").performScrollTo().performClick()
            listOf("Tes rappels dans ta boîte mail", "Active la validation en deux étapes", "Crée le code pour Aparté").forEachIndexed { i, t ->
                wait(t) { has(t) }; shot("2$i-guide"); rule.onNodeWithTag("suite").performClick()
            }
            // L'étape est retrouvée après une fermeture
            assertEquals(3, app.mailer.account.step)
            rule.onNodeWithTag("suite").performClick()
            assertTrue("champs vides signalés", has("exactement 16 lettres"))
            rule.onNodeWithTag("adresse").performTextInput("adrien.test@gmail.com")
            rule.onNodeWithTag("code").performTextInput(FakeSmtp.randomCode().chunked(4).joinToString(" "))
            shot("23-guide")
            rule.onNodeWithTag("suite").performClick()
            wait("refus expliqué") { has("Gmail a refusé le code") }
            assertFalse(app.mailer.account.linked)
            shot("24-refus")
            rule.onNodeWithText("Corriger mes informations").performClick()
            rule.onNodeWithTag("code").performTextReplacement(good.chunked(4).joinToString(" "))
            rule.onNodeWithTag("suite").performClick()
            wait("compte relié") { has("Ton compte est relié") }
            shot("25-relie")
            assertEquals(1, fake.mails.size); assertEquals(good, app.mailer.account.code())
            val stored = java.io.File(inst.targetContext.dataDir, "shared_prefs/compte.xml")
            assertFalse("le code n'est pas en clair", stored.isFile && stored.readText().contains(good))
            rule.onNodeWithTag("suite").performClick()
            assertTrue(data.settings.email)
            rule.onNodeWithText("M'envoyer aussi un e-mail").performScrollTo()
            shot("26-reglages-mail")
            // Vrai rappel : alarme, puis envoi en arrière-plan avec la pièce jointe
            val f = app.media.newFile("txt").apply { writeText("contenu") }
            up { Ops.send(it, a, "Relever le compteur", System.currentTimeMillis(), listOf(Attachment(AttKind.FILE, f.name, "Notes été.txt", "text/plain", 7)), remindAt = System.currentTimeMillis() + 3000, notify = false, email = true) }
            val id = data.messages.last().id
            wait("e-mail du rappel", 60_000) { fake.mails.size == 2 }
            val r = fake.mails[1]
            assertEquals("adrien.test@gmail.com", r.to); assertTrue(FakeSmtp.text(r.raw).startsWith("Relever le compteur")); assertTrue(r.raw.contains("filename*=UTF-8''Notes%20%C3%A9t%C3%A9.txt"))
            // Refus définitif : signalé sur le message
            fake.dataReply = "550 5.7.1 refus"
            up { Ops.remind(it, setOf(id), System.currentTimeMillis() + 2000) }
            wait("échec signalé", 60_000) { data.message(id)!!.mailFailed }
            vm { it.open(a) }
            wait("mention sur la bulle") { has("E-mail non envoyé") }
            vm { it.schedule = fr.adrien.aparte.ui.Schedule(a, setOf(id)) }
            wait("option e-mail") { has("E-mail") }
            shot("27-planifier-mail")
            vm { it.schedule = null; it.unlink() }
            assertFalse(app.mailer.account.linked); assertNull(app.mailer.account.code())
        } finally { app.mailer.open = real; fake.close() }
    }

    @Test fun textSizes() {
        val (a, _, _) = demo()
        vm { it.go(Route.Options) }
        rule.onNodeWithText("Taille du texte").performScrollTo().performClick()
        rule.onNodeWithTag("taille-messages").performTouchInput { click(centerRight.copy(x = right - 4f)) }
        rule.onNodeWithTag("taille-appli").performTouchInput { click(centerRight.copy(x = right - 4f)) }
        rule.waitForIdle()
        assertEquals(1.5f, data.settings.messageScale); assertEquals(1.5f, data.settings.appScale)
        shot("30-taille-texte")
        androidx.test.espresso.Espresso.pressBack(); rule.waitForIdle()
        shot("31-grand-reglages")
        vm { it.home() }; shot("32-grand-accueil")
        vm { it.open(a) }; shot("33-grand-conversation")
        vm { it.toggleSelect(a, Ops.thread(data, a).last().id) }; shot("34-grand-selection")
        vm { it.selection = null; it.schedule = fr.adrien.aparte.ui.Schedule(a) }; shot("35-grand-planifier")
        vm { it.schedule = null; it.go(Route.Organise) }; shot("36-grand-organiser")
        vm { it.openGuide() }; shot("37-grand-guide")
        rule.onNodeWithTag("suite").performClick(); shot("38-grand-guide")
        // Tailles indépendantes : messages normaux, appli petite
        up { it.copy(settings = it.settings.copy(appScale = .85f, messageScale = 1.3f)) }
        vm { it.home() }; shot("39-tailles-mixtes")
    }

    @Test fun mediaVoiceReminderBackup() {
        val (a, b, _) = demo()
        // Photo et fichier
        val f = app.media.newFile("jpg")
        val bmp = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(0xFF8FCFB4.toInt()); drawCircle(640f, 200f, 110f, Paint().apply { color = 0xFFF6C66B.toInt() }); drawRect(0f, 420f, 900f, 600f, Paint().apply { color = 0xFF1E5B47.toInt() }) }
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        vm { it.open(b); it.attachPhoto(b, f.name) }
        wait("photo prête") { rule.onAllNodesWithContentDescription("Retirer").fetchSemanticsNodes().isNotEmpty() }
        shot("15-photo-prete")
        rule.onNodeWithTag("envoyer").performClick()
        wait("photo envoyée") { data.messages.any { m -> m.attachments.any { it.kind == AttKind.IMAGE && it.width == 720 } } }
        // Vocal : l'émulateur n'a pas toujours de micro, l'appli ne doit pas planter
        rule.onNodeWithTag("micro").performTouchInput { down(center) }
        Thread.sleep(1500); rule.mainClock.advanceTimeByFrame()
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
        Log.i("SmokeTest", "vocaux : " + data.messages.count { m -> m.attachments.any { it.kind == AttKind.AUDIO } })
        up { Ops.send(it, b, "", System.currentTimeMillis(), listOf(Attachment(AttKind.AUDIO, "absent.m4a", durationMs = 24000, levels = List(32) { i -> 20 + (i * 37) % 80 }))) }
        up { Ops.send(it, b, "Le ticket", System.currentTimeMillis(), listOf(Attachment(AttKind.FILE, "absent.pdf", "Garantie machine à café.pdf", "application/pdf", 2_400_000))) }
        shot("16-photo-vocal-fichier")
        // Rappel réel : alarme système, notification, retour en fin de conversation
        val old = Ops.thread(data, a).first().id
        up { Ops.remind(it, setOf(old), System.currentTimeMillis() + 3000) }
        val nm = inst.targetContext.getSystemService(NotificationManager::class.java)
        wait("notification du rappel", 40_000) { nm.activeNotifications.any { it.id == old.toInt() } }
        assertEquals(old, Ops.thread(data, a).last().id); assertNull(data.message(old)!!.remindAt)
        // Partage depuis une autre appli
        vm { it.home(); it.incoming = Incoming("https://exemple.fr/article", emptyList()) }
        wait("choix de la conversation") { has("Ajouter à") }
        shot("17-partage")
        vm { it.incoming = null }
        // Sauvegarde et restauration
        val full = data
        val zip = ByteArrayOutputStream().also { app.store.export(it) }.toByteArray()
        up { AppData() }
        app.store.import(ByteArrayInputStream(zip))
        rule.waitForIdle()
        assertEquals(full, data); assertTrue(app.media.file(f.name).length() > 0)
    }
}
