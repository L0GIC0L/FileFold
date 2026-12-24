package io.github.l0gic0l.filefold.ui.settings

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.l0gic0l.filefold.core.FileKind
import io.github.l0gic0l.filefold.data.AppSettings
import io.github.l0gic0l.filefold.data.SettingsRepository
import io.github.l0gic0l.filefold.ui.setAppContent
import io.github.l0gic0l.filefold.ui.theme.FileColors
import kotlinx.coroutines.launch

/** Settings. A separate screen, so leaving it gets Android's own predictive back animation. */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setAppContent { settings ->
            val repo = remember { SettingsRepository(applicationContext) }
            FileFoldSettings(settings, repo, onBack = ::finish)
        }
    }
}

/** FileFold's own settings on the settings screen, with the dialogs they open. */
@Composable
internal fun FileFoldSettings(settings: AppSettings, repo: SettingsRepository, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    var editingKind by rememberSaveable { mutableStateOf<FileKind?>(null) }
    var resetting by rememberSaveable { mutableStateOf(false) }
    fun save(block: suspend SettingsRepository.() -> Unit) {
        scope.launch { repo.block() }
    }
    val pages = settingsPages(settings, SettingsActions(::save, pickColor = { editingKind = it }, reset = { resetting = true }))
    SettingsScreen(pages, page, onOpen = { page = it }, onBack = onBack)

    editingKind?.let { kind ->
        ColorPickerDialog(
            title = kind.label,
            current = settings.iconColors.custom[kind] ?: FileColors.defaultSeed(kind),
            onDismiss = { editingKind = null },
            onReset = { save { setIconColor(kind, null) }; editingKind = null },
            onPick = { save { setIconColor(kind, it) }; editingKind = null },
        )
    }
    if (resetting) ResetDialog(onReset = { save { reset() } }, onDismiss = { resetting = false })
}
