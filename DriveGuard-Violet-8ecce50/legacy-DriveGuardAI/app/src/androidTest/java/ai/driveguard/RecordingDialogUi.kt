package ai.driveguard

import android.app.UiAutomation
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.fail

internal class RecordingDialogUi(private val ui: UiAutomation) {
    fun click(text: String, ignoreCase: Boolean = false) = awaitNode(text, click = true, ignoreCase = ignoreCase)

    fun enterText(value: String) {
        val deadline = SystemClock.elapsedRealtime() + 45_000
        while (SystemClock.elapsedRealtime() < deadline) {
            val root = ui.rootInActiveWindow
            if (root != null && setText(root, value)) return
            SystemClock.sleep(200)
        }
        fail("UI did not display an editable field")
    }

    private fun setText(node: AccessibilityNodeInfo, value: String): Boolean {
        if (node.isEditable && node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            })) return true
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            if (setText(child, value)) return true
        }
        return false
    }

    fun awaitNode(label: String, prefix: Boolean = false, click: Boolean = false, ignoreCase: Boolean = false) {
        val deadline = SystemClock.elapsedRealtime() + 60_000
        while (SystemClock.elapsedRealtime() < deadline) {
            val root = ui.rootInActiveWindow
            if (root != null && visit(root, label, prefix, click, ignoreCase)) return
            SystemClock.sleep(200)
        }
        fail("UI did not display or activate: $label")
    }

    private fun visit(node: AccessibilityNodeInfo, label: String, prefix: Boolean, click: Boolean, ignoreCase: Boolean): Boolean {
        val matches = listOfNotNull(node.text, node.contentDescription).any {
            val text = it.toString()
            if (prefix) text.startsWith(label, ignoreCase) else text.equals(label, ignoreCase)
        }
        if (matches) {
            if (!click) return true
            var target: AccessibilityNodeInfo? = node
            while (target != null) {
                if (target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                target = target.parent
            }
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            if (visit(child, label, prefix, click, ignoreCase)) return true
        }
        return false
    }
}
