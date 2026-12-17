package com.example

import android.app.Application
import com.example.browser.AdFilterController

class TrueSeekrApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AdFilterController.getInstance(this)
    }
}
