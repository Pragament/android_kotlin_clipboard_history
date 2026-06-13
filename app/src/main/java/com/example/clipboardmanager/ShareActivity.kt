package com.example.clipboardmanager

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (sharedText != null) {
                // Also copy to clipboard for convenience
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Shared Text", sharedText))
                
                saveText(sharedText)
            }
        }
        finish()
    }

    private fun saveText(text: String) {
        if (ClipboardHistoryManager.saveText(this, text)) {
            Toast.makeText(this, "Saved to Clipboard Manager", Toast.LENGTH_SHORT).show()
            
            val serviceIntent = Intent(this, ClipboardService::class.java).apply {
                action = "com.example.clipboardmanager.SHOW_WINDOW"
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }

            val refreshIntent = Intent("com.example.clipboardmanager.REFRESH_HISTORY")
            refreshIntent.setPackage(packageName)
            sendBroadcast(refreshIntent)
        }
    }
}
