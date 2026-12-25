package fr.adrien.aparte

import android.app.Application
import fr.adrien.aparte.data.Media
import fr.adrien.aparte.data.Player
import fr.adrien.aparte.data.Recorder
import fr.adrien.aparte.data.Store
import fr.adrien.aparte.logic.Ops
import fr.adrien.aparte.mail.Mailer
import fr.adrien.aparte.remind.Reminders
import kotlinx.coroutines.MainScope

class AparteApp : Application() {
    lateinit var store: Store; private set
    lateinit var media: Media; private set
    lateinit var recorder: Recorder; private set
    lateinit var player: Player; private set
    lateinit var mailer: Mailer; private set

    override fun onCreate() {
        super.onCreate()
        val scope = MainScope()
        store = Store(this)
        media = Media(this, store.media)
        recorder = Recorder(this, scope, media)
        player = Player(scope, media)
        mailer = Mailer(this)
        Reminders.createChannel(this)
        store.onChange = { old, new -> if (old.messages !== new.messages && Ops.nextDue(old) != Ops.nextDue(new)) Reminders.schedule(this, new) }
        Reminders.schedule(this, store.data.value)
    }
}
