package com.soniq.app

import android.app.Application

class SoniqApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SoniqRuntime.init(this)
    }
}
