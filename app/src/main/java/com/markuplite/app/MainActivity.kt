package com.markuplite.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.compose.foundation.border
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

class MainActivity : ComponentActivity() {
    private val vm: MarkupViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF1A237E))) {
                App(vm, onShare = { vm.share { startActivity(it) } })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.serviceEnabled = ScreenshotService.instance != null
    }

    private fun handleIntent(i: Intent?) {
        i ?: return
        if (i.getBooleanExtra(EXTRA_CAPTURED, false)) {
            CaptureHolder.take()?.let { vm.loadBitmap(it) }
            i.removeExtra(EXTRA_CAPTURED)
            return
        }
        if (i.getBooleanExtra(EXTRA_CAPTURE_FAILED, false)) {
            vm.message = "Screenshot failed (secure screens can't be captured). Try again."
            i.removeExtra(EXTRA_CAPTURE_FAILED)
        }
        val uri: Uri? = when (i.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> i.data
            else -> null
        }
        uri?.let { vm.loadImage(it) }
    }

    companion object {
        const val EXTRA_CAPTURED = "captured"
        const val EXTRA_CAPTURE_FAILED = "capture_failed"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(vm: MarkupViewModel, onShare: () -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { vm.loadImage(it) }
    }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    LaunchedEffect(vm.message) {
        vm.message?.let { snackbar.showSnackbar(it); vm.message = null }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Markup Lite", fontWeight = FontWeight.SemiBold) },
                actions = {
                    if (vm.base != null) {
                        IconButton(onClick = pick) { Icon(Icons.Default.Image, "Open image") }
                        IconButton(onClick = vm::undo, enabled = vm.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
                        IconButton(onClick = vm::redo, enabled = vm.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
                        IconButton(onClick = vm::saveToGallery) { Icon(Icons.Default.Save, "Save to gallery") }
                        IconButton(onClick = onShare) { Icon(Icons.Default.Share, "Share") }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { if (vm.base != null) BottomTools(vm) },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(Color(0xFFECEFF1))) {
            if (vm.base == null) {
                Column(
                    Modifier.align(Alignment.Center).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Quick markup", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "Launch this app (or its Quick Settings tile) to mark up the current screen, or open/share an image.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (!vm.serviceEnabled) {
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        Text(
                            "To auto-screenshot on launch: Settings > Accessibility > Installed apps > Markup Lite > turn on.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(onClick = {
                            ctx.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }) { Text("Enable auto-screenshot") }
                    }
                    Button(onClick = pick) { Text("Open image") }
                    OutlinedButton(onClick = vm::newBlank) { Text("Blank page") }
                }
            } else {
                MarkupCanvas(vm)
            }
        }
    }

    vm.editingTextId?.let { id ->
        val current = (vm.annotations.firstOrNull { it.id == id } as? TextBox)?.text ?: ""
        TextEditDialog(
            initial = current,
            onConfirm = { vm.finishEditText(it) },
            onCancel = { vm.finishEditText(null) },
        )
    }
}

@Composable
private fun TextEditDialog(initial: String, onConfirm: (String) -> Unit, onCancel: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Text") },
        text = {
            // With an S Pen, Samsung's handwriting-to-text works directly in this field.
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                placeholder = { Text("Type or write with S Pen") },
                minLines = 2,
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun BottomTools(vm: MarkupViewModel) {
    Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
            val sel = vm.selected
            if (sel != null) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Selected", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 8.dp))
                    if (sel is TextBox) {
                        IconButton(onClick = { vm.beginEditText(sel.id, isNew = false) }) { Icon(Icons.Default.Edit, "Edit text") }
                        TextButton(onClick = { vm.resizeSelectedText(0.85f) }) { Text("A−") }
                        TextButton(onClick = { vm.resizeSelectedText(1.18f) }) { Text("A+") }
                    }
                    IconButton(onClick = vm::deleteSelected) { Icon(Icons.Default.Delete, "Delete") }
                }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ToolChip(vm, Tool.Select, "Select", Icons.Default.OpenWith)
                ToolChip(vm, Tool.Highlight, "Highlight", Icons.Default.CropSquare)
                ToolChip(vm, Tool.Text, "Text", Icons.Default.TextFields)
                FilterChip(
                    selected = vm.penOnly,
                    onClick = { vm.penOnly = !vm.penOnly },
                    label = { Text("Pen only") },
                )
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PALETTE.forEach { c ->
                    val active = (vm.selected?.color ?: vm.color) == c
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(c))
                            .border(if (active) 3.dp else 1.dp, if (active) Color(0xFF1A237E) else Color(0x33000000), CircleShape)
                            .clickable { vm.setColorAndApply(c) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolChip(vm: MarkupViewModel, tool: Tool, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    FilterChip(
        selected = vm.tool == tool,
        onClick = { vm.tool = tool; if (tool != Tool.Select) vm.select(null) },
        label = { Text(label) },
        leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) },
    )
}
