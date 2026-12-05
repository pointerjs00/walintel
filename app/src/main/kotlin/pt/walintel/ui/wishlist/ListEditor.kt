package pt.walintel.ui.wishlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.ui.categories.ColorPalette
import pt.walintel.ui.categories.IconCell
import pt.walintel.ui.categories.Label
import pt.walintel.ui.categories.full
import pt.walintel.ui.categories.iconCatalog
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.PrimaryButton
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.theme.WalTheme

/** A list being made or edited; [colorIndex] is a place in the palette. */
internal data class ListDraft(val name: String = "", val icon: String = "favorite", val colorIndex: Int = 0)

/**
 * Creates or edits a wishlist list in a bottom sheet: name (required), colour and icon (from the
 * same catalogue as the categories), with a live preview. The colour is saved as the palette's
 * ARGB value.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ListEditor(
    title: String,
    initial: ListDraft,
    onSave: (name: String, icon: String, color: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val name = rememberTextFieldState(initial.name)
    var icon by rememberSaveable { mutableStateOf(initial.icon) }
    var colorIndex by rememberSaveable { mutableIntStateOf(initial.colorIndex) }
    var triedToSave by rememberSaveable { mutableStateOf(false) }
    val palette = WalTheme.colors.categories
    val color = palette[colorIndex.mod(palette.size)]
    val empty = name.text.isBlank()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            PrimaryButton(
                text = stringResource(R.string.action_save),
                onClick = {
                    if (empty) {
                        triedToSave = true
                    } else {
                        val saved = name.text.toString().trim()
                        scope.launch { sheetState.hide() }.invokeOnCompletion {
                            onSave(saved, icon, color.toArgb())
                            onDismiss()
                        }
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
                    CategoryAvatar(icon = icon, color = color, size = 56.dp, modifier = Modifier.padding(top = 4.dp))
                    OutlinedTextField(
                        state = name,
                        label = { Text(stringResource(R.string.categories_name)) },
                        isError = triedToSave && empty,
                        supportingText = if (triedToSave && empty) {
                            { Text(stringResource(R.string.wishlist_list_name_empty)) }
                        } else {
                            null
                        },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            full("color") {
                androidx.compose.foundation.layout.Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Label(stringResource(R.string.categories_color))
                    ColorPalette(palette, colorIndex, onPick = { colorIndex = it })
                }
            }
            full("iconLabel") {
                Label(stringResource(R.string.categories_icon), Modifier.padding(top = 16.dp, bottom = 4.dp))
            }
            items(iconCatalog, key = { it }) { iconName ->
                IconCell(iconName, selected = iconName == icon, color = color, onPick = { icon = iconName })
            }
        }
    }
}

/**
 * The «⋮» menu of a list (Renomear, Apagar) with what each opens: the editor, and a
 * confirmation that says how many products go with the list.
 */
@Composable
internal fun ListMenu(
    list: ListCard,
    onUpdate: (id: Long, name: String, icon: String, color: Int) -> Unit,
    onDelete: (id: Long) -> Unit,
    modifier: Modifier = Modifier,
    /** False while the server cannot be reached: renaming and deleting are writes. */
    enabled: Boolean = true,
) {
    var open by rememberSaveable(list.id) { mutableStateOf(false) }
    var editing by rememberSaveable(list.id) { mutableStateOf(false) }
    var confirming by rememberSaveable(list.id) { mutableStateOf(false) }
    val description = stringResource(R.string.wishlist_list_options, list.name)
    Box(modifier) {
        IconButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = description }) {
            Symbol("more_vert")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.wishlist_rename_list)) },
                enabled = enabled,
                leadingIcon = { Symbol("edit") },
                onClick = {
                    open = false
                    editing = true
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                enabled = enabled,
                leadingIcon = { Symbol("delete", tint = MaterialTheme.colorScheme.error) },
                onClick = {
                    open = false
                    confirming = true
                },
            )
        }
    }
    if (editing) {
        val palette = WalTheme.colors.categories
        ListEditor(
            title = stringResource(R.string.wishlist_edit_list),
            initial = ListDraft(list.name, list.icon, palette.indexOfFirst { it.toArgb() == list.color }.coerceAtLeast(0)),
            onSave = { name, icon, color -> onUpdate(list.id, name, icon, color) },
            onDismiss = { editing = false },
        )
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.wishlist_delete_list_title, list.name)) },
            text = {
                Text(pluralStringResource(R.plurals.wishlist_delete_list_message, list.products.size, list.products.size))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    onDelete(list.id)
                }) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}
