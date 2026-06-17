package com.example.clipboardmanager

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.*

object ClipboardHistoryManager {
    private const val PREFS_NAME = "clipboard_prefs"
    private const val HISTORY_KEY = "history"

    data class ClipItem(val id: String, val text: String, val timestamp: Long)

    private val _historyFlow = MutableStateFlow<List<ClipItem>>(emptyList())
    val historyFlow: StateFlow<List<ClipItem>> = _historyFlow.asStateFlow()

    private var isInitialized = false

    fun getHistory(context: Context): List<ClipItem> {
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
        val sortedList = history.sortedByDescending { it.timestamp }
        
        // Update flow if this is the first load or if we want to ensure sync
        if (!isInitialized) {
            _historyFlow.value = sortedList
            isInitialized = true
        }
        
        return sortedList
    }

    fun saveText(context: Context, text: String): Boolean {
        if (text.isBlank()) return false
        
        val history = getHistory(context).toMutableList()
        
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
        
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(HISTORY_KEY, array.toString())
            .commit()

        // Update the Flow immediately for instant UI updates in the same process
        _historyFlow.value = history.sortedByDescending { it.timestamp }
            
        // Still send broadcast for components that might rely on it or for cross-process if needed
        val intent = android.content.Intent("com.example.clipboardmanager.REFRESH_HISTORY")
        intent.setPackage(context.packageName) // Make it explicit for reliability
        context.sendBroadcast(intent)

        // Update the Home Screen Widget
        ClipboardWidgetProvider.updateAllWidgets(context)
    }

    fun clearHistory(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(HISTORY_KEY)
            .commit()
            
        _historyFlow.value = emptyList()
            
        val intent = android.content.Intent("com.example.clipboardmanager.REFRESH_HISTORY")
        intent.setPackage(context.packageName)
        context.sendBroadcast(intent)

        // Update the Home Screen Widget
        ClipboardWidgetProvider.updateAllWidgets(context)
    }
}
