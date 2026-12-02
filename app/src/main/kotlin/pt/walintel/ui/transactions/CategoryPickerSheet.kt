package pt.walintel.ui.transactions

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.core.rules.CategoryType
import pt.walintel.data.db.CategoryEntity
import pt.walintel.ui.categories.groupTitle
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.theme.WalTheme

/**
 * Chooses a category: a grid of avatars with their names, grouped like the categories screen,
 * with [selectedId] marked and «Nova» at the end ([onNew] opens the category editor). With a
 * [type], only the categories of that type. The sheet slides away before [onPick] runs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryPickerSheet(
    categories: List<CategoryEntity>,
    selectedId: Long?,
    onPick: (Long) -> Unit,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
    type: CategoryType? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val hideThen: (() -> Unit) -> Unit = { action ->
        scope.launch { sheetState.hide() }.invokeOnCompletion { action() }
    }
    val palette = WalTheme.colors.categories
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Text(
            stringResource(R.string.picker_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(104.dp),
            modifier = Modifier.navigationBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (groupType in type?.let(::listOf) ?: CategoryType.entries) {
                val group = categories.filter { it.type == groupType }
                if (group.isEmpty()) continue
                item(key = "title-$groupType", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        stringResource(groupType.groupTitle),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp).semantics { heading() },
                    )
                }
                items(group, key = { it.id }) { category ->
                    val color = palette[category.colorIndex.mod(palette.size)]
                    Cell(
                        label = category.name,
                        selected = category.id == selectedId,
                        color = color,
                        onClick = { hideThen { onPick(category.id) } },
                    ) { CategoryAvatar(icon = category.icon, color = color, size = 48.dp) }
                }
            }
            item(key = "new") {
                Cell(
                    label = stringResource(R.string.picker_new),
                    selected = false,
                    color = MaterialTheme.colorScheme.primary,
                    onClick = { hideThen(onNew) },
                ) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Symbol("add", tint = MaterialTheme.colorScheme.primary) }
                }
            }
        }
    }
}

@Composable
private fun Cell(
    label: String,
    selected: Boolean,
    color: Color,
    onClick: () -> Unit,
    avatar: @Composable () -> Unit,
) {
    val current = stringResource(R.string.picker_current)
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (selected) Modifier.border(2.dp, color, shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { if (selected) stateDescription = current }
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            avatar()
            if (selected) {
                Symbol("check_circle", filled = true, tint = color, size = 18.dp, modifier = Modifier.offset(x = 6.dp, y = (-4).dp))
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = if (selected) color else MaterialTheme.colorScheme.onSurface,
        )
    }
}
