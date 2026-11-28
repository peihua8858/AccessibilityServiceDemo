package com.peihua.touchmonitor.ui.screen.function.adblock

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.peihua.touchmonitor.AppAccessibilityService
import com.peihua.touchmonitor.R
import com.peihua.touchmonitor.adblock.AdBlockRuleCodec
import com.peihua.touchmonitor.data.AdBlockRuleStore
import com.peihua.touchmonitor.model.AdBlockAction
import com.peihua.touchmonitor.model.AdBlockRule
import com.peihua.touchmonitor.model.AdBlockRuleSet
import com.peihua.touchmonitor.ui.components.Toolbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileInputStream

@Composable
fun AdBlockScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ruleSet by AdBlockRuleStore.rulesFlow.collectAsState(initial = AdBlockRuleSet())
    var editorRule by remember { mutableStateOf<AdBlockRule?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var deleteRule by remember { mutableStateOf<AdBlockRule?>(null) }
    var accessibilityEnabled by remember {
        mutableStateOf(isAccessibilityServiceEnabled(context))
    }

    val accessibilityLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        accessibilityEnabled = isAccessibilityServiceEnabled(context)
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val content = withContext(Dispatchers.IO) { readRuleDocument(context, uri) }
                    AdBlockRuleStore.importRules(content)
                }.onSuccess {
                    showMessage(context, context.getString(R.string.ad_block_import_success))
                }.onFailure {
                    showMessage(context, it.message)
                }
            }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val content = AdBlockRuleStore.exportRules()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri, "w")?.bufferedWriter()?.use {
                            it.write(content)
                        } ?: error("无法创建导出文件")
                    }
                }.onSuccess {
                    showMessage(context, context.getString(R.string.ad_block_export_success))
                }.onFailure {
                    showMessage(context, it.message)
                }
            }
        }
    }

    Toolbar(
        modifier = modifier.fillMaxSize(),
        title = stringResource(R.string.text_ad_block),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.ad_block_enabled),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = stringResource(R.string.ad_block_description),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = ruleSet.enabled,
                                onCheckedChange = { enabled ->
                                    scope.launch {
                                        AdBlockRuleStore.updateRules(ruleSet.copy(enabled = enabled))
                                    }
                                },
                            )
                        }
                        HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                modifier = Modifier.weight(1f),
                                text = stringResource(
                                    if (accessibilityEnabled) R.string.ad_block_accessibility_enabled
                                    else R.string.ad_block_accessibility_disabled
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (accessibilityEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                            OutlinedButton(onClick = {
                                accessibilityLauncher.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            }) {
                                Text(stringResource(R.string.ad_block_go_authorization))
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                modifier = Modifier.weight(1f),
                                onClick = { importLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
                            ) {
                                Text(stringResource(R.string.ad_block_import))
                            }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = { exportLauncher.launch("adblock_rules.json") },
                            ) {
                                Text(stringResource(R.string.ad_block_export))
                            }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    editorRule = AdBlockRule()
                                    showEditor = true
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(stringResource(R.string.ad_block_add))
                            }
                        }
                    }
                }
            }
            if (ruleSet.rules.isEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            modifier = Modifier.padding(24.dp),
                            text = stringResource(R.string.ad_block_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(ruleSet.rules, key = { it.id }) { rule ->
                    RuleItem(
                        rule = rule,
                        onEnabledChange = { enabled ->
                            scope.launch {
                                AdBlockRuleStore.updateRules(
                                    ruleSet.copy(
                                        rules = ruleSet.rules.map {
                                            if (it.id == rule.id) it.copy(enabled = enabled) else it
                                        }
                                    )
                                )
                            }
                        },
                        onEdit = {
                            editorRule = rule
                            showEditor = true
                        },
                        onDelete = { deleteRule = rule },
                    )
                }
            }
        }
    }

    val editingRule = editorRule
    if (showEditor && editingRule != null) {
        RuleEditorDialog(
            initialRule = editingRule,
            onDismiss = {
                showEditor = false
                editorRule = null
            },
            onSave = { updated ->
                scope.launch {
                    runCatching {
                        val rules = if (ruleSet.rules.any { it.id == updated.id }) {
                            ruleSet.rules.map { if (it.id == updated.id) updated else it }
                        } else {
                            ruleSet.rules + updated
                        }
                        AdBlockRuleStore.updateRules(ruleSet.copy(rules = rules))
                    }.onSuccess {
                        showEditor = false
                        editorRule = null
                    }.onFailure {
                        showMessage(context, it.message)
                    }
                }
            },
        )
    }

    val ruleToDelete = deleteRule
    if (ruleToDelete != null) {
        AlertDialog(
            onDismissRequest = { deleteRule = null },
            title = { Text(stringResource(R.string.ad_block_delete)) },
            text = { Text(stringResource(R.string.ad_block_delete_confirm, ruleToDelete.name)) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        AdBlockRuleStore.updateRules(
                            ruleSet.copy(rules = ruleSet.rules.filterNot { it.id == ruleToDelete.id })
                        )
                        deleteRule = null
                    }
                }) {
                    Text(stringResource(R.string.ad_block_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteRule = null }) {
                    Text(stringResource(R.string.text_cancel))
                }
            },
        )
    }
}

@Composable
private fun RuleItem(
    rule: AdBlockRule,
    onEnabledChange: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = rule.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (rule.packageNames.isEmpty()) {
                            stringResource(R.string.ad_block_all_apps)
                        } else {
                            rule.packageNames.joinToString(", ")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(checked = rule.enabled, onCheckedChange = onEnabledChange)
            }
            Text(
                text = buildRuleSummary(rule),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(
                    when (rule.action) {
                        AdBlockAction.CLICK -> R.string.ad_block_action_click
                        AdBlockAction.LONG_CLICK -> R.string.ad_block_action_long_click
                    }
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onEdit) {
                    Icon(imageVector = Icons.Default.Edit, contentDescription = null)
                    Text(stringResource(R.string.ad_block_edit))
                }
                TextButton(onClick = onDelete) {
                    Icon(imageVector = Icons.Default.Delete, contentDescription = null)
                    Text(stringResource(R.string.ad_block_delete))
                }
            }
        }
    }
}

@Composable
private fun buildRuleSummary(rule: AdBlockRule): String {
    val parts = mutableListOf<String>()
    if (rule.viewIds.isNotEmpty()) {
        parts += "${stringResource(R.string.ad_block_view_ids)}: ${rule.viewIds.joinToString(", ")}"
    }
    if (rule.texts.isNotEmpty()) {
        parts += "${stringResource(R.string.ad_block_texts)}: ${rule.texts.joinToString(", ")}"
    }
    if (rule.contentDescriptions.isNotEmpty()) {
        parts += "${stringResource(R.string.ad_block_descriptions)}: ${rule.contentDescriptions.joinToString(", ")}"
    }
    if (rule.classNames.isNotEmpty()) {
        parts += "${stringResource(R.string.ad_block_class_names)}: ${rule.classNames.joinToString(", ")}"
    }
    return parts.joinToString("\n")
}

@Composable
private fun RuleEditorDialog(
    initialRule: AdBlockRule,
    onDismiss: () -> Unit,
    onSave: (AdBlockRule) -> Unit,
) {
    var name by remember(initialRule.id) { mutableStateOf(initialRule.name) }
    var packageNames by remember(initialRule.id) { mutableStateOf(initialRule.packageNames.joinToString("\n")) }
    var viewIds by remember(initialRule.id) { mutableStateOf(initialRule.viewIds.joinToString("\n")) }
    var texts by remember(initialRule.id) { mutableStateOf(initialRule.texts.joinToString("\n")) }
    var descriptions by remember(initialRule.id) { mutableStateOf(initialRule.contentDescriptions.joinToString("\n")) }
    var classNames by remember(initialRule.id) { mutableStateOf(initialRule.classNames.joinToString("\n")) }
    var cooldown by remember(initialRule.id) { mutableStateOf(initialRule.cooldownMillis.toString()) }
    var clickParent by remember(initialRule.id) { mutableStateOf(initialRule.clickParentIfNeeded) }
    var action by remember(initialRule.id) { mutableStateOf(initialRule.action) }

    val hasCondition = splitList(viewIds).isNotEmpty() ||
        splitList(texts).isNotEmpty() ||
        splitList(descriptions).isNotEmpty() ||
        splitList(classNames).isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (initialRule.name.isBlank()) stringResource(R.string.ad_block_add)
                else stringResource(R.string.ad_block_edit)
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.ad_block_rule_name)) },
                )
                OutlinedTextField(
                    value = packageNames,
                    onValueChange = { packageNames = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    label = { Text(stringResource(R.string.ad_block_package_names)) },
                    supportingText = { Text(stringResource(R.string.ad_block_package_hint)) },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = action == AdBlockAction.CLICK,
                        onClick = { action = AdBlockAction.CLICK },
                        label = { Text(stringResource(R.string.ad_block_action_click)) },
                    )
                    FilterChip(
                        selected = action == AdBlockAction.LONG_CLICK,
                        onClick = { action = AdBlockAction.LONG_CLICK },
                        label = { Text(stringResource(R.string.ad_block_action_long_click)) },
                    )
                }
                OutlinedTextField(
                    value = viewIds,
                    onValueChange = { viewIds = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    label = { Text(stringResource(R.string.ad_block_view_ids)) },
                )
                OutlinedTextField(
                    value = texts,
                    onValueChange = { texts = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    label = { Text(stringResource(R.string.ad_block_texts)) },
                )
                OutlinedTextField(
                    value = descriptions,
                    onValueChange = { descriptions = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    label = { Text(stringResource(R.string.ad_block_descriptions)) },
                )
                OutlinedTextField(
                    value = classNames,
                    onValueChange = { classNames = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    label = { Text(stringResource(R.string.ad_block_class_names)) },
                )
                OutlinedTextField(
                    value = cooldown,
                    onValueChange = { cooldown = it.filter(Char::isDigit) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(stringResource(R.string.ad_block_cooldown)) },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        modifier = Modifier.weight(1f),
                        text = stringResource(R.string.ad_block_click_parent),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Switch(checked = clickParent, onCheckedChange = { clickParent = it })
                }
                if (!hasCondition) {
                    Text(
                        text = stringResource(R.string.ad_block_condition_required),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = hasCondition,
                onClick = {
                    onSave(
                        initialRule.copy(
                            name = name.trim(),
                            packageNames = splitList(packageNames),
                            action = action,
                            viewIds = splitList(viewIds),
                            texts = splitList(texts),
                            contentDescriptions = splitList(descriptions),
                            classNames = splitList(classNames),
                            clickParentIfNeeded = clickParent,
                            cooldownMillis = cooldown.toLongOrNull() ?: 1_500L,
                        )
                    )
                },
            ) {
                Text(stringResource(R.string.text_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.text_cancel))
            }
        },
    )
}

private fun splitList(value: String): List<String> {
    return value.split(Regex("[,，\\n\\r]+"))
        .map(String::trim)
        .filter(String::isNotEmpty)
        .distinct()
}

private fun readRuleDocument(context: android.content.Context, uri: Uri): String {
    val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
        ?: error("无法打开规则文件")
    return descriptor.use {
        require(it.statSize <= AdBlockRuleCodec.MAX_IMPORT_BYTES) { "规则文件不能超过 1 MB" }
        val output = ByteArrayOutputStream()
        FileInputStream(it.fileDescriptor).use { input ->
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                require(output.size() + read <= AdBlockRuleCodec.MAX_IMPORT_BYTES) {
                    "规则文件不能超过 1 MB"
                }
                output.write(buffer, 0, read)
            }
        }
        output.toString(Charsets.UTF_8.name())
    }
}

private fun showMessage(context: android.content.Context, message: String?) {
    android.widget.Toast.makeText(
        context,
        message ?: context.getString(R.string.ad_block_operation_failed),
        android.widget.Toast.LENGTH_LONG,
    ).show()
}

private fun isAccessibilityServiceEnabled(context: android.content.Context): Boolean {
    val expected = ComponentName(context, AppAccessibilityService::class.java)
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    ).orEmpty()
    return enabled.split(':').any {
        ComponentName.unflattenFromString(it) == expected
    }
}
