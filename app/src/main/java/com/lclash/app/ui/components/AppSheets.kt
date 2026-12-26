package com.lclash.app.ui.components

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Shared window styling for every edge-to-edge app window (full-screen dialogs
 * and bottom-sheet dialogs). Keeps the gesture/navigation bar transparent,
 * disables the system contrast scrim, and derives bar icon appearance from the
 * app palette instead of the system theme.
 */
internal fun styleEdgeToEdgeWindow(
    window: Window,
    lightStatusBars: Boolean,
    lightNavigationBars: Boolean = lightStatusBars,
) {
    window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
    @Suppress("DEPRECATION")
    window.clearFlags(
        WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
            WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION,
    )
    window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    WindowCompat.setDecorFitsSystemWindows(window, false)
    @Suppress("DEPRECATION")
    window.statusBarColor = Color.TRANSPARENT
    @Suppress("DEPRECATION")
    window.navigationBarColor = Color.TRANSPARENT
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        @Suppress("DEPRECATION")
        window.isStatusBarContrastEnforced = false
        @Suppress("DEPRECATION")
        window.isNavigationBarContrastEnforced = false
    }
    WindowInsetsControllerCompat(window, window.decorView).apply {
        isAppearanceLightStatusBars = lightStatusBars
        isAppearanceLightNavigationBars = lightNavigationBars
    }
}

/** Finds the dialog window hosting this composition, walking up the view tree. */
internal fun View.findDialogWindow(): Window? {
    var current: View = this
    while (true) {
        val parent = current.parent ?: return null
        if (parent is DialogWindowProvider) return parent.window
        current = parent as? View ?: return null
    }
}

/**
 * Unified app bottom sheet. Uses the same surface color and edge-to-edge window
 * treatment everywhere so the bottom gesture area always matches the sheet body.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    containerColor: ComposeColor = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        containerColor = containerColor,
        tonalElevation = 0.dp,
    ) {
        val view = LocalView.current
        val colors = MaterialTheme.colorScheme
        val lightNavigationBars = containerColor.luminance() > 0.5f
        val lightStatusBars = colors.background.luminance() > 0.5f
        SideEffect {
            view.findDialogWindow()?.let { window ->
                styleEdgeToEdgeWindow(
                    window = window,
                    lightStatusBars = lightStatusBars,
                    lightNavigationBars = lightNavigationBars,
                )
            }
        }
        content()
    }
}
