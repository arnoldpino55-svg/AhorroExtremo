package dev.arnold.ahorroextremo

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Thin compatibility redirect to MainActivity's unified AMOLED Extreme Battery Saver screen. */
class ModeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        })
        finish()
    }
}
