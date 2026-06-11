package com.example.clipboardmanager

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

class ProcessTextActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
        if (text != null) {
            val textString = text.toString()
            
            // 1. Copy to system clipboard so the user gets the standard "Copy" behavior too
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Copied Text", textString))
            
            // 2. Save to app history
            saveText(textString)
        }
        finish()
    }

    private fun saveText(text: String) {
        if (ClipboardHistoryManager.saveText(this, text)) {
            // Show confirmation toast
            Toast.makeText(this, "Saved to Clipboard Manager", Toast.LENGTH_SHORT).show()

            // Start service to ensure it's running and show window
            val serviceIntent = Intent(this, ClipboardService::class.java).apply {
                action = "com.example.clipboardmanager.SHOW_WINDOW"
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }

            // Notify service to refresh if already running
            val refreshIntent = Intent("com.example.clipboardmanager.REFRESH_HISTORY")
            refreshIntent.setPackage(packageName)
            sendBroadcast(refreshIntent)
        }
    }
}
