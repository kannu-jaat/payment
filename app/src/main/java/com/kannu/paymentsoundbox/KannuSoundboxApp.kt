package com.kannu.paymentsoundbox

import android.app.Application

class KannuSoundboxApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
