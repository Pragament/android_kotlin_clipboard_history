package com.example.clipboardmanager

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.*
import android.widget.*
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.*

class ClipboardService : Service() {

    private val TAG = "FloatDebug"
    private lateinit var windowManager: WindowManager
    private var floatingView: View? = null

    private val clipHistory = mutableListOf<ClipboardHistoryManager.ClipItem>()

    private var adapter: ClipboardAdapter? = null
    private var isFloatingWindowShowing = false
    
    private var isMinimized = false
    private var expandedRoot: View? = null
    private var minimizedIcon: View? = null
    
    private var lastX = 50
    private var lastY = 150
    private var expandedWidth = 0
    private var expandedHeight = 0
    
    private var lastCapturedText: String? = null
    private var lastCaptureTime: Long = 0

    private val refreshHandler = Handler(Looper.getMainLooper())
    private val autoRefreshRunnable = object : Runnable {
        override fun run() {
            refreshHistory()
            refreshHandler.postDelayed(this, 2000)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == "com.example.clipboardmanager.REFRESH_HISTORY") {
                refreshHistory()
                if (!isFloatingWindowShowing) {
                    setupFloatingWindow()
                } else if (isMinimized) {
                    toggleMinimize()
                }
            }
        }
    }

    private fun saveCapturedText(text: String, silent: Boolean = false) {
        if (ClipboardHistoryManager.saveText(this, text)) {
            refreshHistory()
            if (!silent) {
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(this, "Text captured", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun refreshHistory() {
        val newHistory = ClipboardHistoryManager.getHistory(this)
        
        // Detect if something actually changed
        val hasChanged = newHistory.size != clipHistory.size || 
                         (newHistory.isNotEmpty() && clipHistory.isNotEmpty() && newHistory[0].id != clipHistory[0].id)

        if (hasChanged) {
            clipHistory.clear()
            clipHistory.addAll(newHistory)
            Handler(Looper.getMainLooper()).post {
                adapter?.notifyDataSetChanged()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        
        val posPrefs = getSharedPreferences("overlay_prefs", MODE_PRIVATE)
        lastX = posPrefs.getInt("x", 50)
        lastY = posPrefs.getInt("y", 150)
        expandedWidth = (240 * resources.displayMetrics.density).toInt()
        expandedHeight = (320 * resources.displayMetrics.density).toInt()

        refreshHistory()
        
        val filter = IntentFilter("com.example.clipboardmanager.REFRESH_HISTORY")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(receiver, filter)
        }
        
        moveToForeground()
        refreshHandler.post(autoRefreshRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "com.example.clipboardmanager.SHOW_WINDOW") {
            refreshHistory()
            setupFloatingWindow()
        } else if (intent?.action == "com.example.clipboardmanager.STOP_SERVICE") {
            stopSelf()
        }
        return START_STICKY
    }

    private fun setupFloatingWindow() {
        if (!Settings.canDrawOverlays(this)) return

        if (isFloatingWindowShowing && floatingView?.parent != null) {
            floatingView?.visibility = View.VISIBLE
            if (isMinimized) toggleMinimize()
            refreshHistory()
            return
        }

        try {
            val inflater = LayoutInflater.from(this)
            floatingView = inflater.inflate(R.layout.layout_floating_window, null)

            val params = WindowManager.LayoutParams(
                expandedWidth, expandedHeight,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else
                    @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT
            )
            params.gravity = Gravity.TOP or Gravity.START
            params.x = lastX
            params.y = lastY

            windowManager.addView(floatingView, params)
            isFloatingWindowShowing = true

            expandedRoot = floatingView?.findViewById(R.id.expandedRoot)
            minimizedIcon = floatingView?.findViewById(R.id.minimizedIcon)

            val listView = floatingView?.findViewById<ListView>(R.id.historyListView)
            val emptyView = floatingView?.findViewById<View>(R.id.emptyView)
            adapter = ClipboardAdapter()
            listView?.adapter = adapter
            listView?.emptyView = emptyView

            // --- SYNC ON LIST TOUCH ---
            listView?.setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    attemptClipboardCapture(true)
                }
                false // Allow scrolling to still work
            }

            // --- SYNC ON BACKGROUND TOUCH ---
            expandedRoot?.setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    attemptClipboardCapture(true)
                }
                false
            }

            floatingView?.findViewById<ImageButton>(R.id.btnPaste)?.setOnClickListener {
                attemptClipboardCapture(false)
            }

            floatingView?.findViewById<ImageButton>(R.id.closeButton)?.setOnClickListener {
                removeFloatingWindow()
            }

            floatingView?.findViewById<ImageButton>(R.id.minimizeButton)?.setOnClickListener {
                toggleMinimize()
            }

            minimizedIcon?.setOnClickListener {
                attemptClipboardCapture(true)
                toggleMinimize()
            }

            floatingView?.findViewById<View>(R.id.dragHandle)?.let { setupDragListener(it, params) }
            minimizedIcon?.let { setupDragListener(it, params) }
            setupResizeListener(params)

        } catch (e: Exception) {
            Log.e(TAG, "Failed to create window", e)
        }
    }

    private fun attemptClipboardCapture(silent: Boolean) {
        val view = floatingView ?: return
        val currentParams = try { view.layoutParams as WindowManager.LayoutParams } catch (e: Exception) { return }
        
        // Android 10+ Security Bypass: Momentarily take focus to read clipboard
        currentParams.flags = currentParams.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        try {
            windowManager.updateViewLayout(view, currentParams)
            view.postDelayed({
                try {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clipData = clipboard.primaryClip
                    if (clipData != null && clipData.itemCount > 0) {
                        val text = clipData.getItemAt(0).text?.toString()
                        if (!text.isNullOrBlank()) {
                            val currentTime = System.currentTimeMillis()
                            // Debounce: Skip if same text captured within 2 seconds
                            if (text != lastCapturedText || currentTime - lastCaptureTime > 2000) {
                                lastCapturedText = text
                                lastCaptureTime = currentTime
                                saveCapturedText(text, silent)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Read failed", e)
                } finally {
                    currentParams.flags = currentParams.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    if (view.parent != null) windowManager.updateViewLayout(view, currentParams)
                }
            }, 60) // Slightly longer delay for stability
        } catch (e: Exception) {
            Log.e(TAG, "Focus update failed", e)
        }
    }

    private fun toggleMinimize() {
        val view = floatingView ?: return
        val params = view.layoutParams as WindowManager.LayoutParams
        isMinimized = !isMinimized
        expandedRoot?.visibility = if (isMinimized) View.GONE else View.VISIBLE
        minimizedIcon?.visibility = if (isMinimized) View.VISIBLE else View.GONE

        if (isMinimized) {
            params.width = (48 * resources.displayMetrics.density).toInt()
            params.height = (48 * resources.displayMetrics.density).toInt()
        } else {
            params.width = expandedWidth
            params.height = expandedHeight
        }
        if (view.parent != null) windowManager.updateViewLayout(view, params)
    }

    private fun setupDragListener(view: View, params: WindowManager.LayoutParams) {
        view.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var initialTouchX = 0f
            private var initialTouchY = 0f

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        attemptClipboardCapture(true)
                        initialX = params.x
                        initialY = params.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = initialX + (event.rawX - initialTouchX).toInt()
                        params.y = initialY + (event.rawY - initialTouchY).toInt()
                        lastX = params.x
                        lastY = params.y
                        floatingView?.let { if (it.parent != null) windowManager.updateViewLayout(it, params) }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        getSharedPreferences("overlay_prefs", MODE_PRIVATE).edit()
                            .putInt("x", params.x).putInt("y", params.y).apply()
                        v.performClick()
                        return true
                    }
                }
                return false
            }
        })
    }

    private fun setupResizeListener(params: WindowManager.LayoutParams) {
        val view = floatingView ?: return
        val resizeHandle = view.findViewById<View>(R.id.resizeHandle) ?: return
        resizeHandle.setOnTouchListener(object : View.OnTouchListener {
            private var initialWidth = 0
            private var initialHeight = 0
            private var initialTouchX = 0f
            private var initialTouchY = 0f

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                if (isMinimized) return false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialWidth = params.width
                        initialHeight = params.height
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val newWidth = initialWidth + (event.rawX - initialTouchX).toInt()
                        val newHeight = initialHeight + (event.rawY - initialTouchY).toInt()
                        val density = resources.displayMetrics.density
                        if (newWidth > 150 * density) { params.width = newWidth; expandedWidth = newWidth }
                        if (newHeight > 200 * density) { params.height = newHeight; expandedHeight = newHeight }
                        floatingView?.let { if (it.parent != null) windowManager.updateViewLayout(it, params) }
                        return true
                    }
                    MotionEvent.ACTION_UP -> { v.performClick(); return true }
                }
                return false
            }
        })
    }

    private fun removeFloatingWindow() {
        floatingView?.let { if (it.parent != null) windowManager.removeView(it) }
        floatingView = null
        isFloatingWindowShowing = false
    }

    private fun moveToForeground() {
        val channelId = "clip_service"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Clipboard Manager", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val pendingIntent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Clipboard X-Manager")
            .setContentText("Neural Sync Active")
            .setSmallIcon(android.R.drawable.ic_menu_agenda)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        refreshHandler.removeCallbacks(autoRefreshRunnable)
        unregisterReceiver(receiver)
        removeFloatingWindow()
    }

    inner class ClipboardAdapter : BaseAdapter() {
        override fun getCount(): Int = clipHistory.size
        override fun getItem(position: Int): ClipboardHistoryManager.ClipItem = clipHistory[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: LayoutInflater.from(this@ClipboardService).inflate(R.layout.item_clipboard_history, parent, false)
            val item = getItem(position)
            view.findViewById<TextView>(R.id.textViewMessage).text = item.text
            view.findViewById<TextView>(R.id.textViewTime).text = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(item.timestamp))
            
            val btnFavorite = view.findViewById<ImageButton>(R.id.buttonFavorite)
            btnFavorite.setImageResource(if (item.isFavorite) R.drawable.ic_star else R.drawable.ic_star_border)
            btnFavorite.setOnClickListener {
                ClipboardHistoryManager.toggleFavorite(this@ClipboardService, item.id)
                // Refresh local list to update UI immediately
                refreshHistory()
            }

            view.findViewById<ImageButton>(R.id.buttonCopy).setOnClickListener {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Copied", item.text))
                Toast.makeText(this@ClipboardService, "Copied!", Toast.LENGTH_SHORT).show()
            }
            view.findViewById<ImageButton>(R.id.buttonShare).setOnClickListener {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, item.text)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(Intent.createChooser(intent, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            view.findViewById<ImageButton>(R.id.buttonRemove).setOnClickListener {
                clipHistory.removeAt(position)
                ClipboardHistoryManager.saveHistory(this@ClipboardService, clipHistory)
                notifyDataSetChanged()
            }
            // --- SYNC ON ITEM TOUCH ---
            view.setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_DOWN) {
                    attemptClipboardCapture(true)
                }
                false
            }
            return view
        }
    }
}
