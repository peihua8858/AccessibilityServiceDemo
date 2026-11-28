package com.peihua.touchmonitor.data

import com.google.gson.reflect.TypeToken
import com.peihua.touchmonitor.ServiceApplication
import com.peihua.touchmonitor.adblock.AdBlockRuleCodec
import com.peihua.touchmonitor.model.AdBlockRuleSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

object AdBlockRuleStore {
    private val store = DataStore(
        application = ServiceApplication.application,
        default = AdBlockRuleSet(),
        fileName = "AdBlockRules.json",
        typeToken = object : TypeToken<AdBlockRuleSet>() {},
    )

    val rulesFlow: Flow<AdBlockRuleSet>
        get() = store.data

    suspend fun getRules(): AdBlockRuleSet {
        return store.data.first()
    }

    suspend fun updateRules(ruleSet: AdBlockRuleSet) {
        val normalized = withContext(Dispatchers.IO) {
            AdBlockRuleCodec.normalize(ruleSet)
        }
        store.updateSync(normalized)
    }

    suspend fun importRules(content: String): AdBlockRuleSet {
        val imported = withContext(Dispatchers.IO) {
            AdBlockRuleCodec.parse(content)
        }
        store.updateSync(imported)
        return imported
    }

    suspend fun exportRules(): String {
        return withContext(Dispatchers.IO) {
            AdBlockRuleCodec.export(store.data.first())
        }
    }
}
