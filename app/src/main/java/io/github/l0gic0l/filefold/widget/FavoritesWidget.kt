package io.github.l0gic0l.filefold.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.core.os.BundleCompat
import io.github.l0gic0l.filefold.MainActivity
import io.github.l0gic0l.filefold.R
import io.github.l0gic0l.filefold.core.WhatIsNew
import io.github.l0gic0l.filefold.data.SettingsRepository
import io.github.l0gic0l.filefold.util.Shortcuts
import io.github.l0gic0l.filefold.util.Storage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/** The favourites on the home screen, each with what is new in it. */
class FavoritesWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = later(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = later(context)

    /** Reading folders takes too long for the main thread. */
    private fun later(context: Context) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                refresh(context)
            } finally {
                pending?.finish()
            }
        }
    }

    /** A folder as the widget shows it. */
    data class Folder(val path: String, val label: String, val new: WhatIsNew)

    companion object {
        /** In dp: the padding with the title, and a folder's row. */
        private const val TOP = 62f
        private const val ROW = 52f

        /** One after another, so that what was read last is also drawn last. */
        private val drawing = Mutex()

        /** Draws every widget again, if there is any. Reads folders, so not for the main thread. */
        suspend fun refresh(context: Context) = drawing.withLock {
            // Some devices have no widgets at all.
            val manager = AppWidgetManager.getInstance(context) ?: return@withLock
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(context, FavoritesWidget::class.java)) }.getOrNull() ?: return@withLock
            if (ids.isEmpty()) return@withLock
            val labels = (Storage.volumes(context) + Storage.shortcuts()).associate { it.path to it.label }
            val folders = SettingsRepository(context).settings.first().favorites.map { path ->
                val file = File(path)
                Folder(path, labels[path] ?: file.name.ifEmpty { path }, WhatIsNew.lookIn(file))
            }
            ids.forEach { id -> runCatching { manager.updateAppWidget(id, views(context, folders, manager.getAppWidgetOptions(id))) } }
        }

        /** One picture for each size the launcher uses, such as folded and unfolded. */
        private fun views(context: Context, folders: List<Folder>, options: Bundle): RemoteViews {
            val sizes = if (Build.VERSION.SDK_INT >= 31) BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java) else null
            if (Build.VERSION.SDK_INT >= 31 && !sizes.isNullOrEmpty()) return RemoteViews(sizes.associateWith { views(context, folders, it.height) })
            return views(context, folders, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110).toFloat())
        }

        /** As many [folders] as fit in [height] dp. */
        internal fun views(context: Context, folders: List<Folder>, height: Float) = RemoteViews(context.packageName, R.layout.widget_favorites).apply {
            // Text grows with the phone's font size, and the rows with it.
            val scale = context.resources.configuration.fontScale.coerceAtLeast(1f)
            val room = ((height - TOP) / (ROW * scale)).toInt().coerceAtLeast(1)
            removeAllViews(R.id.folders)
            folders.take(room).forEach { addView(R.id.folders, row(context, it)) }
            setViewVisibility(R.id.empty, if (folders.isEmpty()) View.VISIBLE else View.GONE)
            setOnClickPendingIntent(android.R.id.background, open(context, null))
        }

        private fun row(context: Context, folder: Folder) = RemoteViews(context.packageName, R.layout.widget_favorites_row).apply {
            setTextViewText(R.id.name, folder.label)
            setTextViewText(
                R.id.news,
                if (folder.new.count == 0) context.getString(R.string.widget_nothing_new) else context.getString(R.string.widget_new, folder.new.count, folder.new.latest),
            )
            val color = if (folder.new.count == 0) R.color.widget_quiet else R.color.widget_accent
            // By name where that is possible, so that it follows the change to a dark theme.
            if (Build.VERSION.SDK_INT >= 31) setColor(R.id.news, "setTextColor", color) else setTextColor(R.id.news, context.getColor(color))
            setOnClickPendingIntent(R.id.row, open(context, folder.path))
        }

        /** Opens [path], or the app where it was. Each has an address of its own, since Android merges links that differ only in extras. */
        private fun open(context: Context, path: String?): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
            if (path == null) intent.setAction(Intent.ACTION_MAIN)
            else intent.setAction(Shortcuts.OPEN_FOLDER).setData(Uri.fromParts("folder", path, null)).putExtra(Shortcuts.PATH, path)
            return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }
}
