package pt.walintel.ui.categories

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.core.rules.CategoryType
import pt.walintel.data.db.CategoryEntity
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.ConnectedChoice
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.theme.WalTheme
import pt.walintel.ui.theme.tabular

/**
 * Creates or edits a category in a bottom sheet: name (required and unique among [existing]),
 * type, betting flag (expenses only), colour and icon, with a live preview of the avatar.
 * [onDelete] is null for a new category. A saved expense category (still an expense in the
 * draft) also has «Orçamento mensal» ([budgetCents], null without one), which opens the
 * [BudgetSheet]; the budget is saved
 * at once ([onSetBudget], [onRemoveBudget]), apart from the editor's «Gravar». With [typeLocked]
 * the type stays as in [initial] and is not offered.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryEditor(
    initial: CategoryDraft,
    existing: List<CategoryEntity>,
    onSave: (CategoryDraft) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    budgetCents: Long? = null,
    onSetBudget: (limitCents: Long) -> Unit = {},
    onRemoveBudget: () -> Unit = {},
    typeLocked: Boolean = false,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val hideThen: (() -> Unit) -> Unit = { action ->
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            action()
            onDismiss()
        }
    }
    val name = rememberTextFieldState(initial.name)
    var icon by rememberSaveable { mutableStateOf(initial.icon) }
    var colorIndex by rememberSaveable { mutableIntStateOf(initial.colorIndex) }
    var type by rememberSaveable { mutableStateOf(initial.type) }
    var betting by rememberSaveable { mutableStateOf(initial.isBetting) }
    // Errors show once the user tries to save, then follow the typing.
    var triedToSave by rememberSaveable { mutableStateOf(false) }
    var editingBudget by rememberSaveable { mutableStateOf(false) }
    val error = if (triedToSave) nameError(name.text.toString(), initial.id, existing) else null
    val palette = WalTheme.colors.categories
    val color = palette[colorIndex.mod(palette.size)]

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        // Outside the scrolling grid, so Gravar stays in reach and its glow is not clipped.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
        ) {
            Text(
                stringResource(if (initial.id == null) R.string.categories_new else R.string.categories_edit),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            PrimaryButton(
                text = stringResource(R.string.action_save),
                onClick = {
                    val draft = CategoryDraft(initial.id, name.text.toString(), icon, colorIndex, type, betting)
                    if (nameError(draft.name, draft.id, existing) == null) {
                        hideThen { onSave(draft) }
                    } else {
                        triedToSave = true
                    }
                },
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(52.dp),
            modifier = Modifier.navigationBarsPadding(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            full("name") {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    // The live preview.
                    CategoryAvatar(icon = icon, color = color, size = 56.dp, modifier = Modifier.padding(top = 4.dp))
                    OutlinedTextField(
                        state = name,
                        label = { Text(stringResource(R.string.categories_name)) },
                        isError = error != null,
                        supportingText = error?.let { { Text(stringResource(it.message)) } },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (!typeLocked) {
                full("type") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        Label(stringResource(R.string.categories_type))
                        ConnectedChoice(
                            options = CategoryType.entries,
                            selected = type,
                            onSelect = { type = it },
                            label = { stringResource(it.label) },
                        )
                    }
                }
            }
            full("betting") {
                AnimatedVisibility(
                    visible = type == CategoryType.EXPENSE,
                    enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                    exit = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                        fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(value = betting, onValueChange = { betting = it }, role = Role.Switch)
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.categories_betting),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = betting, onCheckedChange = null)
                    }
                }
            }
            // Only for a saved expense category that is still one in the draft.
            if (initial.id != null && initial.type == CategoryType.EXPENSE) {
                full("budget") {
                    AnimatedVisibility(
                        visible = type == CategoryType.EXPENSE,
                        enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                            fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                        exit = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                            fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                    ) {
                        BudgetRow(budgetCents, onClick = { editingBudget = true })
                    }
                }
            }
            full("color") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Label(stringResource(R.string.categories_color))
                    ColorPalette(palette, colorIndex, onPick = { colorIndex = it })
                }
            }
            full("iconLabel") {
                Label(stringResource(R.string.categories_icon), Modifier.padding(top = 16.dp, bottom = 4.dp))
            }
            items(iconCatalog, key = { it }) { name ->
                IconCell(name, selected = name == icon, color = color, onPick = { icon = name })
            }
            if (onDelete != null) {
                full("delete") {
                    TextButton(
                        onClick = { hideThen(onDelete) },
                        modifier = Modifier.padding(top = 16.dp),
                    ) {
                        Symbol("delete", tint = MaterialTheme.colorScheme.error, size = 20.dp)
                        Text(
                            stringResource(R.string.categories_delete),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        }
    }

    if (editingBudget && initial.id != null) {
        BudgetSheet(
            categoryName = initial.name,
            icon = icon,
            color = color,
            currentCents = budgetCents,
            onSave = onSetBudget,
            onRemove = onRemoveBudget,
            onDismiss = { editingBudget = false },
        )
    }
}

/** «Orçamento mensal» and the current limit (or «Sem orçamento»); opens the budget sheet. */
@Composable
private fun BudgetRow(budgetCents: Long?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.budget_title),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Text(
            budgetCents?.let(::formatEuros) ?: stringResource(R.string.budget_none),
            style = MaterialTheme.typography.bodyLarge.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Symbol("chevron_right", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun LazyGridScope.full(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

internal val CategoryType.label: Int
    get() = when (this) {
        CategoryType.EXPENSE -> R.string.categories_type_expense
        CategoryType.INCOME -> R.string.categories_type_income
        CategoryType.NEUTRAL -> R.string.categories_type_neutral
    }

private val NameError.message: Int
    get() = when (this) {
        NameError.EMPTY -> R.string.categories_error_empty
        NameError.TAKEN -> R.string.categories_error_taken
    }

@Composable
internal fun Label(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

/** The 12 colours in two rows of six. */
@Composable
internal fun ColorPalette(palette: List<Color>, selected: Int, onPick: (Int) -> Unit) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        palette.indices.chunked(6).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { index ->
                    val description = stringResource(R.string.categories_color_item, index + 1)
                    val chosen = stringResource(R.string.state_selected)
                    val isSelected = index == selected
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .then(
                                if (isSelected) {
                                    Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                } else {
                                    Modifier
                                },
                            )
                            .padding(5.dp)
                            .clip(CircleShape)
                            .background(palette[index])
                            .selectable(selected = isSelected, onClick = { onPick(index) }, role = Role.RadioButton)
                            .semantics {
                                contentDescription = description
                                if (isSelected) stateDescription = chosen
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) Symbol("check", tint = MaterialTheme.colorScheme.background, size = 20.dp)
                    }
                }
            }
        }
    }
}

/** A readable name for icon [name]: translated for the default ones, else the symbol's name. */
@Composable
private fun iconName(name: String): String =
    IconNames[name]?.let { stringResource(it) } ?: name.replace('_', ' ')

private val IconNames: Map<String, Int> = mapOf(
    "shopping_cart" to R.string.icon_shopping_cart,
    "restaurant" to R.string.icon_restaurant,
    "checkroom" to R.string.icon_checkroom,
    "directions_car" to R.string.icon_directions_car,
    "autorenew" to R.string.icon_autorenew,
    "casino" to R.string.icon_casino,
    "sports_soccer" to R.string.icon_sports_soccer,
    "sports_esports" to R.string.icon_sports_esports,
    "local_activity" to R.string.icon_local_activity,
    "medication" to R.string.icon_medication,
    "home" to R.string.icon_home,
    "flight" to R.string.icon_flight,
    "redeem" to R.string.icon_redeem,
    "local_atm" to R.string.icon_local_atm,
    "account_balance" to R.string.icon_account_balance,
    "category" to R.string.icon_category,
    "work" to R.string.icon_work,
    "savings" to R.string.icon_savings,
    "sync_alt" to R.string.icon_sync_alt,
    "local_cafe" to R.string.icon_local_cafe,
)

@Composable
internal fun IconCell(name: String, selected: Boolean, color: Color, onPick: () -> Unit) {
    val description = iconName(name)
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(CircleShape)
            .background(if (selected) color.copy(alpha = 0.2f) else Color.Transparent)
            .then(if (selected) Modifier.border(2.dp, color, CircleShape) else Modifier)
            .selectable(selected = selected, onClick = onPick, role = Role.RadioButton)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Symbol(
            name,
            tint = if (selected) color else MaterialTheme.colorScheme.onSurfaceVariant,
            filled = selected,
        )
    }
}
