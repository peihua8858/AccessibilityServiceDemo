package com.peihua.touchmonitor.adblock

import com.peihua.touchmonitor.model.AdBlockRule
import com.peihua.touchmonitor.model.AdBlockRuleSet
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

object AdBlockRuleCodec {
    const val SUPPORTED_VERSION = 1
    const val MAX_IMPORT_BYTES = 1024 * 1024
    const val MAX_RULES = 500

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun parse(content: String): AdBlockRuleSet {
        require(content.length <= MAX_IMPORT_BYTES) {
            "规则文件不能超过 1 MB"
        }
        require(content.toByteArray(Charsets.UTF_8).size <= MAX_IMPORT_BYTES) {
            "规则文件不能超过 1 MB"
        }
        return normalize(json.decodeFromString<AdBlockRuleSet>(content))
    }

    fun export(ruleSet: AdBlockRuleSet): String {
        return json.encodeToString(normalize(ruleSet))
    }

    fun normalize(ruleSet: AdBlockRuleSet): AdBlockRuleSet {
        require(ruleSet.version == SUPPORTED_VERSION) {
            "不支持的规则版本：${ruleSet.version}"
        }
        require(ruleSet.rules.size <= MAX_RULES) {
            "最多支持 $MAX_RULES 条规则"
        }
        val ids = HashSet<String>(ruleSet.rules.size)
        val rules = ruleSet.rules.mapIndexed { index, rule ->
            val normalized = normalizeRule(rule, index)
            require(ids.add(normalized.id)) {
                "规则 ID 重复：${normalized.id}"
            }
            normalized
        }
        return ruleSet.copy(rules = rules)
    }

    private fun normalizeRule(rule: AdBlockRule, index: Int): AdBlockRule {
        val packageNames = rule.packageNames.cleanList()
        val viewIds = rule.viewIds.cleanList()
        val texts = rule.texts.cleanList()
        val contentDescriptions = rule.contentDescriptions.cleanList()
        val classNames = rule.classNames.cleanList()
        require(viewIds.isNotEmpty() || texts.isNotEmpty() || contentDescriptions.isNotEmpty() || classNames.isNotEmpty()) {
            "第 ${index + 1} 条规则至少需要一个匹配条件"
        }
        val id = rule.id.trim().ifEmpty { UUID.randomUUID().toString() }
        val name = rule.name.trim().ifBlank { packageNames.firstOrNull() ?: "规则 ${index + 1}" }
        return rule.copy(
            id = id,
            name = name,
            packageNames = packageNames,
            viewIds = viewIds,
            texts = texts,
            contentDescriptions = contentDescriptions,
            classNames = classNames,
            cooldownMillis = rule.cooldownMillis.coerceIn(0L, 60_000L),
        )
    }

    private fun List<String>.cleanList(): List<String> {
        return asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
            .toList()
    }
}
