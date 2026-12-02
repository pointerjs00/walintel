package pt.walintel.ui.tips

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import pt.walintel.core.tips.Tip

/**
 * The keys of the tips put away here whose dismissal is still being stored, so ✕ hides a tip at
 * once. A key is forgotten as soon as the analysis leaves its tip out of [tips]: from then on the
 * stored dismissals say what shows, and a tip brought back in Definições shows again. Not saved
 * with the screen, for the same reason.
 */
@Composable
internal fun rememberHiddenTips(tips: List<Tip>): MutableState<List<String>> {
    val hidden = remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(tips) {
        hidden.value = hidden.value.filter { key -> tips.any { it.key == key } }
    }
    return hidden
}
