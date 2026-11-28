package com.peihua.touchmonitor.adblock

import com.peihua.touchmonitor.model.AdBlockRule

data class AdBlockNodeSnapshot(
    val viewId: String?,
    val text: String?,
    val contentDescription: String?,
    val className: String?,
    val isClickable: Boolean,
)

object AdBlockMatcher {
    fun matches(rule: AdBlockRule, packageName: String, node: AdBlockNodeSnapshot): Boolean {
        if (!rule.enabled) return false
        if (rule.packageNames.isNotEmpty() && packageName !in rule.packageNames) return false

        var hasCondition = false
        if (rule.viewIds.isNotEmpty()) {
            hasCondition = true
            val viewId = node.viewId ?: return false
            if (rule.viewIds.none { matchesViewId(it, viewId) }) return false
        }
        if (rule.texts.isNotEmpty()) {
            hasCondition = true
            val text = node.text ?: return false
            if (rule.texts.none { text.contains(it, ignoreCase = true) }) return false
        }
        if (rule.contentDescriptions.isNotEmpty()) {
            hasCondition = true
            val description = node.contentDescription ?: return false
            if (rule.contentDescriptions.none { description.contains(it, ignoreCase = true) }) return false
        }
        if (rule.classNames.isNotEmpty()) {
            hasCondition = true
            val className = node.className ?: return false
            if (rule.classNames.none { matchesClassName(it, className) }) return false
        }
        return hasCondition
    }

    private fun matchesViewId(expected: String, actual: String): Boolean {
        if (expected == actual) return true
        val expectedName = expected.substringAfterLast('/')
        val actualName = actual.substringAfterLast('/')
        if (expectedName.isEmpty() || expectedName != actualName) return false
        return actual.endsWith(":id/$expectedName") || actual.endsWith("/id/$expectedName")
    }

    private fun matchesClassName(expected: String, actual: String): Boolean {
        if (expected == actual) return true
        return expected.substringAfterLast('.') == actual.substringAfterLast('.')
    }
}
