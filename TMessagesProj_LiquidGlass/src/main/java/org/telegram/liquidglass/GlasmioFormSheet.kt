package org.telegram.liquidglass

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.ui.*
import io.github.neoruaa.glasmio.icons.SfIcon

/** Native form for editable strings and feature switches. Actions can keep it open on error. */
object GlasmioFormSheet {
    fun interface OnAction {
        fun run(action: Int, values: Array<String>, checked: BooleanArray, dismiss: Runnable)
    }

    @JvmStatic
    fun show(activity: Activity, title: String, description: String?, hints: Array<String>,
             initial: Array<String>, inputKinds: IntArray, switchTitle: String?,
             switchLabels: Array<String>, initialChecked: BooleanArray,
             footer: String?, cancel: String, save: String, extra: String?,
             dark: Boolean, accent: Int, callback: OnAction): Boolean =
        GlasmioModalHost.show(activity, dark, accent) { backdrop, visible, dismiss ->
            val values = remember { mutableStateListOf<TextFieldValue>().apply {
                hints.indices.forEach { add(TextFieldValue(initial.getOrElse(it) { "" })) }
            } }
            val checked = remember { mutableStateListOf<Boolean>().apply {
                switchLabels.indices.forEach { add(initialChecked.getOrElse(it) { false }) }
            } }
            fun action(index: Int) {
                if (!visible) return
                callback.run(index, values.map { it.text }.toTypedArray(),
                    checked.toBooleanArray(), Runnable { dismiss {} })
            }
            GlasmioBottomSheet(
                onDismissRequest = { dismiss {} },
                backdrop = backdrop, visible = visible, fitContent = true, title = title,
                topBar = {
                    GlasmioSheetTopToolbar(title = title, actions = {
                        GlasmioSheetToolbarButton(onClick = { dismiss {} }) { SfIcon("xmark", cancel) }
                    })
                }
            ) {
                val chrome = LocalGlasmioSheetContentPadding.current
                val maxBodyHeight = (LocalConfiguration.current.screenHeightDp * 0.65f).dp
                Column(
                    Modifier.fillMaxWidth().padding(chrome).padding(horizontal = 16.dp, vertical = 8.dp)
                        .heightIn(max = maxBodyHeight),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(
                        Modifier.fillMaxWidth().weight(1f, fill = false).clipToBounds()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                    description?.takeIf { it.isNotBlank() }?.let { Text(it) }
                    if (hints.isNotEmpty()) {
                        hints.forEachIndexed { index, hint ->
                            GlasmioSectionTitle(hint)
                            GlasmioAlertFieldGroup {
                            val kind = inputKinds.getOrElse(index) { 0 }
                            GlasmioAlertTextField(
                                value = values[index],
                                onValueChange = { next ->
                                    if (kind != 1 && kind != 2 || next.text.all { it in '0'..'9' || kind == 2 && it == '.' }) {
                                        values[index] = next
                                    }
                                },
                                placeholder = hint,
                                singleLine = kind != 3,
                                maxLines = if (kind == 3) 2 else 1,
                                keyboardOptions = KeyboardOptions(keyboardType = when (kind) {
                                    1 -> KeyboardType.Number
                                    2 -> KeyboardType.Decimal
                                    else -> KeyboardType.Text
                                }),
                            )
                            }
                        }
                    }
                    if (switchLabels.isNotEmpty()) {
                        switchTitle?.let { GlasmioSectionTitle(it) }
                        GlasmioGroupedList {
                            switchLabels.forEachIndexed { index, label ->
                                GlasmioListRow(
                                    title = label, showTopSeparator = index != 0,
                                    showDisclosure = false,
                                    onClick = { checked[index] = !checked[index] },
                                    trailing = {
                                        GlasmioSwitch(checked = checked[index],
                                            onCheckedChange = { checked[index] = it }, backdrop = backdrop)
                                    },
                                )
                            }
                        }
                    }
                    footer?.takeIf { it.isNotBlank() }?.let { Text(it) }
                    }
                    if (extra != null) GlasmioAlertButton(text = extra,
                        onClick = { action(1) }, modifier = Modifier.fillMaxWidth())
                    GlasmioAlertButton(text = save, onClick = { action(0) },
                        modifier = Modifier.fillMaxWidth())
                }
            }
        }
}
