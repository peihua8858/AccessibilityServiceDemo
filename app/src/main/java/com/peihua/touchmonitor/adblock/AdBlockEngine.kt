package com.peihua.touchmonitor.adblock

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.peihua.touchmonitor.model.AdBlockAction
import com.peihua.touchmonitor.model.AdBlockRule
import com.peihua.touchmonitor.model.AdBlockRuleSet

class AdBlockEngine(private val service: AccessibilityService) {
    @Volatile
    private var ruleSet = AdBlockRuleSet()
    private var lastScanAt = 0L
    private val lastActionAt = HashMap<String, Long>()

    fun updateRules(newRuleSet: AdBlockRuleSet) {
        ruleSet = newRuleSet
        lastActionAt.clear()
    }

    fun clear() {
        ruleSet = AdBlockRuleSet()
        lastActionAt.clear()
    }

    fun onAccessibilityEvent(packageName: CharSequence?) {
        if (!ruleSet.enabled) return
        val currentPackage = packageName?.toString().orEmpty()
        if (currentPackage.isEmpty() || currentPackage == service.packageName) return
        val rules = ruleSet.rules.filter { rule ->
            rule.enabled && (rule.packageNames.isEmpty() || currentPackage in rule.packageNames)
        }
        if (rules.isEmpty()) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastScanAt < SCAN_INTERVAL_MS) return
        lastScanAt = now

        runCatching {
            val root = service.rootInActiveWindow ?: return@runCatching
            if (root.packageName?.toString() != currentPackage) {
                recycle(root)
                return@runCatching
            }
            scanAndAct(root, currentPackage, rules, now)
        }.onFailure {
            Log.w(TAG, "Failed to process ad rules", it)
        }
    }

    private fun scanAndAct(
        root: AccessibilityNodeInfo,
        packageName: String,
        rules: List<AdBlockRule>,
        now: Long,
    ) {
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        val visited = ArrayList<AccessibilityNodeInfo>()
        pending.addLast(root)
        try {
            var count = 0
            while (pending.isNotEmpty() && count < MAX_NODES) {
                val node = pending.removeFirst()
                visited.add(node)
                count++
                if (!node.isVisibleToUser) continue

                val snapshot = AdBlockNodeSnapshot(
                    viewId = node.viewIdResourceName?.toString(),
                    text = node.text?.toString(),
                    contentDescription = node.contentDescription?.toString(),
                    className = node.className?.toString(),
                    isClickable = node.isClickable,
                )
                for (rule in rules) {
                    if (!AdBlockMatcher.matches(rule, packageName, snapshot)) continue
                    val previous = lastActionAt[rule.id] ?: 0L
                    if (now - previous < rule.cooldownMillis) continue
                    if (performAction(rule, node)) {
                        lastActionAt[rule.id] = now
                        return
                    }
                }

                for (index in 0 until node.childCount) {
                    node.getChild(index)?.let(pending::addLast)
                }
            }
        } finally {
            visited.forEach(::recycle)
            pending.forEach(::recycle)
        }
    }

    private fun performAction(rule: AdBlockRule, node: AccessibilityNodeInfo): Boolean {
        val action = when (rule.action) {
            AdBlockAction.CLICK -> AccessibilityNodeInfo.ACTION_CLICK
            AdBlockAction.LONG_CLICK -> AccessibilityNodeInfo.ACTION_LONG_CLICK
        }
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < MAX_PARENT_DEPTH) {
            val target = current ?: break
            if (target.isVisibleToUser && target.isClickable && target.performAction(action)) {
                return true
            }
            if (!rule.clickParentIfNeeded) break
            current = target.parent
            depth++
        }
        return false
    }

    private fun recycle(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            node.recycle()
        }
    }

    private companion object {
        const val TAG = "AdBlockEngine"
        const val SCAN_INTERVAL_MS = 250L
        const val MAX_NODES = 400
        const val MAX_PARENT_DEPTH = 4
    }
}
