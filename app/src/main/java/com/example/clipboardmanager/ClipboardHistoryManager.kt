package com.example.clipboardmanager

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.*

object ClipboardHistoryManager {
    private const val PREFS_NAME = "clipboard_prefs"
    private const val HISTORY_KEY = "history"

    data class ClipItem(val id: String, val text: String, val timestamp: Long)

    fun getHistory(context: Context): MutableList<ClipItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val json = prefs.getString(HISTORY_KEY, "[]")
        val history = mutableListOf<ClipItem>()
        try {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                history.add(ClipItem(
                    obj.getString("id"),
                    obj.getString("text"),
                    obj.getLong("timestamp")
                ))
            }
        } catch (e: Exception) {
            Log.e("HistoryManager", "Error loading history", e)
        }
        return history.sortedByDescending { it.timestamp }.toMutableList()
    }

    fun saveText(context: Context, text: String): Boolean {
        if (text.isBlank()) return false
        
        val history = getHistory(context)
        
        // Duplicate check (against newest)
        if (history.isNotEmpty() && history[0].text == text) {
            Log.d("HistoryManager", "Duplicate text ignored")
            return false
        }

        val newItem = ClipItem(UUID.randomUUID().toString(), text, System.currentTimeMillis())
        history.add(0, newItem)
        
        saveHistory(context, history)
        return true
    }

    fun saveHistory(context: Context, history: List<ClipItem>) {
        val array = JSONArray()
        for (item in history) {
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("text", item.text)
            obj.put("timestamp", item.timestamp)
            array.put(obj)
        }
        // Use commit() to ensure the data is written immediately 
        // before we notify other components like the Service.
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(HISTORY_KEY, array.toString())
            .commit()
    }
}
