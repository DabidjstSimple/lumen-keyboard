package com.lumen.keyboard

import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.util.Locale

/** One contact loaded from the device's address book. Never leaves the device. */
data class ContactEntry(val name: String, val number: String = "")

/**
 * Pure contact-name matching for the suggestion strip. A contact is suggested when one of
 * its name tokens starts with what the user is typing.
 */
object ContactSuggestions {

    fun suggest(
        prefix: String,
        contacts: List<ContactEntry>,
        limit: Int = 2,
        capitalize: Boolean = false
    ): List<String> {
        val p = prefix.trim().lowercase(Locale.US)
        if (p.isEmpty()) return emptyList()
        val full = ArrayList<String>()
        val token = ArrayList<String>()
        val seen = HashSet<String>()
        for (c in contacts) {
            val name = c.name.trim()
            if (name.isEmpty()) continue
            val lower = name.lowercase(Locale.US)
            if (!seen.add(lower)) continue
            val tokens = lower.split(Regex("\\s+"))
            val bucket = when {
                lower.startsWith(p) -> full
                tokens.any { t -> t.length > 1 && t.startsWith(p) } -> token
                else -> null
            } ?: continue
            bucket.add(name)
        }
        val out = ArrayList<String>()
        val chosen = HashSet<String>()
        for (source in listOf(full, token)) {
            for (name in source) {
                val key = name.lowercase(Locale.US)
                if (!chosen.add(key)) continue
                out.add(format(name, prefix, capitalize))
                if (out.size >= limit) return out
            }
        }
        return out
    }

    private fun format(name: String, typed: String, capitalize: Boolean): String {
        if (typed.length >= 2 && typed == typed.uppercase(Locale.US)) return name.uppercase(Locale.US)
        if (capitalize || name.first().isUpperCase()) return name
        return name.split(" ").joinToString(" ") { part ->
            if (part.isEmpty()) part else part.substring(0, 1).uppercase(Locale.US) + part.substring(1)
        }
    }
}

/** Reads contact names from the address book, only after the user has granted permission. */
object ContactReader {

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun load(context: Context, limit: Int = 400): List<ContactEntry> {
        if (!hasPermission(context)) return emptyList()
        val out = ArrayList<ContactEntry>()
        val seen = HashSet<String>()
        runCatching {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext() && out.size < limit) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    if (name.isEmpty()) continue
                    val number = if (numberIdx >= 0) cursor.getString(numberIdx)?.trim().orEmpty() else ""
                    val key = name.lowercase(Locale.US) + "|" + number
                    if (seen.add(key)) out.add(ContactEntry(name, number))
                }
            }
        }
        return out
    }
}
