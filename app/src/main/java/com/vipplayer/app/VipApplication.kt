package com.vipplayer.app

import android.app.Application
import com.vipplayer.app.data.Store

class VipApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
    }
}
