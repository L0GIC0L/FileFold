package io.github.l0gic0l.filefold.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.l0gic0l.filefold.data.AppSettings
import io.github.l0gic0l.filefold.data.rememberAppSettings
import io.github.l0gic0l.filefold.ui.motion.AnimationSpeed
import io.github.l0gic0l.filefold.ui.theme.FileFoldTheme

/**
 * Shows [content] in the look chosen in Settings, with animations at the speed chosen there. Nothing is drawn for the
 * instant before the settings are read, so the theme never flashes.
 */
fun ComponentActivity.setAppContent(content: @Composable (AppSettings) -> Unit) {
    AnimationSpeed.refresh(this)
    // The same recomposer setContent would make, except that animations run at the app's own speed.
    setContent(parent = window.decorView.createLifecycleAwareWindowRecomposer(AnimationSpeed, lifecycle)) {
        val context = LocalContext.current
        LifecycleStartEffect(context) {
            AnimationSpeed.refresh(context)
            onStopOrDispose { }
        }
        val settings = rememberAppSettings() ?: return@setContent
        FileFoldTheme(settings.look, settings.iconColors) { content(settings) }
    }
}
