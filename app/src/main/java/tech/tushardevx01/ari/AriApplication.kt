package tech.tushardevx01.ari

import android.app.Application
import tech.tushardevx01.ari.core.AppContainer

class AriApplication : Application() {
    lateinit var appContainer: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        appContainer = AppContainer(this)
    }
}
