package com.whispercppdemo.overlay

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Types the dictated text into whatever text field has focus, in any app, without replacing the keyboard you use
 * (Samsung keyboard, Gboard, SwiftKey, ...). It only reads the focused field to put the text at the cursor; it does
 * not log, store or send anything. It is turned on by the user in Android's Accessibility settings.
 */
class DictationAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) {
            instance = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    private fun focusedField(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        return if (node != null && node.isEditable) node else null
    }

    /** True when a text field is focused right now. */
    fun hasFocusedField(): Boolean = focusedField() != null

    /** Inserts [text] at the cursor of the focused field (replacing a selection). Returns false if that was not possible. */
    fun insert(text: String): Boolean {
        val node = focusedField() ?: return false
        val existing = if (node.isShowingHintText) "" else node.text?.toString() ?: ""
        var start = node.textSelectionStart
        var end = node.textSelectionEnd
        if (start < 0 || end < 0 || start > existing.length || end > existing.length) {
            start = existing.length
            end = existing.length
        }
        val from = minOf(start, end)
        val to = maxOf(start, end)
        val before = existing.substring(0, from)
        val after = existing.substring(to)
        val lead = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
        val inserted = lead + text
        val newText = before + inserted + after
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
        }
        val done = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (done) {
            val cursor = from + inserted.length
            val selection = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection)
            // Some apps ignore SET_TEXT silently; check, and fall back to paste.
            node.refresh()
            val now = node.text?.toString() ?: ""
            if (now.contains(text)) {
                return true
            }
        }
        return pasteInstead(node, inserted)
    }

    /** Replaces the text inserted last ([old]) with [replacement] (the "Use raw" button). */
    fun replaceLast(old: String, replacement: String): Boolean {
        val node = focusedField() ?: return false
        val existing = node.text?.toString() ?: return false
        val at = existing.lastIndexOf(old)
        if (at < 0) {
            return false
        }
        val newText = existing.substring(0, at) + replacement + existing.substring(at + old.length)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
        }
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return false
        }
        val cursor = at + replacement.length
        val selection = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor)
        }
        node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection)
        return true
    }

    /** Fallback for fields that ignore SET_TEXT: put the text on the clipboard and paste it. */
    private fun pasteInstead(node: AccessibilityNodeInfo, text: String): Boolean {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Whisper Live", text))
        return node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    companion object {
        @Volatile var instance: DictationAccessibilityService? = null
            private set
    }
}
