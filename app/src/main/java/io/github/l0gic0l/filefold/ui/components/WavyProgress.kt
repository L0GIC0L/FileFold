package io.github.l0gic0l.filefold.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.l0gic0l.filefold.ui.motion.decorativeMotion

/** How far something is, from 0 to 1, or only that it goes on without a [fraction]. The wave lies flat with Reduce motion on. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WavyProgress(fraction: Float?, modifier: Modifier = Modifier) {
    val moving = decorativeMotion()
    if (fraction == null) {
        LinearWavyProgressIndicator(modifier.fillMaxWidth(), amplitude = if (moving) 1f else 0f)
    } else {
        LinearWavyProgressIndicator(
            progress = { fraction.coerceIn(0f, 1f) },
            modifier = modifier.fillMaxWidth(),
            amplitude = if (moving) WavyProgressIndicatorDefaults.indicatorAmplitude else { _ -> 0f },
        )
    }
}
