package au.howesthat.whirl.core.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.runtime.Composable

/**
 * A Scaffold's content insets on a screen you can type on (a find bar, a search field): the system bars as usual, and
 * at the bottom the keyboard while it is up (the larger of it and the navigation bar, not both). The activity is
 * `adjustResize`, so the window no longer pans for the keyboard: before, it panned the find bar off the top of the
 * screen. The content now ends above the keyboard instead of under it.
 */
val KeyboardAwareInsets: WindowInsets
    @Composable get() = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.ime.only(WindowInsetsSides.Bottom))
