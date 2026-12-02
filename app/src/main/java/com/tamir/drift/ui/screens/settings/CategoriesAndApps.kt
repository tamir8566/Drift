package com.tamir.drift.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tamir.drift.R
import com.tamir.drift.capture.BankApps
import com.tamir.drift.data.db.CategoryEntity
import com.tamir.drift.data.repo.CategoryRepository
import com.tamir.drift.domain.model.CategoryKeys
import com.tamir.drift.ui.LocalAppGraph
import com.tamir.drift.ui.components.DriftDialog
import com.tamir.drift.ui.components.DriftSwitch
import com.tamir.drift.ui.components.DriftTextField
import com.tamir.drift.ui.components.FocusOnOpen
import com.tamir.drift.ui.components.GlassCard
import com.tamir.drift.ui.components.HairlineDivider
import com.tamir.drift.ui.components.SectionHeader
import com.tamir.drift.ui.theme.DriftColors
import com.tamir.drift.ui.theme.DriftType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings → "קטגוריות": every category with its color, rename and delete, and "הוספת קטגוריה".
 * Deleting moves the category's expenses to "אחר" (asked first, since it cannot be undone);
 * "אחר" itself stays. A deleted built-in category is remembered so seeding does not bring it back.
 */
@Composable
fun CategoriesSection() {
    val graph = LocalAppGraph.current
    val scope = rememberCoroutineScope()
    val categories by graph.categories.categories.collectAsStateWithLifecycle(initialValue = emptyList())
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<CategoryEntity?>(null) }
    var deleting by remember { mutableStateOf<CategoryEntity?>(null) }

    Column {
        SectionHeader(stringResource(R.string.settings_categories), action = stringResource(R.string.settings_category_add), onAction = { adding = true })
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                categories.forEachIndexed { i, c ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(Color(c.color.toInt())))
                        Text(c.name, style = DriftType.RowTitle, color = DriftColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(
                            stringResource(R.string.settings_category_rename), style = DriftType.Link12, color = DriftColors.Lime,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { renaming = c }.padding(6.dp),
                        )
                        if (c.id != CategoryKeys.OTHER) {
                            Text(
                                stringResource(R.string.delete), style = DriftType.Link12, color = DriftColors.Orange,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { deleting = c }.padding(6.dp),
                            )
                        }
                    }
                    if (i < categories.lastIndex) HairlineDivider()
                }
            }
        }
    }

    if (adding) {
        CategoryDialog(
            title = stringResource(R.string.settings_category_add),
            initialName = "",
            showColors = true,
            initialColor = CategoryRepository.PALETTE[categories.size % CategoryRepository.PALETTE.size],
            taken = categories.map { it.name.trim() }.toSet(),
            onDismiss = { adding = false },
        ) { name, color ->
            adding = false
            scope.launch { graph.categories.addCategory(name, color) }
        }
    }
    renaming?.let { c ->
        CategoryDialog(
            title = stringResource(R.string.settings_category_rename_title),
            initialName = c.name,
            showColors = false,
            initialColor = c.color,
            taken = categories.filter { it.id != c.id }.map { it.name.trim() }.toSet(),
            onDismiss = { renaming = null },
        ) { name, _ ->
            renaming = null
            scope.launch { graph.categories.renameCategory(c.id, name) }
        }
    }
    deleting?.let { c ->
        val other = categories.firstOrNull { it.id == CategoryKeys.OTHER }?.name ?: stringResource(R.string.cat_other)
        DriftDialog(
            stringResource(R.string.settings_category_delete_title, c.name), { deleting = null }, stringResource(R.string.delete),
            onConfirm = {
                deleting = null
                scope.launch {
                    if (c.id in CategoryKeys.all) graph.settings.hideCategory(c.id)
                    graph.categories.deleteCategory(c.id)
                }
            },
            dismissText = stringResource(R.string.cancel),
        ) {
            Text(stringResource(R.string.settings_category_delete_text, other), style = DriftType.Label13, color = DriftColors.TextSecondary)
        }
    }
}

@Composable
private fun CategoryDialog(
    title: String,
    initialName: String,
    showColors: Boolean,
    initialColor: Long,
    taken: Set<String>,
    onDismiss: () -> Unit,
    onSave: (String, Long) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var color by remember { mutableStateOf(initialColor) }
    val focus = remember { FocusRequester() }
    val trimmed = name.trim()
    val duplicate = trimmed in taken
    val valid = trimmed.isNotEmpty() && !duplicate && trimmed.length <= 24
    DriftDialog(title, onDismiss, stringResource(R.string.save), onConfirm = { if (valid) onSave(trimmed, color) },
        dismissText = stringResource(R.string.cancel), confirmEnabled = valid) {
        DriftTextField(
            name, { name = it }, stringResource(R.string.settings_category_name), focusRequester = focus,
            isError = duplicate, supporting = if (duplicate) stringResource(R.string.settings_category_exists) else null,
        )
        FocusOnOpen(focus)
        if (showColors) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CategoryRepository.PALETTE.forEach { c ->
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).background(Color(c.toInt()))
                            .then(if (c == color) Modifier.border(2.dp, DriftColors.Text, CircleShape) else Modifier)
                            .clickable { color = c },
                    )
                }
            }
        }
    }
}

/**
 * Picks, from the apps installed on the phone, the ones whose notifications are captured
 * (Google Pay, a bank app such as Pepper). Shows app names instead of package names.
 */
@Composable
fun CaptureAppsDialog(current: Set<String>, onDismiss: () -> Unit, onSave: (Set<String>) -> Unit) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<BankApps.InstalledApp>?>(null) }
    var chosen by remember { mutableStateOf(current) }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { BankApps.launcherApps(context) } }
    DriftDialog(stringResource(R.string.settings_capture_apps), onDismiss, stringResource(R.string.save), onConfirm = { onSave(chosen) },
        dismissText = stringResource(R.string.cancel)) {
        Text(stringResource(R.string.settings_capture_apps_desc), style = DriftType.Label12, color = DriftColors.TextSecondary)
        val list = apps
        if (list == null) {
            Text(stringResource(R.string.settings_capture_apps_loading), style = DriftType.Label12, color = DriftColors.TextDim)
        } else {
            // Chosen apps first, then the rest by name.
            val ordered = list.sortedBy { if (it.packageName in chosen) 0 else 1 }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(ordered, key = { it.packageName }) { app ->
                    val on = app.packageName in chosen
                    Row(
                        Modifier.fillMaxWidth().clickable { chosen = if (on) chosen - app.packageName else chosen + app.packageName }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(app.label, style = DriftType.RowTitle, color = DriftColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        DriftSwitch(on, { chosen = if (it) chosen + app.packageName else chosen - app.packageName })
                    }
                }
            }
        }
    }
}
