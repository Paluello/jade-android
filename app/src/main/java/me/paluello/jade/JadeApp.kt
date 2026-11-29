package me.paluello.jade

import android.app.Application

class JadeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        model = AppModel(this)
    }

    companion object {
        lateinit var instance: JadeApp
            private set

        /** App-wide state, alive as long as the process. */
        lateinit var model: AppModel
            private set
    }
}
