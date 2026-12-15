package io.github.audiz.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.audiz.SearchViewModel
import io.github.audiz.ui.dejavu.DejaVuHomeHub

/**
 * 🏠 Главный экран-хаб приложения (Home Hub).
 */
@Composable
fun HomeHub(
    viewModel: SearchViewModel,
    onOpenMediaLibrary: () -> Unit,
    onOpenDevices: () -> Unit,
    topPadding: Dp = 0.dp,
    bottomPadding: Dp = 120.dp,
    modifier: Modifier = Modifier
) {
    HomeEditSurface(viewModel.homeOrder, modifier) {
        if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
            DejaVuHomeHub(
                viewModel = viewModel,
                onOpenMediaLibrary = onOpenMediaLibrary,
                onOpenDevices = onOpenDevices,
                topPadding = topPadding,
                bottomPadding = bottomPadding,
                modifier = Modifier
            )
        } else {
            LiquidGlassHomeHub(
                viewModel = viewModel,
                onOpenMediaLibrary = onOpenMediaLibrary,
                onOpenDevices = onOpenDevices,
                topPadding = topPadding,
                bottomPadding = bottomPadding,
                modifier = Modifier
            )
        }
    }
}
