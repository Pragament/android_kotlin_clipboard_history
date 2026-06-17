package com.example.clipboardmanager

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import java.text.SimpleDateFormat
import java.util.*

class ClipboardWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return ClipboardRemoteViewsFactory(this.applicationContext)
    }
}

class ClipboardRemoteViewsFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {

    private var historyItems: List<ClipboardHistoryManager.ClipItem> = emptyList()

    override fun onCreate() {}

    override fun onDataSetChanged() {
        // This is called when notifyAppWidgetViewDataChanged is called
        historyItems = ClipboardHistoryManager.getHistory(context)
    }

    override fun onDestroy() {}

    override fun getCount(): Int = historyItems.size

    override fun getViewAt(position: Int): RemoteViews {
        if (position >= historyItems.size) return RemoteViews(context.packageName, R.layout.widget_item)

        val item = historyItems[position]
        val views = RemoteViews(context.packageName, R.layout.widget_item)
        
        views.setTextViewText(R.id.widget_item_text, item.text)
        views.setViewVisibility(R.id.widget_item_favorite, if (item.isFavorite) android.view.View.VISIBLE else android.view.View.GONE)
        
        val timeStr = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(Date(item.timestamp))
        views.setTextViewText(R.id.widget_item_time, timeStr)

        // Set up the click fill-in intent for copying
        val fillInIntent = Intent().apply {
            putExtra(ClipboardWidgetProvider.EXTRA_ITEM_TEXT, item.text)
        }
        views.setOnClickFillInIntent(R.id.widget_item_container, fillInIntent)

        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long = position.toLong()

    override fun hasStableIds(): Boolean = true
}
