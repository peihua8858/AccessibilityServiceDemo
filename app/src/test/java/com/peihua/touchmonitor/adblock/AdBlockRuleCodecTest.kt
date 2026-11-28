package com.peihua.touchmonitor.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockRuleCodecTest {
    @Test
    fun parseAppliesDefaultsAndNormalizesValues() {
        val parsed = AdBlockRuleCodec.parse(
            """
            {
              "rules": [
                {
                  "packageNames": [" com.example ", "com.example"],
                  "texts": [" 跳过 ", ""],
                  "cooldownMillis": 999999
                }
              ]
            }
            """.trimIndent()
        )

        assertEquals(1, parsed.version)
        assertEquals(1, parsed.rules.size)
        val rule = parsed.rules.single()
        assertTrue(rule.id.isNotBlank())
        assertEquals("com.example", rule.name)
        assertEquals(listOf("com.example"), rule.packageNames)
        assertEquals(listOf("跳过"), rule.texts)
        assertEquals(60_000L, rule.cooldownMillis)
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsRuleWithoutConditions() {
        AdBlockRuleCodec.parse(
            """
            {"rules":[{"name":"empty","packageNames":["com.example"]}]}
            """.trimIndent()
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsUnsupportedVersion() {
        AdBlockRuleCodec.parse(
            """
            {"version":2,"rules":[{"name":"future","texts":["跳过"]}]}
            """.trimIndent()
        )
    }

    @Test
    fun exportCanBeParsedAgain() {
        val original = AdBlockRuleCodec.parse(
            """
            {"rules":[{"name":"skip","texts":["跳过"],"action":"CLICK"}]}
            """.trimIndent()
        )

        val roundTrip = AdBlockRuleCodec.parse(AdBlockRuleCodec.export(original))

        assertEquals(original, roundTrip)
    }
}
