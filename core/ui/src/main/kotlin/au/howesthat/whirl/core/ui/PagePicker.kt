package au.howesthat.whirl.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlin.math.roundToInt

/** "Go to page" for forums and threads: a slider, since both run to hundreds or thousands of pages. */
@Composable
fun PagePickerDialog(
    pageCount: Int,
    current: Int,
    onDismiss: () -> Unit,
    firstUnreadPage: Int? = null,
    onFirstUnread: () -> Unit = {},
    onPick: (Int) -> Unit,
) {
    // Discrete steps only while they stay usable; beyond that the slider is continuous and rounds.
    val slider = rememberSliderState(current.toFloat(), steps = if (pageCount <= 100) pageCount - 2 else 0, trackRange = 1f..pageCount.toFloat())
    val page = slider.value.roundToInt().coerceIn(1, pageCount)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.go_to_page)) },
        text = {
            Column {
                Text(stringResource(R.string.page_of, page, pageCount), style = MaterialTheme.typography.titleMedium)
                val label = stringResource(R.string.page_of, page, pageCount)
                Slider(
                    state = slider,
                    onValueChange = { slider.value = it },
                    // TalkBack reads "Page N of M" rather than a percentage.
                    modifier = Modifier.semantics { stateDescription = label },
                )
                // A watched thread's unread posts, as Whirlpool highlights their page in its page list.
                firstUnreadPage?.let { TextButton(onClick = onFirstUnread) { Text(stringResource(R.string.first_unread_page, it)) } }
                Row {
                    TextButton(onClick = { onPick(1) }) { Text(stringResource(R.string.first_page)) }
                    TextButton(onClick = { onPick(pageCount) }) { Text(stringResource(R.string.last_page)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(page) }) { Text(stringResource(R.string.go)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
