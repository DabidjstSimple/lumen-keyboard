package com.lumen.keyboard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Clip(val text: String, val pinned: Boolean, val time: Long)

/**
 * On-device clipboard history. Nothing is uploaded and incognito mode pauses capture.
 * Pinned clips survive trimming; at most 20 clips are kept.
 */
class ClipboardStore(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences("lumen_clips", Context.MODE_PRIVATE)
    private val items = mutableListOf<Clip>()

    init {
        load()
    }

    fun all(): List<Clip> =
        items.sortedWith(compareByDescending<Clip> { it.pinned }.thenByDescending { it.time })

    fun capture(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty() || text.length > 4000) return false
        val existing = items.firstOrNull { it.text == text }
        items.removeAll { it.text == text }
        items.add(0, Clip(text, existing?.pinned ?: false, System.currentTimeMillis()))
        while (items.size > MAX_ITEMS) {
            val dropIndex = items.indexOfLast { !it.pinned }
            if (dropIndex < 0) break
            items.removeAt(dropIndex)
        }
        save()
        return true
    }

    fun togglePin(clip: Clip) {
        val index = items.indexOfFirst { it.text == clip.text }
        if (index < 0) return
        val old = items[index]
        items[index] = old.copy(pinned = !old.pinned)
        save()
    }

    fun remove(clip: Clip) {
        if (items.removeAll { it.text == clip.text }) save()
    }

    fun clear() {
        items.clear()
        save()
    }

    private fun load() {
        items.clear()
        val raw = sp.getString("items", null) ?: return
        runCatching {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val text = obj.optString("text")
                if (text.isNotEmpty()) {
                    items.add(Clip(text, obj.optBoolean("pinned", false), obj.optLong("time", 0L)))
                }
            }
        }
    }

    private fun save() {
        val array = JSONArray()
        for (clip in items) {
            array.put(
                JSONObject()
                    .put("text", clip.text)
                    .put("pinned", clip.pinned)
                    .put("time", clip.time)
            )
        }
        sp.edit().putString("items", array.toString()).apply()
    }

    companion object {
        const val MAX_ITEMS = 20
    }
}
