package com.paulscode.keyvaluecopy.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle

/**
 * Clipboard copy with auto-clear parity with the web app: sensitive values are
 * marked so they don't surface in clipboard previews/history, and cleared after a
 * delay if they're still the current clip.
 */
object Clipboard {
    private fun manager(context: Context): ClipboardManager =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    fun copySensitive(context: Context, text: String, label: String = "value") {
        val clip = ClipData.newPlainText(label, text).apply {
            // Keep secrets out of clipboard previews / history where supported (13+).
            description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
        }
        manager(context).setPrimaryClip(clip)
    }

    /** Clear the clipboard only if it still holds [text] (don't nuke a later copy). */
    fun clearIfMatches(context: Context, text: String) {
        val cm = manager(context)
        val current = cm.primaryClip?.getItemAt(0)?.text?.toString()
        if (current == text) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                cm.clearPrimaryClip()
            } else {
                cm.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }
}
