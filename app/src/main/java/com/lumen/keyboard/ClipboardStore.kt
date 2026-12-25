package com.lumen.keyboard

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * One clipboard entry. Text clips keep [text]; image clips and screenshots keep a private
 * file in [imagePath]. [kind] is a [ClipKind] name so phone numbers, addresses and links can
 * be shown with a friendly icon.
 */
data class Clip(
    val text: String,
    val pinned: Boolean,
    val time: Long,
    val kind: String = ClipKind.TEXT.name,
    val imagePath: String? = null,
    val screenshot: Boolean = false,
    val mime: String = ""
) {
    val isImage: Boolean get() = imagePath != null || kind == ClipKind.IMAGE.name

    /** Unique identity for pin/delete/bookkeeping. */
    fun key(): String = imagePath ?: text

    /** Text used on clip cards and in the suggestion strip. */
    fun displayText(): String {
        val k = runCatching { ClipKind.valueOf(kind) }.getOrDefault(ClipKind.TEXT)
        return ClipDetector.typeLabel(k, text, screenshot)
    }
}

/**
 * On-device clipboard history. Nothing is uploaded and incognito mode pauses capture.
 * Pinned clips survive trimming and expiry; at most 20 clips are kept.
 * Sensitive clips (passwords, one-time codes, card numbers) are never stored.
 */
class ClipboardStore(context: Context) {

    private val appContext = context.applicationContext
    private val sp = appContext.getSharedPreferences("lumen_clips", Context.MODE_PRIVATE)
    private val items = mutableListOf<Clip>()
    private val clipDir: File get() = File(appContext.filesDir, "clips")

    init {
        load()
    }

    /** All clips, newest first, dropping non-pinned clips older than [expiryMinutes]. */
    fun all(expiryMinutes: Int = 0): List<Clip> {
        if (prune(expiryMinutes)) save()
        return items.sortedWith(compareByDescending<Clip> { it.pinned }.thenByDescending { it.time })
    }

    fun recent(expiryMinutes: Int, limit: Int = 1): List<Clip> = all(expiryMinutes).take(limit)

    /** Stores a text clip. Returns false for empty, huge or sensitive values. */
    fun capture(raw: String, detectInfo: Boolean = true): Boolean {
        val text = raw.trim()
        if (text.isEmpty() || text.length > 4000) return false
        if (ClipDetector.looksSensitive(text)) return false
        val kind = if (detectInfo) ClipDetector.detect(text).name else ClipKind.TEXT.name
        val existing = items.firstOrNull { !it.isImage && it.text == text }
        items.removeAll { !it.isImage && it.text == text }
        items.add(0, Clip(text, existing?.pinned ?: false, System.currentTimeMillis(), kind))
        trim()
        save()
        return true
    }

    /**
     * Copies an image clip or screenshot into private app storage so it stays available
     * after the clipboard changes. Safe to call off the main thread.
     */
    fun captureImage(resolver: ContentResolver, uri: Uri, mime: String, screenshot: Boolean): Boolean {
        val dir = clipDir
        if (!dir.exists() && !dir.mkdirs()) return false
        val file = File(dir, "clip_${System.currentTimeMillis()}.img")
        val ok = runCatching {
            var copied = 0L
            resolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n <= 0) break
                        copied += n
                        if (copied > MAX_IMAGE_BYTES) break
                        out.write(buffer, 0, n)
                    }
                }
            } ?: return false
            copied in 1..MAX_IMAGE_BYTES && file.length() > 0L
        }.getOrDefault(false)
        if (!ok) {
            runCatching { file.delete() }
            return false
        }
        items.add(
            0,
            Clip(
                text = "",
                pinned = false,
                time = System.currentTimeMillis(),
                kind = ClipKind.IMAGE.name,
                imagePath = file.absolutePath,
                screenshot = screenshot,
                mime = mime
            )
        )
        trim()
        save()
        return true
    }

    fun togglePin(clip: Clip) {
        val index = items.indexOfFirst { it.key() == clip.key() }
        if (index < 0) return
        val old = items[index]
        items[index] = old.copy(pinned = !old.pinned)
        save()
    }

    fun remove(clip: Clip) {
        val removed = items.filter { it.key() == clip.key() }
        if (items.removeAll { it.key() == clip.key() }) {
            removed.forEach { deleteFile(it) }
            save()
        }
    }

    fun clear() {
        items.forEach { deleteFile(it) }
        items.clear()
        save()
    }

    private fun prune(expiryMinutes: Int): Boolean {
        if (expiryMinutes <= 0) return false
        val cutoff = System.currentTimeMillis() - expiryMinutes * 60_000L
        val expired = items.filter { !it.pinned && it.time < cutoff }
        if (expired.isEmpty()) return false
        items.removeAll(expired)
        expired.forEach { deleteFile(it) }
        return true
    }

    private fun trim() {
        while (items.size > MAX_ITEMS) {
            val dropIndex = items.indexOfLast { !it.pinned }
            if (dropIndex < 0) break
            deleteFile(items.removeAt(dropIndex))
        }
    }

    private fun deleteFile(clip: Clip) {
        val path = clip.imagePath ?: return
        runCatching { File(path).delete() }
    }

    private fun load() {
        items.clear()
        val raw = sp.getString("items", null) ?: return
        runCatching {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val text = obj.optString("text")
                val imagePath = obj.optString("image_path").takeIf { it.isNotEmpty() }
                if (text.isNotEmpty() || (imagePath != null && File(imagePath).exists())) {
                    items.add(
                        Clip(
                            text = text,
                            pinned = obj.optBoolean("pinned", false),
                            time = obj.optLong("time", 0L),
                            kind = obj.optString("kind", ClipKind.TEXT.name),
                            imagePath = imagePath,
                            screenshot = obj.optBoolean("screenshot", false),
                            mime = obj.optString("mime", "")
                        )
                    )
                }
            }
        }
    }

    private fun save() {
        val array = JSONArray()
        for (clip in items) {
            val obj = JSONObject()
                .put("text", clip.text)
                .put("pinned", clip.pinned)
                .put("time", clip.time)
                .put("kind", clip.kind)
                .put("screenshot", clip.screenshot)
                .put("mime", clip.mime)
            if (clip.imagePath != null) obj.put("image_path", clip.imagePath)
            array.put(obj)
        }
        sp.edit().putString("items", array.toString()).apply()
    }

    companion object {
        const val MAX_ITEMS = 20
        const val MAX_IMAGE_BYTES = 8L * 1024 * 1024
    }
}
