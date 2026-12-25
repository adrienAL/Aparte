package fr.adrien.aparte

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Faux serveur SMTP local : même dialogue que Gmail, sans chiffrement. */
class FakeSmtp(private val user: String, private val secret: String) : AutoCloseable {
    class Received(val to: String, val raw: String)
    val mails = CopyOnWriteArrayList<Received>()
    @Volatile var dataReply = "250 2.0.0 OK"
    @Volatile var logins = 0
    private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
    fun open() = Socket(InetAddress.getByName("127.0.0.1"), server.localPort)

    init { thread(isDaemon = true) { while (!server.isClosed) runCatching { val s = server.accept(); thread(isDaemon = true) { runCatching { serve(s) } } } } }

    private fun serve(s: Socket) = s.use {
        val i = s.getInputStream().bufferedReader(); val o = s.getOutputStream()
        fun say(t: String) { o.write((t + "\r\n").toByteArray()); o.flush() }
        var to = ""
        say("220 faux ESMTP")
        while (true) {
            val l = i.readLine() ?: return
            when {
                l.startsWith("EHLO") -> { say("250-faux à votre service"); say("250-SIZE 35882577"); say("250 AUTH LOGIN PLAIN") }
                l.startsWith("AUTH PLAIN ") -> {
                    logins++
                    val p = String(Base64.getDecoder().decode(l.substring(11))).split('\u0000')
                    if (p[1] == user && p[2] == secret) say("235 2.7.0 Accepted") else { say("535-5.7.8 Username and Password not accepted."); say("535 5.7.8 BadCredentials") }
                }
                l.startsWith("MAIL FROM:") -> say("250 OK")
                l.startsWith("RCPT TO:") -> { to = l.substringAfter('<').substringBefore('>'); say("250 OK") }
                l == "DATA" -> {
                    say("354 Go ahead")
                    val b = StringBuilder()
                    while (true) { val x = i.readLine() ?: return; if (x == ".") break; b.append(x.removePrefix(".")).append("\r\n") }
                    if (dataReply.startsWith("250")) mails += Received(to, b.toString())
                    say(dataReply)
                }
                l == "QUIT" -> { say("221 bye"); return }
                else -> say("502 inconnu")
            }
        }
    }
    override fun close() = server.close()

    companion object {
        /** Code d'application factice, différent à chaque test : rien qui ressemble à un identifiant dans le dépôt. */
        fun randomCode() = List(16) { ('a'..'z').random() }.joinToString("")

        /** Corps de la première partie texte, décodé. */
        fun text(raw: String): String {
            val part = raw.substringAfter("Content-Type: text/plain").substringAfter("\r\n\r\n").substringBefore("\r\n--")
            return String(Base64.getMimeDecoder().decode(part)).replace("\r\n", "\n")
        }
    }
}
