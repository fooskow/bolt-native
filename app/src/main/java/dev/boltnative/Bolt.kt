package dev.boltnative

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import dev.boltnative.catalog.Catalog
import dev.boltnative.core.NativeCore
import dev.boltnative.drivers.DriverManager
import dev.boltnative.engine.EngineRegistry
import dev.boltnative.library.Library
import dev.boltnative.settings.Settings

/** Application: loads the catalog and engine registry once and owns the app-wide singletons. */
class BoltApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Bolt.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(Bolt.CHANNEL_SETUP, "Installazione giochi", NotificationManager.IMPORTANCE_LOW)
        )
    }
}

object Bolt {
    const val CHANNEL_SETUP = "setup"

    lateinit var app: Context
        private set
    lateinit var catalog: Catalog
        private set
    lateinit var engines: EngineRegistry
        private set
    lateinit var library: Library
        private set
    lateinit var drivers: DriverManager
        private set
    lateinit var settings: Settings
        private set

    @Volatile
    private var ready = false

    /** Safe to call from any process (the ":game" process initialises lazily too). */
    fun init(context: Context) {
        if (ready) return
        synchronized(this) {
            if (ready) return
            app = context.applicationContext
            NativeCore.load()
            catalog = Catalog.parse(app.assets.open("catalog/games.json").bufferedReader().use { it.readText() })
            engines = EngineRegistry.parse(app.assets.open("catalog/engines.json").bufferedReader().use { it.readText() })
            settings = Settings(app)
            library = Library(app)
            drivers = DriverManager(app, settings)
            ready = true
        }
    }
}
