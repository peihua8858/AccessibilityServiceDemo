package com.peihua.touchmonitor.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class AdBlockRuleSet(
    val version: Int = 1,
    val enabled: Boolean = true,
    val rules: List<AdBlockRule> = emptyList(),
)

@Serializable
enum class AdBlockAction {
    CLICK,
    LONG_CLICK,
}

@Serializable
data class AdBlockRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val packageNames: List<String> = emptyList(),
    val enabled: Boolean = true,
    val action: AdBlockAction = AdBlockAction.CLICK,
    val viewIds: List<String> = emptyList(),
    val texts: List<String> = emptyList(),
    val contentDescriptions: List<String> = emptyList(),
    val classNames: List<String> = emptyList(),
    val clickParentIfNeeded: Boolean = true,
    val cooldownMillis: Long = 1_500,
)
