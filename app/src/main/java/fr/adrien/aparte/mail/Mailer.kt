package fr.adrien.aparte.mail

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import fr.adrien.aparte.AparteApp
import fr.adrien.aparte.MainActivity
import fr.adrien.aparte.R
import fr.adrien.aparte.logic.Mail
import fr.adrien.aparte.logic.Message
import fr.adrien.aparte.logic.Ops
import fr.adrien.aparte.logic.Smtp
import fr.adrien.aparte.logic.SmtpAuthException
import fr.adrien.aparte.logic.SmtpException
import fr.adrien.aparte.remind.Reminders
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Compte Gmail relié. Le code d'application est chiffré par une clé du Keystore Android, qui ne quitte pas
 * le téléphone : il ne figure ni dans la sauvegarde de l'appli, ni dans celle d'Android.
 */
class MailAccount(context: Context) {
    private val prefs = context.getSharedPreferences("compte", Context.MODE_PRIVATE)
    var address by mutableStateOf(prefs.getString("adresse", null)); private set
    var recipient by mutableStateOf(prefs.getString("destinataire", null)); private set
    val linked get() = address != null

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    fun link(mail: String, code: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = c.doFinal(code.toByteArray())
        val to = recipient ?: mail
        prefs.edit().putString("adresse", mail).putString("destinataire", to)
            .putString("iv", Base64.encodeToString(c.iv, Base64.NO_WRAP)).putString("code", Base64.encodeToString(data, Base64.NO_WRAP)).apply()
        address = mail; recipient = to
    }

    /** Nul si aucun compte n'est relié ou si le code n'est plus lisible. */
    fun code(): String? = runCatching {
        val iv = Base64.decode(prefs.getString("iv", null)!!, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        String(c.doFinal(Base64.decode(prefs.getString("code", null)!!, Base64.NO_WRAP)))
    }.getOrNull()

    fun sendTo(mail: String) { prefs.edit().putString("destinataire", mail).apply(); recipient = mail }

    fun unlink() {
        prefs.edit().clear().apply(); address = null; recipient = null
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) }
    }

    /** Étape du guide, retrouvée si Android ferme l'appli pendant le passage sur les pages Google. */
    var step: Int
        get() = prefs.getInt("etape", 0)
        set(v) = prefs.edit().putInt("etape", v).apply()

    private companion object { const val ALIAS = "aparte-gmail" }
}

class Mailer(private val app: AparteApp) {
    val account = MailAccount(app)

    /** Remplaçable par les tests. */
    @Volatile var open: () -> Socket = ::gmail

    private fun gmail(): Socket {
        val host = "smtp.gmail.com"
        val plain = Socket()
        try {
            plain.connect(InetSocketAddress(host, 465), 20_000)
            plain.soTimeout = 45_000
            val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(plain, host, 465, true) as SSLSocket
            // Sans ce réglage, Java accepte un certificat valide mais délivré à un autre site.
            s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            s.startHandshake()
            return s
        } catch (e: Exception) { plain.close(); throw e }
    }

    fun test(address: String, code: String, to: String) {
        val c = Mail.Content("Aparté est relié à Gmail", "Tout fonctionne : tes rappels Aparté peuvent maintenant arriver ici.\n\n--\nE-mail de test envoyé depuis Aparté", emptyList())
        Smtp(open).send(address, code, to) { Mail.write(it, address, to, "test-${UUID.randomUUID()}", c) }
    }

    fun send(m: Message, stamp: Long) {
        val from = account.address ?: throw SmtpAuthException(535, "aucun compte")
        val code = account.code() ?: throw SmtpAuthException(535, "code illisible")
        val to = account.recipient ?: from
        val c = Mail.content(app.store.data.value, m, app.media::file)
        Smtp(open).send(from, code, to) { Mail.write(it, from, to, "rappel-${m.id}-$stamp", c) }
    }

    /** Envoi dès qu'il y a du réseau, même si l'appli est fermée ou le téléphone redémarré. */
    fun enqueue(m: Message) {
        val r = OneTimeWorkRequestBuilder<MailWorker>().setInputData(workDataOf("msg" to m.id, "at" to m.at)).addTag(TAG)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .apply { if (Build.VERSION.SDK_INT >= 31) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork("mail-${m.id}-${m.at}", ExistingWorkPolicy.KEEP, r)
    }

    fun cancelAll() { WorkManager.getInstance(app).cancelAllWorkByTag(TAG) }

    companion object { const val TAG = "mail"; const val TRIES = 8 }
}

class MailWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        val app = applicationContext as AparteApp
        val id = inputData.getLong("msg", -1)
        val m = app.store.data.value.message(id) ?: return Result.success() // supprimé entre-temps
        return try {
            app.mailer.send(m, inputData.getLong("at", 0))
            app.store.update { Ops.mailFailed(it, id, false) }
            Result.success()
        } catch (e: Exception) {
            Log.w("Aparte", "E-mail non envoyé : ${e.javaClass.simpleName} ${(e as? SmtpException)?.code ?: ""}")
            val final = (e as? SmtpException)?.permanent == true || runAttemptCount + 1 >= Mailer.TRIES
            if (!final) return Result.retry()
            app.store.update { Ops.mailFailed(it, id, true) }
            warn(app, m, e is SmtpAuthException)
            Result.failure()
        } finally { app.store.flush() }
    }

    private fun warn(c: AparteApp, m: Message, auth: Boolean) {
        if (!Reminders.canNotify(c)) return
        val text = if (auth) "Gmail a refusé le code d'application. Relie à nouveau ton compte dans les réglages d'Aparté." else "Gmail n'a pas pu recevoir ce rappel. Il reste dans ta conversation."
        val open = PendingIntent.getActivity(c, (m.id + 1_000_000).toInt(), Intent(c, MainActivity::class.java).putExtra("conv", m.conv).putExtra("msg", m.id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        c.getSystemService(NotificationManager::class.java).notify("mail", m.id.toInt(), NotificationCompat.Builder(c, Reminders.CHANNEL)
            .setSmallIcon(R.drawable.ic_notif).setColor(0xFF1F4557.toInt()).setContentTitle("E-mail non envoyé : ${Ops.preview(m)}")
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(open).build())
    }
}
