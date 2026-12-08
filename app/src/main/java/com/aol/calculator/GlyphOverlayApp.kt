package com.aol.calculator

import android.app.Application

class GlyphOverlayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
        GlyphDataImporter.initImports(this)
    }
}
