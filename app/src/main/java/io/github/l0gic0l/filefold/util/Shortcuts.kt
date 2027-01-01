package io.github.l0gic0l.filefold.util

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.github.l0gic0l.filefold.MainActivity
import io.github.l0gic0l.filefold.R
import java.io.File

/** Folders on the home screen: as icons of their own, and in the menu of FileFold's icon. */
object Shortcuts {
    const val OPEN_FOLDER = "io.github.l0gic0l.filefold.OPEN_FOLDER"
    const val PATH = "path"

    /** Launchers show no more than four in an icon's menu. */
    private const val IN_MENU = 4

    fun canPin(context: Context): Boolean = ShortcutManagerCompat.isRequestPinShortcutSupported(context)

    /** Asks the launcher to put [path] on the home screen; it asks the user in turn. False if it can't. */
    fun pin(context: Context, path: String, label: String): Boolean =
        runCatching { ShortcutManagerCompat.requestPinShortcut(context, shortcut(context, path, label), null) }.getOrDefault(false)

    /** Puts the first favourites in the menu that holding FileFold's icon opens. */
    fun showInMenu(context: Context, paths: List<String>, label: (String) -> String) {
        val room = minOf(IN_MENU, ShortcutManagerCompat.getMaxShortcutCountPerActivity(context))
        // Nothing depends on it, and the system refuses when it is asked too often.
        runCatching { ShortcutManagerCompat.setDynamicShortcuts(context, paths.take(room).mapIndexed { i, path -> shortcut(context, path, label(path), i) }) }
    }

    private fun shortcut(context: Context, path: String, label: String, rank: Int = 0): ShortcutInfoCompat {
        val name = label.ifBlank { File(path).name }.ifBlank { path }
        return ShortcutInfoCompat.Builder(context, "folder:$path")
            .setShortLabel(name)
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_shortcut_folder))
            .setIntent(Intent(context, MainActivity::class.java).setAction(OPEN_FOLDER).putExtra(PATH, path))
            .setRank(rank)
            .build()
    }
}
