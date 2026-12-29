package com.tzerone.tzphotoedit

import android.app.Application
import com.tzerone.tzphotoedit.expiry.ExpiryManager

class TzPhotoEditApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ExpiryManager.init(this)
    }
}
