package com.akshaya.akshaya

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Lets AKSHAYA operate other apps (tap, scroll, type, go back) when the user asks. */
class AkshayaAccessibilityService : AccessibilityService() {

    companion object {
        var instance: AkshayaAccessibilityService? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun perform(action: String, text: String?): String = when (action) {
        "back" -> done(performGlobalAction(GLOBAL_ACTION_BACK), "Went back.")
        "home" -> done(performGlobalAction(GLOBAL_ACTION_HOME), "Went home.")
        "recents" -> done(performGlobalAction(GLOBAL_ACTION_RECENTS), "Opened recent apps.")
        "notifications" -> done(performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS), "Opened notifications.")
        "quicksettings" -> done(performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS), "Opened quick settings.")
        "screenshot" ->
            if (Build.VERSION.SDK_INT >= 28)
                done(performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT), "Took a screenshot.")
            else "Screenshots are not supported on this Android version."
        "scrollDown" -> scroll(true)
        "scrollUp" -> scroll(false)
        "click" -> click(text ?: "")
        "type" -> type(text ?: "")
        "read" -> readScreen()
        else -> "I do not know that action."
    }

    private fun done(ok: Boolean, msg: String) = if (ok) msg else "That did not work."

    private fun find(n: AccessibilityNodeInfo?, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (n == null) return null
        if (pred(n)) return n
        for (i in 0 until n.childCount) {
            val r = find(n.getChild(i), pred)
            if (r != null) return r
        }
        return null
    }

    private fun click(label: String): String {
        val root = rootInActiveWindow ?: return "I cannot see the screen right now."
        val nodes = root.findAccessibilityNodeInfosByText(label)
        for (n in nodes) {
            var cur: AccessibilityNodeInfo? = n
            while (cur != null) {
                if (cur.isClickable) {
                    cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    return "Tapped $label."
                }
                cur = cur.parent
            }
        }
        return "I could not find $label on the screen."
    }

    private fun type(text: String): String {
        val root = rootInActiveWindow ?: return "I cannot see the screen right now."
        val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: find(root) { it.isEditable }
            ?: return "I could not find a text box."
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return "Typed it."
    }

    private fun scroll(forward: Boolean): String {
        val root = rootInActiveWindow ?: return "I cannot see the screen right now."
        val node = find(root) { it.isScrollable } ?: return "There is nothing to scroll here."
        node.performAction(
            if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        )
        return if (forward) "Scrolled down." else "Scrolled up."
    }

    private fun collect(n: AccessibilityNodeInfo?, sb: StringBuilder) {
        if (n == null || sb.length > 600) return
        val t = n.text
        if (t != null && t.isNotBlank()) sb.append(t).append(". ")
        for (i in 0 until n.childCount) collect(n.getChild(i), sb)
    }

    private fun readScreen(): String {
        val sb = StringBuilder()
        collect(rootInActiveWindow, sb)
        return if (sb.isBlank()) "I cannot read anything on this screen." else sb.toString().trim()
    }
}
