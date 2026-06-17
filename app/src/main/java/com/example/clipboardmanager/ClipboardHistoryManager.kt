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

    data class ClipItem(
        val id: String,
        val text: String,
        val timestamp: Long,
        val isFavorite: Boolean = false
    )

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
                    obj.getLong("timestamp"),
                    obj.optBoolean("isFavorite", false)
                ))
            }
        } catch (e: Exception) {
            Log.e("HistoryManager", "Error loading history", e)
        }
        val sortedList = history.sortedWith(compareByDescending<ClipItem> { it.isFavorite }.thenByDescending { it.timestamp })
        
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
        
        // Find if this text already exists in the history
        val existingItem = history.find { it.text == text }
        
        if (existingItem != null) {
            // DEBOUNCE: If the item was updated/added in the last 2 seconds, ignore it
            // This prevents duplicate triggers from multiple sources or loops
            if (System.currentTimeMillis() - existingItem.timestamp < 2000) {
                return false
            }
            
            // Move existing item to top category (by updating its timestamp)
            val updatedItem = existingItem.copy(timestamp = System.currentTimeMillis())
            history.remove(existingItem)
            history.add(0, updatedItem)
            saveHistory(context, history)
            return true
        }

        val newItem = ClipItem(UUID.randomUUID().toString(), text, System.currentTimeMillis())
        history.add(0, newItem)
        
        saveHistory(context, history)
        return true
    }

    fun toggleFavorite(context: Context, itemId: String) {
        val history = getHistory(context).toMutableList()
        val index = history.indexOfFirst { it.id == itemId }
        if (index != -1) {
            val item = history[index]
            history[index] = item.copy(isFavorite = !item.isFavorite)
            saveHistory(context, history)
        }
    }

    fun updateItemText(context: Context, itemId: String, newText: String) {
        if (newText.isBlank()) return
        val history = getHistory(context).toMutableList()
        val index = history.indexOfFirst { it.id == itemId }
        if (index != -1) {
            val item = history[index]
            history[index] = item.copy(text = newText)
            saveHistory(context, history)
        }
    }

    fun saveHistory(context: Context, history: List<ClipItem>) {
        val array = JSONArray()
        for (item in history) {
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("text", item.text)
            obj.put("timestamp", item.timestamp)
            obj.put("isFavorite", item.isFavorite)
            array.put(obj)
        }
        
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(HISTORY_KEY, array.toString())
            .commit()

        // Update the Flow immediately for instant UI updates in the same process
        _historyFlow.value = history.sortedWith(compareByDescending<ClipItem> { it.isFavorite }.thenByDescending { it.timestamp })
            
        // Still send broadcast for components that might rely on it or for cross-process if needed
        val intent = android.content.Intent("com.example.clipboardmanager.REFRESH_HISTORY")
        intent.setPackage(context.packageName) // Make it explicit for reliability
        context.sendBroadcast(intent)

        // Update the Home Screen Widget
        ClipboardWidgetProvider.updateAllWidgets(context)
    }

    fun clearHistory(context: Context) {
        val history = getHistory(context)
        val favoritesOnly = history.filter { it.isFavorite }
        
        saveHistory(context, favoritesOnly)
    }
}
