package com.markuplite.app

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

class MarkupViewModel(app: Application) : AndroidViewModel(app) {

    var base by mutableStateOf<Bitmap?>(null); private set
    var annotations by mutableStateOf<List<Annotation>>(emptyList()); private set
    var selectedId by mutableStateOf<Long?>(null); private set
    var tool by mutableStateOf(Tool.Highlight)
    var color by mutableStateOf(PALETTE[0])
    var penOnly by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var editingTextId by mutableStateOf<Long?>(null); private set
    private var editingIsNew = false
    var stylusSeen = false
    /** Bumped whenever a new image is loaded so the canvas re-fits it to the screen. */
    var imageGeneration by mutableStateOf(0); private set

    private val undoStack = ArrayDeque<List<Annotation>>()
    private val redoStack = ArrayDeque<List<Annotation>>()
    private var nextId = 1L
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set

    val selected: Annotation? get() = annotations.firstOrNull { it.id == selectedId }

    fun newId() = nextId++

    // ---- image loading -------------------------------------------------------------------

    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                runCatching { decode(uri) }.getOrNull()
            }
            if (bmp == null) message = "Couldn't open that image" else installBase(bmp)
        }
    }

    fun loadBitmap(bmp: Bitmap) = installBase(bmp)

    var serviceEnabled by mutableStateOf(false)

    fun newBlank() {
        val bmp = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(android.graphics.Color.WHITE)
        installBase(bmp)
    }

    private fun installBase(bmp: Bitmap) {
        base = bmp
        annotations = emptyList()
        selectedId = null
        undoStack.clear(); redoStack.clear(); syncUndoFlags()
        imageGeneration++
    }

    private fun decode(uri: Uri): Bitmap {
        val src = ImageDecoder.createSource(getApplication<Application>().contentResolver, uri)
        return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > MAX_SIDE) {
                val s = MAX_SIDE.toFloat() / longest
                decoder.setTargetSize((info.size.width * s).toInt(), (info.size.height * s).toInt())
            }
        }
    }

    // ---- edits (each commit() is one undo step) ------------------------------------------

    /** Call once before a gesture that mutates annotations (drag, resize, delete...). */
    fun commit() {
        undoStack.addLast(annotations)
        if (undoStack.size > 100) undoStack.removeFirst()
        redoStack.clear()
        syncUndoFlags()
    }

    /** Replace the list without creating an undo step (used while dragging). */
    fun set(list: List<Annotation>) { annotations = list }

    fun add(a: Annotation, selectIt: Boolean = true) {
        commit()
        annotations = annotations + a
        if (selectIt) selectedId = a.id
    }

    fun select(id: Long?) { selectedId = id }

    fun beginEditText(id: Long, isNew: Boolean) {
        editingTextId = id
        editingIsNew = isNew
    }

    /** Close the text editor. Blank text removes the box (a brand-new one leaves no undo step). */
    fun finishEditText(text: String?) {
        val id = editingTextId ?: return
        editingTextId = null
        val blank = text == null || text.isBlank()
        if (editingIsNew) {
            if (blank) { undo(); redoStack.clear(); syncUndoFlags() }
            else annotations = annotations.map { if (it.id == id && it is TextBox) it.copy(text = text!!) else it }
        } else if (text != null) {
            if (blank) delete(id) else if ((annotations.firstOrNull { it.id == id } as? TextBox)?.text != text) updateText(id, text)
        }
    }

    fun delete(id: Long) {
        commit()
        annotations = annotations.filterNot { it.id == id }
        if (selectedId == id) selectedId = null
    }

    fun deleteSelected() { selectedId?.let { delete(it) } }

    fun updateText(id: Long, text: String) {
        commit()
        annotations = annotations.map { if (it.id == id && it is TextBox) it.copy(text = text) else it }
    }

    fun setColorAndApply(c: Int) {
        color = c
        val sel = selected ?: return
        commit()
        annotations = annotations.map {
            if (it.id != sel.id) it else when (it) {
                is HighlightBox -> it.copy(color = c)
                is TextBox -> it.copy(color = c)
            }
        }
    }

    fun resizeSelectedText(factor: Float) {
        val sel = selected as? TextBox ?: return
        commit()
        annotations = annotations.map {
            if (it.id == sel.id && it is TextBox) it.copy(sizePx = (it.sizePx * factor).coerceIn(10f, 400f)) else it
        }
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(annotations)
        annotations = prev
        if (selected == null) selectedId = null
        syncUndoFlags()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(annotations)
        annotations = next
        if (selected == null) selectedId = null
        syncUndoFlags()
    }

    private fun syncUndoFlags() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    // ---- export --------------------------------------------------------------------------

    fun saveToGallery() {
        val b = base ?: return
        val list = annotations
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val out = Renderer.export(b, list)
                    val resolver = getApplication<Application>().contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, "markup_${System.currentTimeMillis()}.png")
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/MarkupLite")
                    }
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
                    resolver.openOutputStream(uri)!!.use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    out.recycle()
                }.isSuccess
            }
            message = if (ok) "Saved to Pictures/MarkupLite" else "Save failed"
        }
    }

    fun share(launch: (Intent) -> Unit) {
        val b = base ?: return
        val list = annotations
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val ctx = getApplication<Application>()
                    val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
                    dir.listFiles()?.forEach { it.delete() }
                    val f = File(dir, "markup_${System.currentTimeMillis()}.png")
                    val out = Renderer.export(b, list)
                    f.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    out.recycle()
                    FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                }.getOrNull()
            }
            if (uri == null) { message = "Share failed"; return@launch }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            launch(Intent.createChooser(send, "Share markup").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
    }

    companion object { const val MAX_SIDE = 4096 }
}
