package app.localchat

import android.app.Application
import android.content.res.Configuration
import app.localchat.core.Words

/** The app itself, in each of its processes: it has the texts in the person's language before anything is shown. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Words.load(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Words.load(this)
    }
}
