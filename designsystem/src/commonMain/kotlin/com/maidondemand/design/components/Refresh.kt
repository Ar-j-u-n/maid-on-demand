package com.maidondemand.design.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.maidondemand.design.theme.Palette

// Pull a page down to load it again. The one way to refresh a page in both apps: no refresh buttons.

/**
 * A page that loads again when pulled down from the top. A green spinner on a white disc follows the finger
 * and stays while [refreshing]; [onRefresh] runs when it is let go past the mark.
 *
 * [content] must scroll for the pull to reach it: a list does; put a still page (loading, empty, failed) in
 * [PullableFill]. [underStatusBar] is for pages whose top runs up under the status bar (the home page's green
 * top), so the spinner comes down below the clock rather than behind it. [topInset] is for a page whose
 * content runs under its top bar: pass the bar's height (the scaffold's top padding) so the spinner shows
 * below the bar.
 *
 * Show [refreshing] only for a pull the person made; reloads the app does by itself stay quiet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PullToRefresh(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    underStatusBar: Boolean = false,
    topInset: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        state = state,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = state,
                isRefreshing = refreshing,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .then(if (underStatusBar) Modifier.statusBarsPadding() else Modifier)
                    .padding(top = topInset),
                containerColor = Color.White,
                color = Palette.Leaf,
            )
        },
        content = content,
    )
}

/**
 * A still page (loading, empty, failed) inside [PullToRefresh]: it fills the space as before, and a pull on it
 * reaches the refresh.
 */
@Composable
fun PullableFill(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .height(maxHeight),
            content = content,
        )
    }
}
