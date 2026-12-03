package pt.walintel.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pt.walintel.R
import pt.walintel.core.format.formatEuroInput
import pt.walintel.core.format.parseEuroInput
import pt.walintel.ui.theme.tabular

/**
 * Test tags of [EuroSheet]'s field and «Gravar», which share their texts with what is under the
 * sheet.
 */
object EuroSheetTags {
    const val AMOUNT = "euro-amount"
    const val SAVE = "euro-save"
}

/**
 * Asks for one amount in euros in a bottom sheet: [header], the amount, typed on the number
 * keyboard with a decimal comma («250», «250,5», «1.250,00»), and «Gravar». Anything outside
 * [range] (above zero, by default) is refused with [error] (shown once the user tries to save, then
 * following the typing). With [onEmpty], an empty field is an answer too, saved with it. The field
 * starts with [currentCents], if any. [removeLabel] adds a button that calls [onRemove]. The sheet
 * slides away before [onSave], [onEmpty] or [onRemove] runs, then calls [onDismiss].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EuroSheet(
    label: String,
    currentCents: Long?,
    onSave: (cents: Long) -> Unit,
    onDismiss: () -> Unit,
    removeLabel: String? = null,
    onRemove: () -> Unit = {},
    range: LongRange = 1L..Long.MAX_VALUE,
    error: String = stringResource(R.string.budget_error),
    onEmpty: (() -> Unit)? = null,
    header: @Composable () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // Once only: a second tap while the sheet slides away does nothing.
    val hiding = remember { booleanArrayOf(false) }
    val hideThen: (() -> Unit) -> Unit = { action ->
        if (!hiding[0]) {
            hiding[0] = true
            scope.launch { sheetState.hide() }.invokeOnCompletion {
                action()
                onDismiss()
            }
        }
    }
    val amount = rememberTextFieldState(currentCents?.let(::formatEuroInput).orEmpty())
    var triedToSave by rememberSaveable { mutableStateOf(false) }
    val empty = amount.text.isBlank() && onEmpty != null
    val parsed = parseEuroInput(amount.text.toString())?.takeIf { it in range }
    val showError = triedToSave && parsed == null && !empty
    val save: () -> Unit = {
        when {
            empty -> hideThen { onEmpty?.invoke() }
            parsed != null -> hideThen { onSave(parsed) }
            else -> triedToSave = true
        }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            header()
            OutlinedTextField(
                state = amount,
                label = { Text(label) },
                suffix = { Text(stringResource(R.string.budget_currency)) },
                isError = showError,
                supportingText = if (showError) {
                    { Text(error) }
                } else {
                    null
                },
                textStyle = MaterialTheme.typography.headlineSmall.tabular(),
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                onKeyboardAction = { save() },
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(EuroSheetTags.AMOUNT),
            )
            PrimaryButton(
                text = stringResource(R.string.action_save),
                onClick = save,
                modifier = Modifier.fillMaxWidth().testTag(EuroSheetTags.SAVE),
            )
            if (removeLabel != null) {
                TextButton(
                    onClick = { hideThen(onRemove) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Symbol("delete", tint = MaterialTheme.colorScheme.error, size = 20.dp)
                    Text(
                        removeLabel,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}
