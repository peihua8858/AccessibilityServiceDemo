package com.peihua.touchmonitor.adblock

import com.peihua.touchmonitor.model.AdBlockRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockMatcherTest {
    private val baseNode = AdBlockNodeSnapshot(
        viewId = "com.example:id/ad_close",
        text = "跳过广告",
        contentDescription = "关闭广告",
        className = "android.widget.Button",
        isClickable = true,
    )

    @Test
    fun packageFilterRejectsOtherApps() {
        val rule = rule(packageNames = listOf("com.example"), texts = listOf("跳过"))

        assertTrue(AdBlockMatcher.matches(rule, "com.example", baseNode))
        assertFalse(AdBlockMatcher.matches(rule, "com.other", baseNode))
    }

    @Test
    fun textMatchingIsCaseInsensitiveContains() {
        val rule = rule(texts = listOf("跳过"))

        assertTrue(AdBlockMatcher.matches(rule, "com.example", baseNode))
    }

    @Test
    fun viewIdMatchingAcceptsShortId() {
        val rule = rule(viewIds = listOf("id/ad_close"))

        assertTrue(AdBlockMatcher.matches(rule, "com.example", baseNode))
    }

    @Test
    fun allConfiguredConditionGroupsMustMatch() {
        val rule = rule(
            viewIds = listOf("com.example:id/ad_close"),
            texts = listOf("不存在的文本"),
        )

        assertFalse(AdBlockMatcher.matches(rule, "com.example", baseNode))
    }

    @Test
    fun disabledRuleNeverMatches() {
        val rule = rule(texts = listOf("跳过")).copy(enabled = false)

        assertFalse(AdBlockMatcher.matches(rule, "com.example", baseNode))
    }

    private fun rule(
        packageNames: List<String> = emptyList(),
        viewIds: List<String> = emptyList(),
        texts: List<String> = emptyList(),
    ) = AdBlockRule(
        name = "test",
        packageNames = packageNames,
        viewIds = viewIds,
        texts = texts,
    )
}
