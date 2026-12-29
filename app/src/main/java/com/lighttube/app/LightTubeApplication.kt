package com.lighttube.app

import androidx.appcompat.app.AppCompatDelegate
import androidx.multidex.MultiDexApplication

class LightTubeApplication : MultiDexApplication() {
    override fun onCreate() {
        super.onCreate()
        AppCompatDelegate.setDefaultNightMode(
            getSharedPreferences("appearance", MODE_PRIVATE)
                .getInt("mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        )
    }
}
