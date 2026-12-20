package com.ai.assistance.operit.ui.features.settings.screens.theme

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R

/** 主题设置 → 背景：「全局磨砂」开关 + 模糊强度滑块（主题值 global_frosted_glass / global_frosted_glass_blur）。 */
@Composable
internal fun ThemeSettingsGlobalFrostedCard(
    editorSession: ThemeEditorSession,
    cardColors: CardColors,
) {
    val values by editorSession.values.collectAsState()
    val enabled = values.requiredBoolean("global_frosted_glass")
    val blur = values.requiredFloat("global_frosted_glass_blur")
    var blurInput by remember { mutableFloatStateOf(blur) }
    LaunchedEffect(blur) { blurInput = blur }

    Card(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp), colors = cardColors) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.theme_global_frosted_glass),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.theme_global_frosted_glass_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { editorSession.setBoolean("global_frosted_glass", it) },
                )
            }
            if (enabled) {
                Text(
                    text = stringResource(R.string.theme_global_frosted_glass_blur, blurInput.toInt()),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Slider(
                    value = blurInput,
                    onValueChange = { blurInput = it },
                    onValueChangeFinished = {
                        editorSession.setFloat("global_frosted_glass_blur", blurInput)
                    },
                    valueRange = 2f..40f,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
