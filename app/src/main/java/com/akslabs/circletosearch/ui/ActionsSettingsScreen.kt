/*
 *
 *  * Copyright (C) 2025 AKS-Labs (original author)
 *  *
 *  * This program is free software: you can redistribute it and/or modify
 *  * it under the terms of the GNU General Public License as published by
 *  * the Free Software Foundation, either version 3 of the License, or
 *  * (at your option) any later version.
 *  *
 *  * This program is distributed in the hope that it will be useful,
 *  * but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  * GNU General Public License for more details.
 *  *
 *  * You should have received a copy of the GNU General Public License
 *  * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 */

package com.akslabs.circletosearch.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.akslabs.circletosearch.R
import com.akslabs.circletosearch.chip.ChipAction
import com.akslabs.circletosearch.data.ActionGroup
import com.akslabs.circletosearch.data.ActionRegistry
import com.akslabs.circletosearch.data.CircleAction
import com.akslabs.circletosearch.data.WebSearchAction
import com.akslabs.circletosearch.utils.ActionPreferences

/**
 * Circle Actions settings: per-action enable/disable toggles, generated from
 * [ActionRegistry] and grouped by [ActionGroup].
 *
 * Every action is live: web engines filter the overlay tab row, and the
 * Module Chip System chips (OCR Studio, Dictionary, Read Aloud, Copy Clean,
 * QR Scan) run in the overlay and pipelines. Chip rows show their privacy
 * tier ([com.akslabs.circletosearch.chip.ChipTier]) next to the
 * description, e.g. "Look up a circled word ... - On-device".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionsSettingsScreen(onDismissRequest: () -> Unit) {
    val context = LocalContext.current
    val actionPreferences = remember { ActionPreferences(context) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val webActions = remember { ActionRegistry.all.filter { it.group == ActionGroup.WEB_ENGINES } }
    val textActions = remember { ActionRegistry.all.filter { it.group == ActionGroup.TEXT_ACTIONS } }
    val scannerActions = remember { ActionRegistry.all.filter { it.group == ActionGroup.SCANNERS } }

    var enabledIds by remember { mutableStateOf(actionPreferences.enabledIds()) }

    fun setEnabled(action: CircleAction, enabled: Boolean) {
        if (!enabled && action is WebSearchAction) {
            val enabledWebCount = webActions.count { it.id in enabledIds }
            if (enabledWebCount <= 1) {
                Toast.makeText(
                    context,
                    context.getString(R.string.toast_keep_one_engine),
                    Toast.LENGTH_SHORT
                ).show()
                return
            }
        }
        actionPreferences.setEnabled(action, enabled)
        enabledIds = actionPreferences.enabledIds()
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
        ) {
            Text(
                text = stringResource(R.string.title_actions_settings),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.ExtraBold
                ),
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.hint_actions_settings),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(24.dp))

            SettingsSectionHeader(title = stringResource(R.string.section_web_engines))
            webActions.forEach { action ->
                ActionToggleItem(
                    action = action,
                    checked = action.id in enabledIds,
                    onCheckedChange = { setEnabled(action, it) }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            SettingsSectionHeader(title = stringResource(R.string.section_text_actions))
            textActions.forEach { action ->
                ActionToggleItem(
                    action = action,
                    checked = action.id in enabledIds,
                    onCheckedChange = { setEnabled(action, it) }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            SettingsSectionHeader(title = stringResource(R.string.section_scanners))
            scannerActions.forEach { action ->
                ActionToggleItem(
                    action = action,
                    checked = action.id in enabledIds,
                    onCheckedChange = { setEnabled(action, it) }
                )
            }
        }
    }
}

@Composable
private fun ActionToggleItem(
    action: CircleAction,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val tierText = (action as? ChipAction)
        ?.chip?.tier?.labelRes
        ?.let { stringResource(it) }
    val description = if (tierText != null) {
        stringResource(action.descriptionRes) + " - " + tierText
    } else {
        stringResource(action.descriptionRes)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            modifier = Modifier.size(48.dp),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
        ) {
            Icon(
                imageVector = action.icon,
                contentDescription = null,
                modifier = Modifier
                    .padding(12.dp)
                    .size(24.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(action.labelRes),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.primary,
                checkedTrackColor = MaterialTheme.colorScheme.primaryContainer
            )
        )
    }
}
