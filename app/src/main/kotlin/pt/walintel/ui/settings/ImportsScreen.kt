package pt.walintel.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.walintel.R
import pt.walintel.core.format.formatShortDay
import pt.walintel.ui.components.CategoryAvatar
import pt.walintel.ui.components.EmptyState
import pt.walintel.ui.components.entrance
import pt.walintel.ui.components.rememberFirstScreenfulStagger
import pt.walintel.ui.navigation.ScreenHeader
import java.time.LocalDate

@Composable
fun ImportsDestination(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    viewModel: ImportsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ImportsScreen(state, contentPadding, onBack)
}

/** The import history: each file, when it came in and how many movements were new or known. */
@Composable
fun ImportsScreen(
    state: ImportsUiState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stagger = rememberFirstScreenfulStagger()
    Column(modifier.fillMaxSize()) {
        when {
            !state.loaded -> Box(Modifier.padding(contentPadding)) {
                ScreenHeader(stringResource(R.string.imports_title), onBack, sharedKey = SharedTitles.IMPORTS)
            }
            state.rows.isEmpty() -> Column(Modifier.fillMaxSize().padding(contentPadding)) {
                ScreenHeader(stringResource(R.string.imports_title), onBack, sharedKey = SharedTitles.IMPORTS)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = "history",
                        title = stringResource(R.string.imports_empty_title),
                        text = stringResource(R.string.imports_empty_text),
                    )
                }
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "header") {
                    ScreenHeader(stringResource(R.string.imports_title), onBack, sharedKey = SharedTitles.IMPORTS)
                }
                itemsIndexed(state.rows, key = { _, it -> it.id }) { index, row ->
                    ImportRowItem(row, Modifier.padding(horizontal = 16.dp).entrance(stagger(index)))
                }
            }
        }
    }
}

@Composable
private fun ImportRowItem(row: ImportRow, modifier: Modifier = Modifier) {
    val detail = stringResource(
        R.string.imports_detail,
        formatDay(row.day),
        pluralStringResource(R.plurals.import_added, row.added, row.added),
        pluralStringResource(R.plurals.import_duplicates, row.duplicates, row.duplicates),
    )
    Surface(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CategoryAvatar(icon = "description", color = MaterialTheme.colorScheme.secondary)
            Column(Modifier.weight(1f)) {
                Text(
                    row.fileName,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun formatDay(day: LocalDate): String = "${formatShortDay(day)} ${day.year}"
