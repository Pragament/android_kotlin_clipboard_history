package com.example.clipboardmanager

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.IntentFilter
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Edit
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.clipboardmanager.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val TAG = "AppLaunch"

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            Log.d(TAG, "App Launch Started")
            super.onCreate(savedInstanceState)
            enableEdgeToEdge()
            
            setContent {
                ClipboardManagerTheme(darkTheme = true) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = DarkBg
                    ) {
                        ClipboardManagerScreen()
                    }
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "FATAL CRASH: ${t.message}", t)
            Toast.makeText(this, "Crash: ${t.javaClass.simpleName}", Toast.LENGTH_LONG).show()
            throw t
        }
    }
}

@Composable
fun ClipboardManagerScreen() {
    val context = LocalContext.current
    var showPermissionDialog by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<ClipboardHistoryManager.ClipItem?>(null) }

    // Observe history directly from the Flow for instant, reactive updates
    val history by ClipboardHistoryManager.historyFlow.collectAsStateWithLifecycle()

    // Initialize history once if needed
    LaunchedEffect(Unit) {
        ClipboardHistoryManager.getHistory(context)
    }

    // Synchronize with broadcast
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == "com.example.clipboardmanager.REFRESH_HISTORY") {
                    // Trigger a re-read which will update the Flow
                    ClipboardHistoryManager.getHistory(context!!)
                }
            }
        }
        val filter = IntentFilter("com.example.clipboardmanager.REFRESH_HISTORY")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
        onDispose { context.unregisterReceiver(receiver) }
    }

    val lifecycleOwner = LocalContext.current as LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Refresh on resume to ensure we are in sync with background changes
                ClipboardHistoryManager.getHistory(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (showPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionDialog = false },
            title = { Text(stringResource(R.string.overlay_permission_title), color = Color.White) },
            text = { Text(stringResource(R.string.overlay_permission_message), color = Color.White.copy(alpha = 0.7f)) },
            confirmButton = {
                TextButton(onClick = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    context.startActivity(intent)
                    showPermissionDialog = false
                }) {
                    Text(stringResource(R.string.overlay_permission_button), color = NeonCyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionDialog = false }) {
                    Text(stringResource(R.string.cancel), color = NeonRed)
                }
            },
            containerColor = DarkBg,
            shape = RoundedCornerShape(24.dp)
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.clear_history_confirm_title), color = Color.White) },
            text = { Text(stringResource(R.string.clear_history_confirm_message), color = Color.White.copy(alpha = 0.7f)) },
            confirmButton = {
                TextButton(onClick = {
                    ClipboardHistoryManager.clearHistory(context)
                    showClearConfirm = false
                }) {
                    Text(stringResource(R.string.delete), color = NeonRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(R.string.cancel), color = Color.White)
                }
            },
            containerColor = DarkBg,
            shape = RoundedCornerShape(24.dp)
        )
    }
    
    if (editingItem != null) {
        var text by remember { mutableStateOf(editingItem?.text ?: "") }
        AlertDialog(
            onDismissRequest = { editingItem = null },
            title = { Text(stringResource(R.string.edit_entry), color = Color.White) },
            text = {
                TextField(
                    value = text,
                    onValueChange = { text = it },
                    colors = TextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedContainerColor = GlassWhite,
                        unfocusedContainerColor = GlassWhite.copy(alpha = 0.05f)
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    editingItem?.let {
                        ClipboardHistoryManager.updateItemText(context, it.id, text)
                    }
                    editingItem = null
                }) {
                    Text(stringResource(R.string.save), color = NeonCyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingItem = null }) {
                    Text(stringResource(R.string.cancel), color = Color.White)
                }
            },
            containerColor = DarkBg,
            shape = RoundedCornerShape(24.dp)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .statusBarsPadding()
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Futuristic Title
        Text(
            text = "CLIPBOARD",
            style = MaterialTheme.typography.headlineLarge.copy(
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 8.sp,
                color = NeonCyan
            )
        )
        Text(
            text = "X-MANAGER",
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Light,
                letterSpacing = 4.sp,
                color = Color.White.copy(alpha = 0.7f)
            )
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Optional Floating Window Control
        ActionButtons(context) {
            showPermissionDialog = true
        }
        
        Spacer(modifier = Modifier.height(24.dp))
        
        // History Section Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "HISTORY",
                color = NeonCyan,
                style = MaterialTheme.typography.labelLarge,
                letterSpacing = 2.sp
            )
            if (history.isNotEmpty()) {
                TextButton(onClick = { showClearConfirm = true }) {
                    Text(stringResource(R.string.clear_history), color = NeonRed, style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            if (history.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.history_empty),
                        color = Color.White.copy(alpha = 0.3f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(history, key = { it.id }) { item ->
                        HistoryItemView(item, context, onEdit = { editingItem = item })
                    }
                }
            }
        }
        
        Spacer(modifier = Modifier.height(16.dp))
        
        InfoCard()
        
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
fun HistoryItemView(item: ClipboardHistoryManager.ClipItem, context: Context, onEdit: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = GlassWhite.copy(alpha = 0.1f)),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.text,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    ClipboardHistoryManager.toggleFavorite(context, item.id)
                }) {
                    Icon(
                        if (item.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "Favorite",
                        tint = if (item.isFavorite) NeonCyan else Color.White.copy(alpha = 0.4f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = SimpleDateFormat("MMM dd, HH:mm:ss", Locale.getDefault()).format(Date(item.timestamp)),
                    color = Color.White.copy(alpha = 0.4f),
                    style = MaterialTheme.typography.labelSmall
                )
                Row {
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit", tint = NeonCyan, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Copied", item.text))
                        Toast.makeText(context, "Copied!", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy", tint = NeonCyan, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, item.text)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share"))
                    }) {
                        Icon(Icons.Default.Share, contentDescription = "Share", tint = NeonCyan, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = {
                        val currentHistory = ClipboardHistoryManager.getHistory(context)
                        val updated = currentHistory.filter { it.id != item.id }
                        ClipboardHistoryManager.saveHistory(context, updated)
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = NeonRed, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun ActionButtons(context: android.content.Context, onPermissionMissing: () -> Unit = {}) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Button(
            onClick = {
                if (Settings.canDrawOverlays(context)) {
                    val intent = Intent(context, ClipboardService::class.java).apply {
                        action = "com.example.clipboardmanager.SHOW_WINDOW"
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(intent)
                    } else {
                        context.startService(intent)
                    }
                } else {
                    onPermissionMissing()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan)
        ) {
            Text("LAUNCH FLOATING INTERFACE", color = Color.Black, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        }

        Spacer(modifier = Modifier.height(16.dp))

        OutlinedButton(
            onClick = {
                val intent = Intent(context, ClipboardService::class.java).apply {
                    action = "com.example.clipboardmanager.STOP_SERVICE"
                }
                context.startService(intent)
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, NeonRed.copy(alpha = 0.5f))
        ) {
            Text("TERMINATE SERVICE", color = NeonRed, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
fun InfoCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = GlassWhite.copy(alpha = 0.05f)),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text("PROTOCOL:", color = NeonCyan, style = MaterialTheme.typography.labelSmall, letterSpacing = 2.sp)
            Spacer(modifier = Modifier.height(8.dp))
            InstructionItem("1. LONG-PRESS text in any application")
            InstructionItem("2. SELECT 'Copy & Save' or 'Share'")
            InstructionItem("3. ACCESS history via app or floating window")
        }
    }
}

@Composable
fun InstructionItem(text: String) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.5f),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(vertical = 2.dp)
    )
}
