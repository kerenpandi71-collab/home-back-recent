package com.fandi.homebackrecent

import android.app.Application

class HbrApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Shell.rootAvailable = Prefs.rootOk(this)
        RecentTracker.init(this)
    }
}
