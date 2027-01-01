package io.github.l0gic0l.filefold.ui.browser

import io.github.l0gic0l.filefold.remote.ReconnectingFs
import io.github.l0gic0l.filefold.tasks.FileTask
import io.github.l0gic0l.filefold.tasks.FileTasks
import io.github.l0gic0l.filefold.tasks.TaskOutcome
import kotlinx.coroutines.runBlocking
import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.l0gic0l.filefold.archive.ArchiveFormat
import io.github.l0gic0l.filefold.archive.ArchiveIndex
import io.github.l0gic0l.filefold.archive.ArchivePasswordException
import io.github.l0gic0l.filefold.archive.Archives
import io.github.l0gic0l.filefold.core.AutoSortMode
import io.github.l0gic0l.filefold.core.AutoSorter
import io.github.l0gic0l.filefold.core.BatchRename
import io.github.l0gic0l.filefold.core.Compare
import io.github.l0gic0l.filefold.core.FileSearch
import io.github.l0gic0l.filefold.core.NaturalOrder
import io.github.l0gic0l.filefold.core.SearchQuery
import io.github.l0gic0l.filefold.core.Trash
import io.github.l0gic0l.filefold.core.FileItem
import io.github.l0gic0l.filefold.core.FileKind
import io.github.l0gic0l.filefold.core.FileOps
import io.github.l0gic0l.filefold.core.FileTypes
import io.github.l0gic0l.filefold.core.Progress
import io.github.l0gic0l.filefold.core.SortOptions
import io.github.l0gic0l.filefold.core.TextDocument
import io.github.l0gic0l.filefold.data.AppSettings
import io.github.l0gic0l.filefold.data.SavedPane
import io.github.l0gic0l.filefold.data.SettingsRepository
import io.github.l0gic0l.filefold.remote.ChangedOnDriveException
import io.github.l0gic0l.filefold.remote.IdentityChangedException
import io.github.l0gic0l.filefold.remote.RemoteEntry
import io.github.l0gic0l.filefold.remote.RemoteException
import io.github.l0gic0l.filefold.remote.RemoteFs
import io.github.l0gic0l.filefold.remote.RemotePath
import io.github.l0gic0l.filefold.remote.RemoteServer
import io.github.l0gic0l.filefold.remote.RemoteTransfers
import io.github.l0gic0l.filefold.remote.UnreachableException
import io.github.l0gic0l.filefold.ui.detail.DetailContent
import io.github.l0gic0l.filefold.ui.detail.DetailState
import io.github.l0gic0l.filefold.ui.detail.DetailTarget
import io.github.l0gic0l.filefold.ui.detail.EditorSession
import io.github.l0gic0l.filefold.ui.detail.FileInfo
import io.github.l0gic0l.filefold.ui.detail.InfoRow
import io.github.l0gic0l.filefold.util.Format
import io.github.l0gic0l.filefold.util.IncomingFiles
import io.github.l0gic0l.filefold.util.Launch
import io.github.l0gic0l.filefold.util.MediaInfo
import io.github.l0gic0l.filefold.util.FileClues
import io.github.l0gic0l.filefold.util.Place
import io.github.l0gic0l.filefold.ai.TritomiteWriter
import io.github.l0gic0l.filefold.ai.Writer
import io.github.l0gic0l.filefold.core.Cleanup
import io.github.l0gic0l.filefold.core.Duplicates
import io.github.l0gic0l.filefold.core.OrganizeJournal
import io.github.l0gic0l.filefold.core.Organizer
import io.github.l0gic0l.filefold.ui.cleanup.CleanupSession
import io.github.l0gic0l.filefold.ui.duplicates.DuplicatesSession
import io.github.l0gic0l.filefold.ui.organizer.OrganizerSession
import io.github.l0gic0l.filefold.util.RecentFiles
import io.github.l0gic0l.filefold.util.Shortcuts
import io.github.l0gic0l.filefold.widget.FavoritesWidget
import io.github.l0gic0l.filefold.util.Storage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * State and actions for browsing. One instance serves the whole window, so a foldable can open,
 * close or rotate without losing anything. The folder area holds one [FolderPane], or two in
 * split view; the top bar, menus and keyboard act on the focused one.
 */
class BrowserViewModel(app: Application, internal val writer: Writer) : AndroidViewModel(app) {

    /** The one Android makes. */
    constructor(app: Application) : this(app, TritomiteWriter(app))


    private val settingsRepo = SettingsRepository(app)
    private val previewCache = File(app.cacheDir, "preview")
    private val appCache = app.cacheDir.path

    var settings by mutableStateOf(AppSettings())
        private set

    private var nextTabId = 1L

    /** One pane, or two side by side in split view. */
    var panes by mutableStateOf(listOf(FolderPane(listOf(BrowserTab(nextTabId++, Location.Home)))))
        private set

    /** Which pane the top bar, menus and keyboard act on. */
    var focusedIndex by mutableIntStateOf(0)
        private set

    val pane: FolderPane get() = panes[focusedIndex.coerceIn(0, panes.lastIndex)]
    val isSplit: Boolean get() = panes.size > 1

    // The focused pane, which the top bar and every action below work on.
    val location: Location get() = pane.location
    val tabs: List<BrowserTab> get() = pane.tabs
    val activeTabId: Long get() = pane.activeTabId
    val page: Page get() = pane.page
    val items: List<FileItem> get() = pane.items
    val loading: Boolean get() = pane.loading
    val error: String? get() = pane.error
    val search: SearchQuery? get() = pane.search
    val searching: Boolean get() = pane.searching
    val searchTruncated: Boolean get() = pane.searchTruncated
    val sizeView: Boolean get() = pane.sizeView
    val selection: Set<String> get() = pane.selection
    val selectionMode: Boolean get() = pane.selectionMode

    /** Storage volumes (internal, SD card, USB) followed by the standard folders. Refreshed on resume. */
    var places by mutableStateOf(Storage.volumes(app) + Storage.shortcuts())
        private set
    private val volumes: List<Place> get() = places.filter { it.isVolume }

    /** Files changed in the last week, newest first, for the home page; null until worked out. */
    var recentFiles by mutableStateOf<List<FileItem>?>(null)
        private set
    private var recentJob: Job? = null

    /** What is in the trash, by where each item sits now. */
    @Volatile
    private var trashEntries: Map<String, Trash.Entry> = emptyMap()

    /** Shared by both panes, so items copied on one side can be pasted on the other. */
    var clipboard by mutableStateOf<Clipboard?>(null)
        private set

    /** Open archives by path; their indexes are kept so moving between their folders is instant. */
    private val archives = mutableStateMapOf<String, ArchiveSession>()

    /** The archive the focused pane is in, if it is in one. */
    val archive: ArchiveSession? get() = (location as? Location.InArchive)?.let { archives[it.archivePath] }

    fun archiveFor(path: String): ArchiveSession? = archives[path]

    /** Saved network drives, in the order they were added. */
    var servers by mutableStateOf<List<RemoteServer>>(emptyList())
        private set

    /** One open connection per drive, reused while browsing it. The lock keeps it to one request at a time. */
    private class Connection {
        val lock = Mutex()
        var fs: RemoteFs? = null
    }

    private val connections = ConcurrentHashMap<String, Connection>()

    var dialog by mutableStateOf<BrowserDialog?>(null)

    /** Suggestions for files, over everything else while there are any. */
    var organizer by mutableStateOf<OrganizerSession?>(null)
        private set

    /** The look for space to free up that is on screen, if any. */
    var cleanup by mutableStateOf<CleanupSession?>(null)
        private set

    /** The look for duplicates that is on screen, if any. */
    var duplicates by mutableStateOf<DuplicatesSession?>(null)
        private set

    private val organizeJournal = OrganizeJournal(File(app.noBackupFilesDir, "organized"))

    /** The folders whose files were organized last, for as long as that can be undone. */
    private var organizedIn by mutableStateOf<Set<String>>(emptySet())

    /** Whether "Undo organizing" has something to do in the open folder. */
    val canUndoOrganize: Boolean get() = (location as? Location.Disk)?.path in organizedIn

    /** The home page has been seen since the app opened, so its entrance is over. */
    var homeShown = false

    var detail by mutableStateOf<DetailState?>(null)
        private set

    /** Set when the detail pane should be brought into view; the UI drives the navigator and clears it. */
    var detailRequest by mutableStateOf<String?>(null)
        private set

    /** Every long job under way, including any left running when the app was last closed. */
    val tasks: StateFlow<List<FileTask>> = FileTasks.running

    /** The one shown in the progress dialog, or null when none is or it was sent to the background. */
    var shownTask by mutableStateOf<FileTask?>(null)

    /** Android's notification prompt is shown at most once each time the app runs. */
    var askedForNotifications = false

    private val _messages = Channel<UiMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    /** First visible item and offset for folders visited earlier, so going back restores the view. Keyed by [Page.scrollKey]. */
    val scrollMemory = HashMap<String, Pair<Int, Int>>()

    /**
     * The last listing seen for recently visited folders (unsorted). Revisiting a folder shows
     * it instantly while a fresh listing loads, and the back gesture can preview the parent.
     * Only touched on the main thread.
     */
    private val listingCache = object : LinkedHashMap<String, List<FileItem>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<FileItem>>?) = size > 48
    }

    /** What to do when a task this screen started fails; returns true when that deals with the failure. */
    private val taskFailures = HashMap<Int, (Throwable) -> Boolean>()
    private var detailJob: Job? = null

    /** False until the tabs from last time are back; something opened from another app waits for that. */
    private var ready = false
    private var pendingOpen: (() -> Unit)? = null

    init {
        viewModelScope.launch {
            settingsRepo.networkDrives.collect { new ->
                val old = servers
                servers = new
                // A drive that was removed, or given a new address or login, needs a new connection.
                for (before in old) {
                    val now = new.firstOrNull { it.id == before.id }
                    if (now == null || now.copy(fingerprint = "") != before.copy(fingerprint = "")) disconnect(before.id)
                }
            }
        }
        // Left over from last time, unless a task still running from then is using them. Listed before
        // anything new can start, so that nothing new is swept up with them.
        val leftOver = if (tasks.value.isNotEmpty()) emptyList() else app.cacheDir.listFiles().orEmpty().filter {
            it == previewCache || it.name == OPENED_DIR || it.name.startsWith(TRANSFER_PREFIX) || it.name.startsWith(INCOMING_PREFIX)
        }
        viewModelScope.launch { for (outcome in FileTasks.outcomes) onTaskEnded(outcome) }
        viewModelScope.launch { noteOrganized() }
        viewModelScope.launch(Dispatchers.IO) {
            leftOver.forEach { it.deleteRecursively() }
            // Items that have sat in the trash for a month are removed for good.
            try {
                Trash.purgeOlderThan(volumeRoots(), System.currentTimeMillis() - Trash.KEEP_DAYS * 86_400_000L)
            } catch (_: Exception) {
            }
        }
        viewModelScope.launch {
            restoreTabs()
            var first = true
            settingsRepo.settings.collect { new ->
                val old = settings
                settings = new
                when {
                    first -> {
                        loadAll()
                        ready = true
                        pendingOpen?.invoke()
                        pendingOpen = null
                    }
                    new.showHidden != old.showHidden -> {
                        listingCache.clear()
                        recentFiles = null
                        loadAll()
                    }
                    new.sort != old.sort -> panes.forEach(::applyFilterAndSort)
                }
                if (first || new.favorites != old.favorites) withContext(Dispatchers.IO) {
                    Shortcuts.showInMenu(getApplication(), new.favorites, ::labelOf)
                    FavoritesWidget.refresh(getApplication())
                }
                first = false
            }
        }
    }

    // ------------------------------------------------------------ panes

    /** Makes [target] the pane the top bar and menus act on. Leaving a pane clears its selection. */
    fun focus(target: FolderPane) {
        val index = panes.indexOf(target)
        if (index < 0 || index == focusedIndex) return
        pane.selection = emptySet()
        focusedIndex = index
    }

    /** Opens a second pane beside the first, showing [at]. With two panes open, focuses the other. */
    fun openSplit(at: Location = location) {
        if (isSplit) {
            focus(panes.first { it !== pane })
            return
        }
        addPane(FolderPane(listOf(BrowserTab(nextTabId++, at))))
    }

    /** Closes [side], adding its tabs to the pane that stays so nothing open is lost. */
    fun closeSide(side: FolderPane = pane) {
        if (!isSplit) return
        val keep = panes.first { it !== side }
        keep.tabs = keep.tabs + side.tabs
        dropPane(side)
    }

    private fun addPane(p: FolderPane) {
        panes = panes + p
        pane.selection = emptySet()
        focusedIndex = panes.lastIndex
        p.rawItems = listingCache[p.location.key].orEmpty()
        applyFilterAndSort(p)
        load(p)
        persistTabs()
    }

    private fun dropPane(p: FolderPane) {
        p.cancelJobs()
        panes = panes.filter { it !== p }
        focusedIndex = 0
        persistTabs()
    }

    /**
     * Finishes dragging a tab out of [from]. [to] is the pane it was dropped on, at [index] in its
     * strip, or null to open it in a second pane beside the first (split view).
     */
    fun moveTab(tabId: Long, from: FolderPane, to: FolderPane?, index: Int) {
        val tab = from.tabs.firstOrNull { it.id == tabId } ?: return
        when {
            to == null -> when {
                isSplit -> Unit
                // Its only tab: show the same folder beside it rather than leave this side empty.
                from.tabs.size == 1 -> openSplit(tab.location)
                else -> {
                    removeTab(from, tab)
                    addPane(FolderPane(listOf(tab)))
                }
            }
            to === from -> {
                val tabs = from.tabs.toMutableList()
                val old = tabs.indexOf(tab)
                tabs.removeAt(old)
                tabs.add((if (index > old) index - 1 else index).coerceIn(0, tabs.size), tab)
                from.tabs = tabs
                persistTabs()
            }
            else -> {
                to.tabs = to.tabs.toMutableList().apply { add(index.coerceIn(0, size), tab) }
                // A pane whose last tab is dragged away closes, and split view with it.
                if (from.tabs.size == 1) dropPane(from) else removeTab(from, tab)
                focus(to)
                to.activeTabId = tab.id
                show(to, tab.location)
            }
        }
    }

    // ------------------------------------------------------------ navigation

    fun navigate(to: Location, p: FolderPane = pane) {
        if (to == p.location) return
        p.tabs = p.tabs.map { if (it.id == p.activeTabId) it.copy(location = to) else it }
        show(p, to)
    }

    /** Switches [p] to [to]: the cached listing at once if there is one, then a fresh one. */
    private fun show(p: FolderPane, to: Location) {
        p.location = to
        p.selection = emptySet()
        resetSearch(p)
        p.error = null
        // Never the previous folder's files: either this folder's last listing or nothing.
        p.rawItems = listingCache[to.key].orEmpty()
        applyFilterAndSort(p)
        load(p)
        persistTabs()
    }

    // ------------------------------------------------------------ tabs

    /** Opens a new tab at [at] (the current folder by default), right after the active tab. */
    fun newTab(at: Location = location, p: FolderPane = pane) {
        val tab = BrowserTab(nextTabId++, at)
        val index = p.tabs.indexOfFirst { it.id == p.activeTabId }
        p.tabs = p.tabs.toMutableList().apply { add(index + 1, tab) }
        switchTab(tab.id, p)
    }

    /** Opens a folder or archive from the list in a new tab. */
    fun openInNewTab(item: FileItem) {
        val loc = location
        val target = when {
            loc is Location.InArchive && item.isDirectory -> Location.InArchive(loc.archivePath, item.path)
            loc is Location.Remote -> if (item.isDirectory) Location.Remote(loc.serverId, item.path) else return
            item.isDirectory -> Location.Disk(item.path)
            else -> Location.InArchive(item.path, "")
        }
        clearSelection()
        newTab(target)
    }

    fun switchTab(id: Long, p: FolderPane = pane) {
        focus(p)
        if (id == p.activeTabId) return
        val tab = p.tabs.firstOrNull { it.id == id } ?: return
        p.activeTabId = id
        show(p, tab.location)
    }

    /** Closes a tab. Closing the last tab of one side of split view closes that side. */
    fun closeTab(id: Long, p: FolderPane = pane) {
        val tab = p.tabs.firstOrNull { it.id == id } ?: return
        if (p.tabs.size <= 1) {
            if (isSplit) dropPane(p)
            return
        }
        removeTab(p, tab)
        scrollMemory.keys.removeAll { it.startsWith("$id|") }
    }

    private fun removeTab(p: FolderPane, tab: BrowserTab) {
        val index = p.tabs.indexOf(tab)
        val remaining = p.tabs - tab
        p.tabs = remaining
        if (tab.id == p.activeTabId) {
            val next = remaining[index.coerceAtMost(remaining.lastIndex)]
            p.activeTabId = next.id
            show(p, next.location)
        } else {
            persistTabs()
        }
    }

    /** A short name for a tab: the folder's name, or the archive's for its root. */
    fun tabLabel(loc: Location): String = when (loc) {
        is Location.Disk -> volumes.firstOrNull { it.path == loc.path }?.label ?: File(loc.path).name.ifEmpty { "/" }
        is Location.InArchive -> if (loc.dir.isEmpty()) File(loc.archivePath).name else ArchiveIndex.nameOf(loc.dir)
        Location.Trash -> "Trash"
        Location.Home -> "Home"
        is Location.Remote -> if (loc.path.isEmpty()) driveTitle(loc.serverId) else RemotePath.name(loc.path)
    }

    private fun persistTabs() {
        val saved = panes.map { p -> SavedPane(p.tabs.map { it.location.encode() }, p.tabs.indexOfFirst { it.id == p.activeTabId }.coerceAtLeast(0)) }
        val focused = focusedIndex
        viewModelScope.launch { settingsRepo.setTabs(saved, focused) }
    }

    /** Reopens the tabs (and split view) from last time, skipping folders that have since gone. */
    private suspend fun restoreTabs() {
        val saved = settingsRepo.savedTabs.first()
        val drives = settingsRepo.networkDrives.first()
        val restored = withContext(Dispatchers.IO) {
            saved.panes.map { pane ->
                pane to pane.tabs.mapNotNull(Location::decode).filter {
                    when (it) {
                        Location.Trash, Location.Home -> true
                        // Not reached yet: that waits until the tab is shown.
                        is Location.Remote -> drives.any { d -> d.id == it.serverId }
                        else -> File(it.diskPath).exists()
                    }
                }
            }.filter { it.second.isNotEmpty() }
        }
        if (restored.isEmpty()) return
        panes = restored.map { (savedPane, locations) ->
            val tabs = locations.map { BrowserTab(nextTabId++, it) }
            FolderPane(tabs, tabs[savedPane.active.coerceIn(0, tabs.lastIndex)].id)
        }
        focusedIndex = saved.focused.coerceIn(0, panes.lastIndex)
    }

    fun openPlace(path: String) = navigate(Location.Disk(path))

    fun openHome() = navigate(Location.Home)

    fun openTrash() = navigate(Location.Trash)

    /** Everything changed in the last few days, anywhere on internal storage, newest first. */
    fun openRecent() = openCategory(SearchQuery(recent = true))

    /** Every file of a kind (or matching [query]) on internal storage, as a search from its top. */
    fun openCategory(query: SearchQuery) {
        val p = pane
        navigate(Location.Disk(Storage.primaryRoot.absolutePath), p)
        p.search = query
        runSearch(p)
    }

    // ------------------------------------------------------------ opened from other apps

    /**
     * Shows what another app asked FileFold to open: a folder, an archive to browse, or a file
     * to view. Files that only exist inside the other app are copied first and opened read-only.
     */
    fun openFromOutside(uri: Uri, type: String?) = whenReady {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val file = withContext(Dispatchers.IO) { IncomingFiles.resolve(app, uri) }
            when {
                file != null && file.isDirectory -> showInTab(Location.Disk(file.absolutePath))
                file != null -> openFileFromOutside(file, inPlace = !file.path.startsWith(app.cacheDir.path))
                type?.lowercase() in IncomingFiles.folderTypes -> message("FileFold cannot reach this folder")
                else -> try {
                    val copy = withContext(Dispatchers.IO) { IncomingFiles.copyToCache(app, uri, File(app.cacheDir, OPENED_DIR)) }
                    openFileFromOutside(copy, inPlace = false)
                } catch (e: Exception) {
                    message(e.message ?: "FileFold could not open this file")
                }
            }
        }
    }

    /** Shows a folder another app asked for, such as Downloads. */
    fun openFolderFromOutside(path: String) = whenReady { showInTab(Location.Disk(path)) }

    /** [inPlace] is false for a copy, which is shown on its own rather than in a folder. */
    private fun openFileFromOutside(file: File, inPlace: Boolean) {
        when {
            ArchiveFormat.fromName(file.name) != null -> showInTab(Location.InArchive(file.absolutePath, ""))
            inPlace -> {
                file.parent?.let { showInTab(Location.Disk(it)) }
                showDetail(DetailTarget.Disk(file.absolutePath))
            }
            else -> showDetail(DetailTarget.Disk(file.absolutePath))
        }
    }

    /** Shows [target] in the focused pane: in a tab that already has it, else in a new tab (or in place of a lone home tab). */
    private fun showInTab(target: Location) {
        val p = pane
        val existing = p.tabs.firstOrNull { it.location == target }
        when {
            existing != null -> switchTab(existing.id, p)
            p.tabs.size == 1 && p.location is Location.Home -> navigate(target, p)
            else -> newTab(target, p)
        }
    }

    /** Runs [action] now, or once the tabs from last time are back if that has not happened yet. */
    private fun whenReady(action: () -> Unit) {
        if (ready) action() else pendingOpen = action
    }

    // ------------------------------------------------------------ favourites

    fun isFavorite(path: String): Boolean = path in settings.favorites

    /** Pins (or unpins) several folders at once. */
    fun setFavorites(paths: List<String>, pinned: Boolean) {
        val favorites = settings.favorites
        val updated = if (pinned) favorites + paths.filter { it !in favorites } else favorites - paths.toSet()
        viewModelScope.launch { settingsRepo.setFavorites(updated) }
        val what = paths.singleOrNull()?.let { "\"${File(it).name}\"" } ?: plural(paths.size, "folder")
        message(if (pinned) "Added $what to favourites" else "Removed $what from favourites")
        clearSelection()
    }

    fun toggleFavorite(path: String) {
        val favorites = settings.favorites
        val pinned = path !in favorites
        viewModelScope.launch { settingsRepo.setFavorites(if (pinned) favorites + path else favorites - path) }
        message(if (pinned) "Added \"${File(path).name}\" to favourites" else "Removed \"${File(path).name}\" from favourites")
        clearSelection()
    }

    /** What a folder is called: a volume's top folder by the volume's name. */
    private fun labelOf(path: String) = places.firstOrNull { it.path == path }?.label ?: File(path).name

    val canAddToHomeScreen get() = Shortcuts.canPin(getApplication())

    /** The launcher shows a question of its own, so there is only something to say when it does not. */
    fun addToHomeScreen(path: String) {
        if (!Shortcuts.pin(getApplication(), path, labelOf(path))) message("Your home screen doesn't take shortcuts")
        clearSelection()
    }

    /** Called when the app leaves the screen: files may have come and gone. */
    fun onStop() {
        viewModelScope.launch(Dispatchers.IO) { FavoritesWidget.refresh(getApplication()) }
    }

    /** Called when the app returns to the foreground: storage may have been plugged in and files changed elsewhere. */
    fun onResume() {
        places = Storage.volumes(getApplication()) + Storage.shortcuts()
        recentFiles = recentFiles?.filter { File(it.path).exists() }
        // A load still running (one just started for a link from another app, say) is left to finish,
        // not restarted: an abandoned load of a big folder would otherwise run on alongside the new one.
        panes.filter { it.loadJob?.isActive != true }.forEach(::load)
    }

    /** Goes one level up. Returns false when there is nowhere further up. */
    fun navigateUp(p: FolderPane = pane): Boolean {
        val parent = parentOf(p.location) ?: return false
        navigate(parent, p)
        return true
    }

    /** Where "up" leads from [location]: the parent folder, the home page from the top of a volume, or null from home. */
    fun parentOf(location: Location): Location? = when (location) {
        is Location.InArchive ->
            if (location.dir.isEmpty()) {
                File(location.archivePath).parent?.takeUnless { it.startsWith(appCache) }?.let { Location.Disk(it) } ?: Location.Home
            }
            else Location.InArchive(location.archivePath, ArchiveIndex.parentOf(location.dir))
        is Location.Disk -> {
            val root = Storage.volumeRootOf(volumes, location.path)
            if (root == null || location.path == root) Location.Home else File(location.path).parent?.let { Location.Disk(it) }
        }
        Location.Trash -> Location.Home
        Location.Home -> null
        is Location.Remote ->
            if (location.path.isEmpty()) Location.Home else Location.Remote(location.serverId, RemotePath.parent(location.path))
    }

    private fun volumeRoots(): List<File> = volumes.map { File(it.path) }

    private fun volumeRootOf(file: File): File? = Storage.volumeRootOf(volumes, file.absolutePath)?.let(::File)

    val canNavigateUp: Boolean get() = parentOf(location) != null

    /** Where "up" leads from the focused pane's folder. */
    val parentLocation: Location? get() = parentOf(location)

    /** Handles the back gesture in the browser. Returns false when there is nothing left to undo. */
    fun back(): Boolean = when {
        selectionMode -> { clearSelection(); true }
        search != null -> { closeSearch(); true }
        else -> navigateUp()
    }

    fun breadcrumbs(loc: Location = location): List<Crumb> {
        val home = Crumb("Home", Location.Home)
        if (loc is Location.Home) return listOf(home)
        if (loc is Location.Trash) return listOf(home, Crumb("Trash", loc))
        if (loc is Location.Remote) {
            val crumbs = arrayListOf(home, Crumb(driveTitle(loc.serverId), Location.Remote(loc.serverId, "")))
            var path = ""
            loc.path.split('/').filter { it.isNotEmpty() }.forEach { part ->
                path = RemotePath.join(path, part)
                crumbs += Crumb(part, Location.Remote(loc.serverId, path))
            }
            return crumbs
        }
        val crumbs = arrayListOf(home)
        val diskPath = loc.diskPath
        val root = Storage.volumeRootOf(volumes, diskPath)
        if (root != null) {
            crumbs += Crumb(volumes.first { it.path == root }.label, Location.Disk(root))
            var path = root
            diskPath.removePrefix(root).split('/').filter { it.isNotEmpty() }.forEach { part ->
                path = "$path/$part"
                crumbs += Crumb(part, Location.Disk(path))
            }
        } else {
            crumbs += Crumb(File(diskPath).name.ifEmpty { "/" }, Location.Disk(diskPath))
        }
        if (loc is Location.InArchive) {
            // The archive itself stands for its root folder.
            crumbs[crumbs.lastIndex] = Crumb(File(loc.archivePath).name, Location.InArchive(loc.archivePath, ""))
            var dir = ""
            loc.dir.split('/').filter { it.isNotEmpty() }.forEach { part ->
                dir = if (dir.isEmpty()) part else "$dir/$part"
                crumbs += Crumb(part, Location.InArchive(loc.archivePath, dir))
            }
        }
        return crumbs
    }

    /** What happens when an item is tapped in the focused pane. */
    fun open(item: FileItem) {
        if (selectionMode) {
            toggleSelection(item)
            return
        }
        when (val loc = location) {
            is Location.Disk, Location.Home -> when {
                item.isDirectory -> navigate(Location.Disk(item.path))
                ArchiveFormat.fromName(item.name) != null -> navigate(Location.InArchive(item.path, ""))
                else -> showDetail(DetailTarget.Disk(item.path))
            }
            is Location.InArchive ->
                if (item.isDirectory) navigate(Location.InArchive(loc.archivePath, item.path))
                else showDetail(DetailTarget.Entry(loc.archivePath, item.path))
            // Trashed items can be looked at, but folders are only opened once they are restored.
            Location.Trash -> showDetail(DetailTarget.Disk(item.path))
            is Location.Remote ->
                if (item.isDirectory) navigate(Location.Remote(loc.serverId, item.path))
                else showDetail(DetailTarget.Remote(loc.serverId, item.path))
        }
    }

    /** Leaves a search to show the folder that holds [item]. */
    fun showInFolder(item: FileItem) {
        when (val loc = location) {
            is Location.Disk, Location.Home -> File(item.path).parent?.let { navigate(Location.Disk(it)) }
            is Location.InArchive -> navigate(Location.InArchive(loc.archivePath, ArchiveIndex.parentOf(item.path)))
            is Location.Remote -> navigate(Location.Remote(loc.serverId, RemotePath.parent(item.path)))
            Location.Trash -> Unit
        }
    }

    /** Opens a ZIP-style container that has another extension, such as an APK or DOCX. */
    fun browseAsArchive(path: String) = navigate(Location.InArchive(path, ""))

    // ------------------------------------------------------------ loading

    fun refresh() {
        pane.folderSizes = emptyMap()
        if (location is Location.Home) recentFiles = null
        load(pane)
    }

    private fun loadAll() = panes.forEach(::load)

    private fun load(p: FolderPane) {
        p.loadJob?.cancel()
        p.countJob?.cancel()
        val target = p.location
        // The last listing of this folder, whose sub-folder counts can be reused where nothing changed.
        val previous = listingCache[target.key]
        p.loadJob = viewModelScope.launch {
            p.loading = true
            try {
                var problem: String? = null
                p.rawItems = when (target) {
                    is Location.Disk -> listDisk(File(target.path))
                    is Location.InArchive -> {
                        val session = openArchive(target.archivePath)
                        when {
                            session == null -> {
                                problem = "Enter the password to open this archive"
                                emptyList()
                            }
                            !session.index.hasFolder(target.dir) -> throw IOException("Folder not found in archive")
                            else -> session.index.list(target.dir)
                        }
                    }
                    Location.Trash -> {
                        val entries = withContext(Dispatchers.IO) { Trash.list(volumeRoots()) }
                        trashEntries = entries.associateBy { it.file.absolutePath }
                        withContext(Dispatchers.IO) {
                            // Shown under the name each item had, dated by when it was deleted.
                            entries.map { FileOps.toItem(it.file).copy(name = it.originalName, modified = it.deletedAt) }
                        }
                    }
                    Location.Home -> {
                        loadRecent()
                        emptyList()
                    }
                    is Location.Remote -> listRemote(target)
                }
                p.error = problem
                if (problem == null) listingCache[target.key] = p.rawItems
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                p.rawItems = emptyList()
                listingCache.remove(target.key)
                val problem = e.message ?: "Could not open this folder"
                // Offered once, not again each time the same blocked folder is reloaded.
                if (e is LocalNetworkBlockedException && p.error != problem) message(problem, "Allow") { allowLocalNetwork { load(p) } }
                p.error = problem
            } finally {
                p.loading = false
            }
            applyFilterAndSort(p)
            if (target is Location.Disk && p.error == null) countFolders(p, target, previous)
            if (p.search?.isActive == true) runSearch(p)
            computeSizes(p)
            prefetchParent(target)
        }
    }

    /** Lists a folder off the main thread; stops reading if the listing is no longer wanted. */
    private suspend fun listDisk(dir: File): List<FileItem> {
        val showHidden = settings.showHidden
        return withContext(Dispatchers.IO) {
            val job = coroutineContext.job
            FileOps.list(dir, showHidden, Progress(isActive = { job.isActive }))
        }
    }

    /**
     * Fills in how many items each sub-folder holds, once the folder is already on screen.
     * Reading a big sub-folder can take seconds on Android's shared storage, so this never holds
     * the folder up. A count from the last visit is kept while the sub-folder is unchanged (adding
     * or removing anything in it changes its modified time). Counts are worked out top row first
     * and shown in small batches.
     */
    private fun countFolders(p: FolderPane, target: Location.Disk, previous: List<FileItem>?) {
        p.countJob?.cancel()
        val known = previous.orEmpty().filter { it.isDirectory && it.itemCount >= 0 }.associateBy { it.path }
        fun reuse(item: FileItem): FileItem {
            if (!item.isDirectory || item.itemCount >= 0) return item
            val before = known[item.path]?.takeIf { it.modified == item.modified } ?: return item
            return item.copy(itemCount = before.itemCount)
        }
        if (known.isNotEmpty()) {
            p.rawItems = p.rawItems.map(::reuse)
            listingCache[target.key] = p.rawItems
            applyFilterAndSort(p)
        }
        // In the order the folder shows them (not search results), so the rows on screen fill in first.
        val pending = p.rawItems.filter { it.isDirectory && it.itemCount < 0 }.sortedWith(settings.sort.comparator()).map { it.path }
        if (pending.isEmpty()) return
        p.countJob = viewModelScope.launch {
            val counts = HashMap<String, Int>()
            fun show() {
                if (counts.isEmpty() || p.location != target) return
                p.rawItems = p.rawItems.map { item -> counts[item.path]?.let { item.copy(itemCount = it) } ?: item }
                listingCache[target.key] = p.rawItems
                applyFilterAndSort(p)
                counts.clear()
            }
            var shown = System.nanoTime()
            for (path in pending) {
                counts[path] = withContext(Dispatchers.IO) { FileOps.countChildren(File(path)) }
                if (System.nanoTime() - shown > 150_000_000L) {
                    show()
                    shown = System.nanoTime()
                }
            }
            show()
        }
    }

    /** Finds the files changed in the last week for the home page, unless that is already done. */
    private fun loadRecent() {
        if (recentFiles != null || recentJob?.isActive == true) return
        val showHidden = settings.showHidden
        recentJob = viewModelScope.launch {
            val since = System.currentTimeMillis() - FileSearch.RECENT_DAYS * 86_400_000L
            // Android's media index already knows what changed lately; walking all of storage to
            // find out took many seconds and slowed every folder opened meanwhile.
            recentFiles = withContext(Dispatchers.IO) { RecentFiles.query(getApplication(), since, RECENT_ON_HOME, showHidden) }
        }
    }

    /** Lists the parent folder ahead of time, so a back gesture can show it as it starts. */
    private suspend fun prefetchParent(of: Location) {
        val parent = parentOf(of) ?: return
        if (listingCache.containsKey(parent.key)) return
        val listing = try {
            when (parent) {
                is Location.Disk -> listDisk(File(parent.path))
                is Location.InArchive -> archives[parent.archivePath]?.index?.list(parent.dir)
                is Location.Remote -> listRemote(parent)
                Location.Trash, Location.Home -> null
            }
        } catch (e: IOException) {
            null
        } ?: return
        listingCache[parent.key] = listing
    }

    /** What to draw for [loc] while it animates in or out of [p]: live for its current folder, cached otherwise. */
    fun itemsFor(loc: Location, p: FolderPane): List<FileItem> =
        if (loc == p.location) p.items else listingCache[loc.key]?.sortedWith(settings.sort.comparator()).orEmpty()

    /**
     * Returns the cached session for an archive, reading its index when it is
     * new or has changed on disk. Asks for a password when the index itself is
     * encrypted; returns null if the user gives up.
     */
    private suspend fun openArchive(path: String, password: String? = archives[path]?.password): ArchiveSession? {
        val file = File(path)
        archives[path]?.let { if (it.lastModified == file.lastModified()) return it }
        val format = withContext(Dispatchers.IO) { ArchiveFormat.of(file) }
            ?: throw IOException("This is not an archive FileFold can read")
        return try {
            val entries = withContext(Dispatchers.IO) { Archives.list(file, format, password) }
            ArchiveSession(file, format, ArchiveIndex(format, entries), password, file.lastModified()).also(::keepArchive)
        } catch (e: ArchivePasswordException) {
            val showing = { p: FolderPane -> (p.location as? Location.InArchive)?.archivePath == path }
            requestPassword(file.name, wrong = password != null,
                onSubmit = { pw -> viewModelScope.launch { if (openArchive(path, pw) != null) panes.filter(showing).forEach(::load) } },
                onCancel = { panes.filter(showing).forEach { p -> navigate(parentOf(Location.InArchive(path, ""))!!, p) } },
            )
            null
        }
    }

    /** Remembers an archive's index, forgetting ones no pane is showing once there are a few. */
    private fun keepArchive(session: ArchiveSession) {
        archives[session.file.path] = session
        if (archives.size > 3) {
            val inUse = panes.mapNotNull { (it.location as? Location.InArchive)?.archivePath }.toSet() + session.file.path
            archives.keys.filter { it !in inUse }.forEach { archives.remove(it) }
        }
    }

    private fun updatePassword(path: String, password: String) {
        archives[path]?.let { archives[path] = it.copy(password = password) }
    }

    private fun requestPassword(name: String, wrong: Boolean, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
        dialog = BrowserDialog.Password(name, wrong,
            onSubmit = { dialog = null; onSubmit(it) },
            onCancel = { dialog = null; onCancel() },
        )
    }

    private fun applyFilterAndSort(p: FolderPane) {
        val query = p.search?.takeIf { it.isActive }
        val usage = p.sizeView && query == null && p.location is Location.Disk
        val source = when {
            query != null -> p.searchResults
            usage -> p.rawItems.map { if (it.isDirectory) it.copy(size = p.folderSizes[it.path] ?: 0) else it }
            else -> p.rawItems
        }
        val byName = Comparator<FileItem> { a, b -> NaturalOrder.compare(a.name, b.name) }
        val order = when {
            query?.recent == true || p.location is Location.Trash -> compareByDescending<FileItem> { it.modified }.then(byName)
            query?.large == true || usage -> compareByDescending<FileItem> { it.size }.then(byName)
            else -> settings.sort.comparator()
        }
        p.items = source.sortedWith(order)
        p.sizeViewTotal = if (usage) source.sumOf { it.size } else 0L
        // Drop selected paths that are no longer listed, e.g. after a delete.
        val present = source.mapTo(HashSet()) { it.path }
        if (p.selection.any { it !in present }) p.selection = p.selection.filterTo(HashSet()) { it in present }
    }

    // ------------------------------------------------------------ search, sort, view

    /** Opens search in the focused pane; from the home page it searches all of internal storage. */
    fun openSearch() {
        if (location is Location.Home) navigate(Location.Disk(Storage.primaryRoot.absolutePath))
        pane.search = SearchQuery()
    }

    fun updateSearch(query: SearchQuery) {
        val typing = query.text != search?.text
        pane.search = query
        runSearch(pane, debounce = typing)
    }

    fun closeSearch() {
        resetSearch(pane)
        applyFilterAndSort(pane)
    }

    private fun resetSearch(p: FolderPane) {
        p.searchJob?.cancel()
        p.searchGeneration++
        p.search = null
        p.searching = false
        p.searchTruncated = false
        p.searchResults = emptyList()
    }

    /**
     * Searches [p]'s folder and everything below it. Matches are shown as they are
     * found. While typing, what is already listed is narrowed at once and the walk starts
     * after a short pause, so each keystroke does not start a search of its own.
     */
    private fun runSearch(p: FolderPane, debounce: Boolean = false) {
        p.searchJob?.cancel()
        val generation = ++p.searchGeneration
        val query = p.search?.takeIf { it.isActive }
        p.searchTruncated = false
        if (query == null) {
            p.searching = false
            p.searchResults = emptyList()
            applyFilterAndSort(p)
            return
        }
        val now = System.currentTimeMillis()
        fun matches(item: FileItem) = query.matches(item.name, item.isDirectory, item.size, item.modified, now)
        p.searchResults = p.searchResults.filter(::matches)
        applyFilterAndSort(p)
        p.searching = true
        val target = p.location
        p.searchJob = viewModelScope.launch {
            if (debounce) delay(250)
            // Only touched on the main thread; batches from the walk are posted here in order.
            val found = ArrayList<FileItem>()
            fun deliver(batch: List<FileItem>) {
                if (generation != p.searchGeneration) return
                found += batch
                p.searchResults = found.toList()
                applyFilterAndSort(p)
            }
            try {
                when (target) {
                    is Location.Disk -> {
                        val showHidden = settings.showHidden
                        val truncated = withContext(Dispatchers.IO) {
                            val job = coroutineContext.job
                            FileSearch.search(File(target.path), query, showHidden, now, Progress(isActive = { job.isActive }), FileClues::words) { batch ->
                                viewModelScope.launch { deliver(batch) }
                            }
                        }
                        if (generation == p.searchGeneration) p.searchTruncated = truncated
                    }
                    is Location.InArchive -> archives[target.archivePath]?.let { session ->
                        deliver(session.index.search(target.dir, FileSearch.MAX_RESULTS, ::matches))
                    }
                    // Walking a whole drive over the network would take too long; the open folder is filtered.
                    Location.Trash, is Location.Remote -> deliver(p.rawItems.filter(::matches))
                    Location.Home -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A folder that cannot be walked just ends the search with what was found.
            }
            if (generation == p.searchGeneration) {
                // Replaces the narrowed-down old results, also when nothing at all was found.
                p.searchResults = found.toList()
                p.searching = false
                applyFilterAndSort(p)
            }
        }
    }

    /** Extra text under a file's name in [p]: where a search result or a trashed item lives. */
    fun hintFor(p: FolderPane, item: FileItem): String? = when (val loc = p.location) {
        Location.Trash -> trashEntries[item.path]?.let { "from ${File(it.originalPath).parentFile?.name ?: "/"}" }
        is Location.Disk -> if (p.search?.isActive != true) null else {
            val parent = File(item.path).parent.orEmpty()
            if (parent == loc.path) null else "in ${parent.removePrefix(loc.path).trimStart('/')}"
        }
        is Location.InArchive -> if (p.search?.isActive != true) null else {
            val parent = ArchiveIndex.parentOf(item.path)
            if (parent == loc.dir) null else "in ${parent.removePrefix(loc.dir).trimStart('/')}"
        }
        Location.Home, is Location.Remote -> null
    }

    // ------------------------------------------------------------ storage usage

    /** Turns the storage usage view of the focused pane on or off. It stays on while moving between folders. */
    fun showSizes(on: Boolean) {
        val p = pane
        p.sizeView = on
        if (!on) {
            p.sizeJob?.cancel()
            p.sizing = false
            p.folderSizes = emptyMap()
        }
        applyFilterAndSort(p)
        computeSizes(p)
    }

    /** Opens a storage volume with the storage usage view on. */
    fun analyse(volume: Place) {
        openPlace(volume.path)
        showSizes(true)
    }

    /** Adds up the folders in [p]'s listing one by one, re-sorting as each size comes in. */
    private fun computeSizes(p: FolderPane) {
        p.sizeJob?.cancel()
        p.sizing = false
        if (!p.sizeView || p.location !is Location.Disk) return
        val pending = p.rawItems.filter { it.isDirectory && it.path !in p.folderSizes }
        if (pending.isEmpty()) return
        p.sizing = true
        p.sizeJob = viewModelScope.launch {
            for (dir in pending) {
                val size = withContext(Dispatchers.IO) {
                    val job = coroutineContext.job
                    FileSearch.folderSize(File(dir.path), Progress(isActive = { job.isActive }))
                }
                p.folderSizes = p.folderSizes + (dir.path to size)
                applyFilterAndSort(p)
            }
            p.sizing = false
        }
    }

    /** The storage volume [p]'s folder is on. */
    fun volumeOf(p: FolderPane): Place? =
        Storage.volumeRootOf(volumes, p.location.diskPath)?.let { root -> volumes.firstOrNull { it.path == root } }

    fun setSort(sort: SortOptions) = viewModelScope.launch { settingsRepo.setSort(sort) }
    fun setShowHidden(value: Boolean) = viewModelScope.launch { settingsRepo.setShowHidden(value) }
    fun setGridView(value: Boolean) = viewModelScope.launch { settingsRepo.setGridView(value) }
    fun setEditorWordWrap(value: Boolean) = viewModelScope.launch { settingsRepo.setEditorWordWrap(value) }
    fun setEditorLineNumbers(value: Boolean) = viewModelScope.launch { settingsRepo.setEditorLineNumbers(value) }
    fun setUseTrash(value: Boolean) = viewModelScope.launch { settingsRepo.setUseTrash(value) }
    fun setEditorFontSize(value: Float) = viewModelScope.launch { settingsRepo.setEditorFontSize(value.coerceIn(8f, 32f)) }

    // ------------------------------------------------------------ selection

    fun toggleSelection(item: FileItem) {
        pane.selection = if (item.path in selection) selection - item.path else selection + item.path
    }

    fun selectAll() {
        pane.selection = items.mapTo(HashSet()) { it.path }
    }

    fun clearSelection() {
        pane.selection = emptySet()
    }

    fun invertSelection() {
        pane.selection = items.mapNotNullTo(HashSet()) { item -> item.path.takeIf { it !in selection } }
    }

    /** Whether both sides of split view show a folder whose files can be told apart. */
    val canCompare: Boolean get() = isSplit && panes.all { it.location is Location.Disk || it.location is Location.Remote }

    /** Selects what the other side of split view does not have, or has in an older version, ready to be copied there. */
    fun compareSides() {
        if (!canCompare) return
        val other = panes.first { it !== pane }
        when {
            pane.location == other.location -> message("Both sides show the same folder")
            pane.loading || other.loading -> message("Still reading the folders. Try again in a moment.")
            pane.error != null || other.error != null -> message("One of the folders could not be read")
            else -> {
                val found = Compare.folders(items, other.rawItems, sameClock = panes.all { it.location is Location.Disk })
                pane.selection = found.all
                message(Compare.words(found)?.let { "$it. Copy, then paste on the other side." } ?: "The other side has everything that is here")
            }
        }
    }

    /** Puts the full path of [item] on the system clipboard. */
    fun copyPath(item: FileItem) {
        val clipboardManager = getApplication<Application>().getSystemService(android.content.ClipboardManager::class.java)
        clipboardManager.setPrimaryClip(android.content.ClipData.newPlainText("Path", item.path))
        clearSelection()
        message("Path copied")
    }

    val selectedItems: List<FileItem> get() = items.filter { it.path in selection }

    // ------------------------------------------------------------ clipboard

    fun copySelection(cut: Boolean) {
        val selected = selectedItems
        if (selected.isEmpty()) return
        clipboard = when (val loc = location) {
            is Location.Disk -> Clipboard.Files(selected.map { File(it.path) }, cut)
            is Location.InArchive -> {
                val session = archive ?: return
                Clipboard.Entries(session.file, session.format, session.password, selected.map { it.path }, loc.dir)
            }
            is Location.Remote -> Clipboard.Remote(loc.serverId, selected.map { it.toEntry() }, cut)
            Location.Trash, Location.Home -> return
        }
        clearSelection()
        val verb = when {
            location is Location.InArchive -> "ready to extract"
            cut -> "ready to move"
            else -> "ready to copy"
        }
        message("${selected.size} ${if (selected.size == 1) "item" else "items"} $verb. Open a folder and tap Paste.")
    }

    fun clearClipboard() {
        discardShared((clipboard as? Clipboard.Files)?.files.orEmpty())
        clipboard = null
    }

    /** What another app shared is a copy only FileFold has; unless deleted it would take up space for nothing. */
    private fun discardShared(files: List<File>) {
        val incoming = files.filter { it.path.startsWith("$appCache/$INCOMING_PREFIX") }
        if (incoming.isNotEmpty()) viewModelScope.launch(Dispatchers.IO) { incoming.forEach { it.delete() } }
    }

    val canPaste: Boolean get() = clipboard != null && (location is Location.Disk || location is Location.Remote)

    private var checkingPaste = false

    /** Pastes into the current folder, asking first what to do about names that are already taken there. */
    fun paste() {
        val clip = clipboard ?: return
        val loc = location
        if (!canPaste || checkingPaste) return
        checkingPaste = true
        viewModelScope.launch {
            val clashes = try {
                findClashes(clip, loc)
            } catch (_: IOException) {
                // The paste itself will run into the same trouble and explain it.
                emptyMap()
            } finally {
                checkingPaste = false
            }
            if (clipboard !== clip) return@launch
            if (clashes.isEmpty()) return@launch pasteInto(clip, loc, emptySet())
            val replaceable = clashes.filterValues { it }.keys
            dialog = BrowserDialog.PasteClash(clashes.keys.toList(), replaceable.size, clip.count, replacedGoToTrash(loc)) { choice ->
                dialog = null
                when (choice) {
                    PasteChoice.KEEP_BOTH -> pasteInto(clip, loc, emptySet())
                    PasteChoice.REPLACE -> pasteInto(clip, loc, replaceable)
                    PasteChoice.SKIP -> pasteWithout(clashes.keys, clip, loc)
                }
            }
        }
    }

    private fun replacedGoToTrash(loc: Location) = settings.useTrash && loc is Location.Disk && !Trash.isInTrash(loc.path)

    /**
     * The names in [clip] already taken in [loc], each with whether it may be replaced: only a file
     * by a file. Something pasted into the folder it is in does not clash with itself.
     */
    private suspend fun findClashes(clip: Clipboard, loc: Location): Map<String, Boolean> {
        /** Name, whether it is a folder, and whether it is already in [loc]. */
        val items: List<Triple<String, Boolean, Boolean>> = withContext(Dispatchers.IO) {
            when (clip) {
                is Clipboard.Files -> clip.files.map { Triple(it.name, it.isDirectory, loc is Location.Disk && it.parent == File(loc.path).path) }
                is Clipboard.Remote -> clip.entries.map {
                    val here = loc is Location.Remote && loc.serverId == clip.serverId && RemotePath.parent(it.path) == RemotePath.normalize(loc.path)
                    Triple(it.name, it.isDirectory, here)
                }
                is Clipboard.Entries -> emptyList()
            }
        }.filter { !it.third }
        if (items.isEmpty()) return emptyMap()
        /** Whether what is there under each taken name is a folder. */
        val taken: Map<String, Boolean> = when (loc) {
            is Location.Disk -> withContext(Dispatchers.IO) {
                items.map { File(loc.path, it.first) }.filter { it.exists() }.associate { it.name to it.isDirectory }
            }
            is Location.Remote -> withRemote(loc.serverId) { fs -> fs.list(loc.path) }.associate { it.name to it.isDirectory }
            else -> emptyMap()
        }
        return items.filter { it.first in taken }.associate { (name, isFolder) -> name to (!isFolder && taken[name] == false) }
    }

    /** Pastes [clip] except for the items called one of [names], which stay where they are. */
    private fun pasteWithout(names: Set<String>, clip: Clipboard, loc: Location) {
        val rest = when (clip) {
            is Clipboard.Files -> clip.copy(files = clip.files.filter { it.name !in names })
            is Clipboard.Remote -> clip.copy(entries = clip.entries.filter { it.name !in names })
            is Clipboard.Entries -> clip
        }
        if (rest.count == 0) return message("Nothing was pasted: every item was already there")
        if (clip is Clipboard.Files) discardShared(clip.files.filter { it.name in names })
        // A cut can be pasted once, and that is now. runTask takes it off the clipboard from here.
        val cut = (clip as? Clipboard.Files)?.cut ?: (clip as? Clipboard.Remote)?.cut
        if (cut == true && clipboard === clip) clipboard = rest
        pasteInto(rest, loc, emptySet())
    }

    private fun pasteInto(clip: Clipboard, loc: Location, replace: Set<String>) = when (loc) {
        is Location.Disk -> pasteToDisk(clip, File(loc.path), replace)
        is Location.Remote -> pasteToDrive(clip, loc, replace)
        else -> Unit
    }

    /** After files were replaced: shows the new contents of the one that is open, unless it has unsaved edits. */
    private suspend fun reopenReplaced(names: Set<String>, targetFor: (String) -> DetailTarget) = withContext(Dispatchers.Main) {
        val open = detail ?: return@withContext
        if (!open.isDirty && names.any { targetFor(it) == open.target }) loadDetail(open.target)
    }

    private fun pasteToDisk(clip: Clipboard, dest: File, names: Set<String>) {
        val toTrash = replacedGoToTrash(Location.Disk(dest.path))
        val replace = FileOps.Replace(names) { old ->
            if (toTrash) Trash.moveToTrash(listOf(old), ::volumeRootOf) else FileOps.delete(listOf(old), Progress.None)
        }
        val reopen = suspend { reopenReplaced(names) { DetailTarget.Disk(File(dest, it).path) } }
        when (clip) {
            is Clipboard.Files -> runTask(if (clip.cut) "Moving" else "Copying", clip = clip) { progress ->
                val done = if (clip.cut) FileOps.move(clip.files, dest, progress, replace) else FileOps.copy(clip.files, dest, progress, replace)
                reopen()
                UiMessage("${if (clip.cut) "Moved" else "Copied"} ${plural(done.size, "item")} to ${dest.name}")
            }
            is Clipboard.Entries -> extract(clip.archive, clip.format, clip.password, dest, clip.entries, clip.baseDir, clip)
            is Clipboard.Remote -> runTask(if (clip.cut) "Moving" else "Downloading", clip = clip) { progress ->
                val done = openForTransfer(clip.serverId, progress).use { fs ->
                    val files = RemoteTransfers.download(fs, clip.entries, dest, progress, replace)
                    if (clip.cut) RemoteTransfers.delete(fs, clip.entries, progress)
                    files
                }
                reopen()
                UiMessage("${if (clip.cut) "Moved" else "Downloaded"} ${plural(done.size, "item")} to ${dest.name}")
            }
        }
    }

    /** Pastes into a folder on a network drive: uploads from the phone, or moves and copies on the drives. */
    private fun pasteToDrive(clip: Clipboard, dest: Location.Remote, replace: Set<String>) {
        val reopen = suspend { reopenReplaced(replace) { DetailTarget.Remote(dest.serverId, RemotePath.join(dest.path, it)) } }
        val where = tabLabel(dest)
        when (clip) {
            is Clipboard.Files -> runTask(if (clip.cut) "Moving" else "Uploading", clip = clip) { progress ->
                val done = openForTransfer(dest.serverId, progress).use { fs -> RemoteTransfers.upload(fs, clip.files, dest.path, progress, replace) }
                reopen()
                if (clip.cut) FileOps.delete(clip.files, progress)
                UiMessage("${if (clip.cut) "Moved" else "Uploaded"} ${plural(done.size, "item")} to $where")
            }
            // Extracted on the phone first, then uploaded.
            is Clipboard.Entries -> runTask(
                "Extracting", clip = clip,
                onFailure = askArchivePassword(clip.archive, clip.password, clip) { pasteToDrive(clip.copy(password = it), dest, replace) },
            ) { progress ->
                val staging = File(appCache, "$TRANSFER_PREFIX${System.nanoTime()}").apply { mkdirs() }
                try {
                    Archives.extract(clip.archive, clip.format, staging, clip.password, clip.entries, clip.baseDir, progress)
                    val files = staging.listFiles().orEmpty().toList()
                    val done = openForTransfer(dest.serverId, progress).use { fs -> RemoteTransfers.upload(fs, files, dest.path, progress) }
                    UiMessage("Extracted ${plural(done.size, "item")} to $where")
                } finally {
                    staging.deleteRecursively()
                }
            }
            is Clipboard.Remote -> runTask(if (clip.cut) "Moving" else "Copying", clip = clip) { progress ->
                val done = openForTransfer(clip.serverId, progress).use { from ->
                    when {
                        // Within one drive a move is a rename, with nothing sent over the network.
                        clip.serverId == dest.serverId && clip.cut -> RemoteTransfers.move(from, clip.entries, dest.path, progress, replace)
                        clip.serverId == dest.serverId ->
                            RemoteTransfers.copyBetween(from, clip.entries, from, dest.path, File(appCache), progress, replace)
                        else -> openForTransfer(dest.serverId, progress).use { to ->
                            RemoteTransfers.copyBetween(from, clip.entries, to, dest.path, File(appCache), progress, replace)
                        }.also { if (clip.cut) RemoteTransfers.delete(from, clip.entries, progress) }
                    }
                }
                reopen()
                UiMessage("${if (clip.cut) "Moved" else "Copied"} ${plural(done.size, "item")} to $where")
            }
        }
    }

    // ------------------------------------------------------------ file operations

    fun createFolder(name: String) {
        val loc = location
        fileAction {
            if (loc is Location.Remote) {
                FileOps.validateName(name)?.let { throw IOException(it) }
                withRemote(loc.serverId) { fs ->
                    val path = RemotePath.join(loc.path, name)
                    if (fs.stat(path) != null) throw IOException("\"$name\" already exists")
                    fs.mkdir(path)
                }
            } else {
                FileOps.createFolder(currentDir() ?: return@fileAction, name)
            }
        }
    }

    fun createFile(name: String) = fileAction {
        val dir = currentDir() ?: return@fileAction
        val file = FileOps.createFile(dir, name)
        withContext(Dispatchers.Main) { showDetail(DetailTarget.Disk(file.path)) }
    }

    fun rename(item: FileItem, newName: String) {
        val loc = location
        if (loc is Location.Remote) renameOnDrive(loc.serverId, item, newName) else renameOnDisk(item, newName)
    }

    private fun renameOnDrive(serverId: String, item: FileItem, newName: String) = fileAction {
        FileOps.validateName(newName)?.let { throw IOException(it) }
        val target = RemotePath.join(RemotePath.parent(item.path), newName)
        withRemote(serverId) { fs ->
            // A change of case only is allowed on servers that ignore case, where the "other" name is this file.
            if (!target.equals(item.path, ignoreCase = true) && fs.stat(target) != null) throw IOException("\"$newName\" already exists")
            fs.rename(item.path, target)
        }
        withContext(Dispatchers.Main) {
            if (detail?.target == DetailTarget.Remote(serverId, item.path)) showDetail(DetailTarget.Remote(serverId, target))
            clearSelection()
        }
    }

    private fun renameOnDisk(item: FileItem, newName: String) = fileAction {
        val renamed = FileOps.rename(File(item.path), newName)
        withContext(Dispatchers.Main) {
            // Keep the detail pane pointing at the file under its new name.
            if ((detail?.target as? DetailTarget.Disk)?.path == item.path && detail?.isDirty != true) {
                showDetail(DetailTarget.Disk(renamed.path))
            }
            clearSelection()
        }
    }

    /** True when deleting from the current folder moves things to the trash rather than removing them. */
    val deletesToTrash: Boolean
        get() = settings.useTrash && (location as? Location.Disk)?.let { !Trash.isInTrash(it.path) } == true

    /** Deletes [items]: into the trash when it is in use and [permanently] is not asked for. */
    fun delete(items: List<FileItem>, permanently: Boolean = false) {
        val files = items.map { File(it.path) }
        clearSelection()
        val loc = location
        when {
            // Network drives have no trash: deleting there is for good, and the dialog says so.
            loc is Location.Remote -> {
                val entries = items.map { it.toEntry() }
                runTask("Deleting") { progress ->
                    openForTransfer(loc.serverId, progress).use { fs -> RemoteTransfers.delete(fs, entries, progress) }
                    UiMessage("Deleted ${plural(entries.size, "item")}")
                }
            }
            loc is Location.Trash -> {
                val entries = items.mapNotNull { trashEntries[it.path] }
                runTask("Deleting") { progress ->
                    Trash.purge(entries, progress)
                    UiMessage("Deleted ${plural(entries.size, "item")} for good")
                }
            }
            deletesToTrash && !permanently -> runTask("Moving to trash") { progress -> trash(files, progress) }
            else -> runTask("Deleting") { progress ->
                FileOps.delete(files, progress)
                UiMessage("Deleted ${plural(files.size, "item")}")
            }
        }
    }

    /** Moves [files] to the trash, and offers to undo that. */
    private fun trash(files: List<File>, progress: Progress): UiMessage {
        val entries = Trash.moveToTrash(files, ::volumeRootOf, progress)
        return UiMessage("Moved ${plural(entries.size, "item")} to the trash", "Undo") {
            viewModelScope.launch {
                try {
                    val restored = withContext(Dispatchers.IO) { Trash.restore(entries) }
                    message("Restored ${plural(restored.size, "item")}")
                } catch (e: IOException) {
                    message(e.message ?: "Could not restore")
                }
                loadAll()
            }
        }
    }

    /** Looks for files with the same contents in [folder]: the open one, or from the home page all of internal storage. */
    fun findDuplicates(folder: File = currentDir() ?: Storage.primaryRoot) {
        clearSelection()
        duplicates = DuplicatesSession(folder, settings.showHidden, viewModelScope)
    }

    /** Looks for what could go from the volume at [root]. */
    fun freeUpSpace(root: File = Storage.primaryRoot) {
        clearSelection()
        cleanup = CleanupSession(root, File(root, Environment.DIRECTORY_DOWNLOADS), settings.showHidden, viewModelScope)
    }

    fun closeCleanup() {
        cleanup?.stop()
        cleanup = null
    }

    /** Moves the files the user ticked to the trash, even if deleting usually goes around it. */
    fun trashCleanup() {
        val session = cleanup ?: return
        val report = session.report ?: return
        val chosen = session.chosen.withoutEdited()
        closeCleanup()
        runTask("Moving to trash") { progress ->
            val files = Cleanup.stillSame(report, chosen)
            if (files.isEmpty()) UiMessage("Nothing was deleted: the files have changed since") else trash(files, progress)
        }
    }

    /** Without the file that is open with changes that are not saved. */
    private fun Set<File>.withoutEdited(): Set<File> {
        val editing = (detail?.takeIf { it.isDirty }?.target as? DetailTarget.Disk)?.path
        return filterTo(HashSet()) { it.path != editing }
    }

    fun closeDuplicates() {
        duplicates?.stop()
        duplicates = null
    }

    /** Moves the copies the user left ticked to the trash, even if deleting usually goes around it. */
    fun trashDuplicates() {
        val session = duplicates ?: return
        val groups = session.groups.orEmpty()
        // A copy that is open with changes is no longer one.
        val chosen = session.chosen.withoutEdited()
        closeDuplicates()
        runTask("Moving to trash") { progress ->
            val files = Duplicates.stillSafe(groups, chosen)
            if (files.isEmpty()) UiMessage("Nothing was deleted: the files have changed since") else trash(files, progress)
        }
    }

    fun restoreFromTrash(items: List<FileItem>) {
        val entries = items.mapNotNull { trashEntries[it.path] }
        clearSelection()
        runTask("Restoring") { progress ->
            val restored = Trash.restore(entries, progress)
            val folder = restored.singleOrNull()?.parentFile ?: restored.map { it.parentFile }.distinct().singleOrNull()
            if (folder != null) {
                UiMessage("Restored ${plural(restored.size, "item")} to ${folder.name}", "Open") { navigate(Location.Disk(folder.path)) }
            } else {
                UiMessage("Restored ${plural(restored.size, "item")}")
            }
        }
    }

    fun emptyTrash() {
        val entries = trashEntries.values.toList()
        clearSelection()
        runTask("Emptying trash") { progress ->
            Trash.purge(entries, progress)
            UiMessage("Trash emptied")
        }
    }

    /** Renames several items at once; the snackbar offers to undo it. */
    fun batchRename(steps: List<BatchRename.Step>) {
        clearSelection()
        viewModelScope.launch {
            try {
                val renamed = withContext(Dispatchers.IO) { BatchRename.execute(steps) }
                message("Renamed ${plural(renamed.size, "item")}", "Undo") {
                    viewModelScope.launch {
                        try {
                            withContext(Dispatchers.IO) { BatchRename.undo(renamed) }
                            message("Old names restored")
                        } catch (e: IOException) {
                            message(e.message ?: "Could not undo the rename")
                        }
                        loadAll()
                    }
                }
            } catch (e: IOException) {
                message(e.message ?: "Could not rename")
            }
            loadAll()
        }
    }

    fun compress(files: List<File>, name: String, format: ArchiveFormat, password: String? = null) {
        val dir = currentDir() ?: return
        clearSelection()
        runTask("Compressing") { progress ->
            val target = FileOps.uniqueTarget(dir, "$name.${format.extension}")
            Archives.create(target, format, files, progress, password)
            UiMessage("Created ${target.name} (${Format.size(target.length())})")
        }
    }

    /** Opens the extract dialog for an archive on disk, or for the entries selected inside one. */
    fun promptExtract(archivePath: String, entries: List<String>? = null, baseDir: String = "") {
        viewModelScope.launch {
            val file = File(archivePath)
            val session = try {
                archives[archivePath] ?: openArchive(archivePath)
            } catch (e: IOException) {
                message(e.message ?: "Could not read archive")
                null
            } ?: return@launch
            // A single top-level item can go straight next to the archive without cluttering it.
            val roots = (entries ?: session.index.list("").map { it.path })
                .map { (if (baseDir.isEmpty()) it else it.removePrefix("$baseDir/")).substringBefore('/') }
                .toSet()
            dialog = BrowserDialog.Extract(file, session.format, entries, baseDir, singleRoot = roots.size == 1)
        }
    }

    /** Extracts into [dest], creating it if needed. [clip] is what was pasted, when this is a paste. */
    fun extract(
        archiveFile: File,
        format: ArchiveFormat,
        password: String?,
        dest: File,
        entries: List<String>?,
        baseDir: String,
        clip: Clipboard? = null,
    ) {
        clearSelection()
        val askPassword = askArchivePassword(archiveFile, password, clip) { extract(archiveFile, format, it, dest, entries, baseDir, clip) }
        runTask("Extracting", clip = clip, onFailure = askPassword) { progress ->
            val count = Archives.extract(archiveFile, format, dest, password, entries, baseDir, progress)
            UiMessage("Extracted ${plural(count, "file")} to ${dest.name}", "Open") { navigate(Location.Disk(dest.path)) }
        }
    }

    /** For [runTask]: when [archive] turned out to need a password, or another than [tried], asks for it and calls [retry]. */
    private fun askArchivePassword(archive: File, tried: String?, clip: Clipboard?, retry: (String) -> Unit) = { e: Throwable ->
        if (e is ArchivePasswordException) {
            requestPassword(
                archive.name,
                wrong = tried != null || e.wrongPassword,
                onSubmit = { pw ->
                    updatePassword(archive.path, pw)
                    retry(pw)
                },
                onCancel = { if (clipboard == null) clipboard = clip },
            )
            true
        } else {
            false
        }
    }

    /** Extract dialog confirmed. [folderName] is null to extract straight into the archive's folder. */
    fun confirmExtract(dialog: BrowserDialog.Extract, folderName: String?) {
        val parent = dialog.archive.parentFile ?: return
        val dest = if (folderName == null) parent else FileOps.uniqueTarget(parent, folderName)
        val password = archives[dialog.archive.path]?.password
        extract(dialog.archive, dialog.format, password, dest, dialog.entries, dialog.baseDir)
    }

    /** Works out an auto-sort with the saved settings, using [mode] and [moveFolders] for this run. */
    fun planAutoSort(mode: AutoSortMode, moveFolders: Boolean) {
        val dir = currentDir() ?: return
        val config = settings.autoSort.copy(mode = mode, moveFolders = moveFolders)
        viewModelScope.launch {
            val plan = withContext(Dispatchers.IO) { AutoSorter.plan(dir, config) }
            dialog = if (plan.moves.isEmpty()) {
                message("Nothing to sort here")
                null
            } else {
                BrowserDialog.AutoSortPreview(plan)
            }
        }
    }

    fun runAutoSort(plan: AutoSorter.Plan) {
        runTask("Sorting", counts = true) { progress ->
            val result = AutoSorter.execute(plan, progress)
            UiMessage("Sorted ${plural(result.moved.size, "item")} into ${plural(plan.summary.size, "folder")}", "Undo") {
                viewModelScope.launch {
                    val restored = withContext(Dispatchers.IO) { AutoSorter.undo(result) }
                    message("Restored ${plural(restored, "item")}")
                    loadAll()
                }
            }
        }
    }

    /** Has the AI suggest names and folders for [items]. Nothing changes before [applyOrganizer]. */
    fun organize(items: List<FileItem>) {
        val dir = currentDir() ?: return
        clearSelection()
        viewModelScope.launch {
            val files = withContext(Dispatchers.IO) { Organizer.candidates(items.map { File(it.path) }) }
            if (files.isEmpty()) {
                message("There are no files here to organize")
                return@launch
            }
            val app = getApplication<Application>()
            organizer = OrganizerSession(files, dir, { FileClues.of(app, it) }, viewModelScope, write = writer::write)
        }
    }

    fun closeOrganizer() {
        organizer?.stop()
        organizer = null
    }

    /** Carries out the suggestions the user left ticked. */
    fun applyOrganizer() {
        // Saving a file that is open with changes would bring it back under its old name.
        val editing = (detail?.takeIf { it.isDirty }?.target as? DetailTarget.Disk)?.path
        val moves = organizer?.chosenMoves.orEmpty().filter { it.source.path != editing }
        closeOrganizer()
        if (moves.isEmpty()) return
        viewModelScope.launch {
            try {
                // Not cut short when the app is closed; it is over in a moment.
                val result = withContext(NonCancellable + Dispatchers.IO) { Organizer.execute(moves, organizeJournal) }
                val stayed = if (result.failed > 0) " ${plural(result.failed, "file")} could not be changed." else ""
                if (result.moved > 0) message("Organized ${plural(result.moved, "file")}.$stayed", "Undo", ::undoOrganize) else message("Nothing was changed.$stayed")
            } catch (e: IOException) {
                message(e.message ?: "Could not organize")
            }
            noteOrganized()
            filesMoved()
        }
    }

    /** Puts back everything the last [applyOrganizer] changed, also after FileFold was closed. */
    fun undoOrganize() {
        viewModelScope.launch {
            try {
                val undone = withContext(NonCancellable + Dispatchers.IO) { Organizer.undo(organizeJournal) }
                val left = if (undone.left > 0) " ${plural(undone.left, "file")} could not go back, because the old name is taken." else ""
                message("Restored ${plural(undone.restored, "file")}.$left")
            } catch (e: IOException) {
                message(e.message ?: "Could not undo")
            }
            noteOrganized()
            filesMoved()
        }
    }

    private suspend fun noteOrganized() {
        organizedIn = withContext(Dispatchers.IO) { organizeJournal.read()?.moves.orEmpty().mapNotNullTo(HashSet()) { it.source.parent } }
    }

    fun share(items: List<FileItem>) {
        Launch.share(getApplication(), items.map { File(it.path) })
        clearSelection()
    }

    private fun currentDir(): File? = (location as? Location.Disk)?.path?.let(::File)

    /** Runs a quick file action off the main thread, reporting errors, then reloads. */
    private fun fileAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: IOException) {
                message(e.message ?: "Something went wrong")
            }
            loadAll()
        }
    }

    /**
     * Starts a long job and shows its progress dialog. The job belongs to the app, not to this
     * screen: it goes on when it is sent to the background or FileFold is closed (see [FileTasks]).
     *
     * [block] returns what to say when it is done. [clip] is what is being pasted: something that
     * can only be pasted once leaves the clipboard now, and comes back if the job fails.
     * [onFailure] may deal with an error itself by returning true.
     */
    private fun runTask(
        title: String,
        counts: Boolean = false,
        clip: Clipboard? = null,
        onFailure: (Throwable) -> Boolean = { false },
        block: suspend (Progress) -> UiMessage,
    ) {
        val once = when (clip) {
            is Clipboard.Files -> clip.cut
            is Clipboard.Remote -> clip.cut
            is Clipboard.Entries -> true
            null -> false
        }
        if (once && clipboard === clip) clipboard = null
        val task = FileTasks.start(getApplication(), owner = this, title, counts, block)
        taskFailures[task.id] = { e ->
            onFailure(e) || run {
                if (once && clipboard == null) clipboard = clip
                false
            }
        }
        shownTask = task
    }

    private fun onTaskEnded(outcome: TaskOutcome) {
        if (shownTask === outcome.task) shownTask = null
        val handled = outcome.error?.let { taskFailures[outcome.task.id]?.invoke(it) } ?: false
        taskFailures.remove(outcome.task.id)
        if (!handled) {
            // "Undo" and "Open" act on the screen that started the task, which may be long gone.
            val mine = outcome.task.owner === this
            message(outcome.text, outcome.message?.actionLabel.takeIf { mine }, outcome.message?.action.takeIf { mine })
        }
        filesMoved()
    }

    /** After files were deleted, moved or trashed: the open one may be among them. */
    private fun filesMoved() {
        panes.forEach { it.folderSizes = emptyMap() }
        val open = detail?.takeIf { !it.isDirty }?.target as? DetailTarget.Disk
        if (open != null && !File(open.path).exists()) closeDetail()
        loadAll()
    }

    /**
     * Takes in what another app shared: copied into FileFold first, as the other app may take its
     * link back at any time, then put on the clipboard to be pasted into any folder or drive.
     */
    fun receiveShared(uris: List<Uri>, text: String?, subject: String?) = whenReady {
        val app = getApplication<Application>()
        // Only links the other app has the right to hand out, never a bare path into FileFold's own data.
        val links = uris.filter { it.scheme == "content" }
        if (links.isEmpty() && text.isNullOrEmpty()) {
            message("There was nothing in that to save")
            return@whenReady
        }
        runTask("Receiving") { progress ->
            val dir = File(app.cacheDir, "$INCOMING_PREFIX${System.nanoTime()}").apply { mkdirs() }
            val files = try {
                if (links.isNotEmpty()) {
                    links.map { IncomingFiles.copyToCache(app, it, dir, progress) }
                } else {
                    val name = subject?.trim()?.take(60)?.takeIf { FileOps.validateName(it) == null } ?: "Shared text"
                    listOf(File(dir, "$name.txt").apply { writeText(text.orEmpty()) })
                }
            } catch (e: SecurityException) {
                dir.deleteRecursively()
                throw IOException("The other app did not let FileFold read this")
            } catch (e: Throwable) {
                dir.deleteRecursively()
                throw e
            }
            withContext(Dispatchers.Main) { clipboard = Clipboard.Files(files, cut = true) }
            UiMessage("${plural(files.size, "item")} ready to save. Open a folder and tap Paste.")
        }
    }

    // ------------------------------------------------------------ detail pane

    /** Opens [target] in the detail pane, asking first if the current file has unsaved edits. */
    fun showDetail(target: DetailTarget) {
        val current = detail
        if (current != null && current.target != target && current.isDirty) {
            val editor = (current.content as DetailContent.Text).editor
            dialog = BrowserDialog.UnsavedChanges(
                current.target.name,
                onSave = {
                    dialog = null
                    viewModelScope.launch {
                        if (saveEditor(editor)) showDetail(target)
                    }
                },
                onDiscard = {
                    dialog = null
                    editor.revert()
                    showDetail(target)
                },
            )
            return
        }
        detailRequest = target.key
        if (current?.target == target && current.content !is DetailContent.Failed) return
        loadDetail(target)
    }

    fun consumeDetailRequest() {
        detailRequest = null
    }

    /** Called by the detail pane when the navigator shows a key we have no state for (e.g. after process death). */
    fun restoreDetail(key: String) {
        if (detail?.target?.key == key) return
        DetailTarget.fromKey(key)?.let(::loadDetail)
    }

    fun closeDetail() {
        detailJob?.cancel()
        detail = null
    }

    /** Re-opens the current file as text even though it did not look like text. */
    fun forceOpenAsText() {
        val target = detail?.target ?: return
        loadDetail(target, forceText = true)
    }

    /** Shows the raw bytes of the file that is open in the detail pane. */
    fun openAsHex(info: FileInfo) {
        val current = detail ?: return
        val file = info.localFile ?: return
        detail = DetailState(current.target, DetailContent.Hex(file, info))
    }

    /** Goes back from the hex view to the file's usual preview. */
    fun reloadDetail() {
        detail?.target?.let(::loadDetail)
    }

    /** The viewable images next to the one that is open, for stepping through a folder. */
    fun siblingImages(path: String): List<FileItem> = panes
        .filter { it.location is Location.Disk }
        .map { p -> p.items.filter { !it.isDirectory && FileTypes.isPreviewableImage(it.name) } }
        .firstOrNull { list -> list.any { it.path == path } }
        .orEmpty()

    /**
     * Saves the open file and says how it went. The work belongs to the ViewModel, so folding or
     * turning the phone during a slow save to a drive does not break it off.
     */
    suspend fun saveEditor(editor: EditorSession, overwrite: Boolean = false): Boolean =
        viewModelScope.async { saveNow(editor, overwrite) }.await()

    private suspend fun saveNow(editor: EditorSession, overwrite: Boolean): Boolean {
        if (editor.saving) return false
        val name = editor.file.name
        return try {
            editor.save(overwrite)
            message("Saved $name" + editor.driveTitle?.let { " to $it" }.orEmpty())
            loadAll()
            true
        } catch (e: ChangedOnDriveException) {
            dialog = BrowserDialog.ChangedOnDrive(name) {
                dialog = null
                viewModelScope.launch { saveEditor(editor, overwrite = true) }
            }
            false
        } catch (e: IOException) {
            message("Could not save: ${e.message}")
            false
        }
    }

    private fun loadDetail(target: DetailTarget, forceText: Boolean = false) {
        detailJob?.cancel()
        detail = DetailState(target, DetailContent.Loading)
        detailJob = viewModelScope.launch {
            val content = try {
                when (target) {
                    is DetailTarget.Disk -> withContext(Dispatchers.IO) { diskContent(File(target.path), forceText) }
                    is DetailTarget.Entry -> entryContent(target, forceText)
                    is DetailTarget.Remote -> remoteContent(target, forceText)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ArchivePasswordException) {
                val archiveName = (target as? DetailTarget.Entry)?.archivePath?.let { File(it).name }.orEmpty()
                requestPassword(archiveName, e.wrongPassword,
                    onSubmit = { pw ->
                        (target as? DetailTarget.Entry)?.let { updatePassword(it.archivePath, pw) }
                        loadDetail(target, forceText)
                    },
                    onCancel = {},
                )
                DetailContent.Failed(e.message ?: "Password required")
            } catch (e: Exception) {
                DetailContent.Failed(e.message ?: "Could not open this file")
            }
            detail = DetailState(target, content)
        }
    }

    private fun diskContent(file: File, forceText: Boolean, entryRows: List<InfoRow>? = null, drive: EditorSession.Drive? = null): DetailContent {
        if (!file.exists()) throw IOException("\"${file.name}\" no longer exists")
        val kind = FileTypes.kindOf(file.name, file.isDirectory)
        val rows = entryRows ?: diskRows(file)
        val browsable = entryRows == null && file.isFile && ArchiveFormat.fromName(file.name) == null && ArchiveFormat.sniff(file) != null
        fun info(note: String? = null, canOpenAsText: Boolean = false) = DetailContent.Info(
            FileInfo(
                name = file.name,
                isDirectory = file.isDirectory,
                typeLabel = FileTypes.describe(file.name, file.isDirectory),
                rows = rows,
                localFile = file.takeIf { entryRows == null || it.isFile },
                browsableArchive = browsable,
                note = note,
                canOpenAsText = canOpenAsText,
            ),
        )
        if (file.isDirectory) return info()
        if (FileTypes.isPreviewableImage(file.name)) {
            return DetailContent.Image(file, info().info)
        }
        if (!forceText) {
            if (kind == FileKind.PDF) return DetailContent.Pdf(file, info().info)
            if (kind == FileKind.VIDEO || kind == FileKind.AUDIO) return DetailContent.Media(file, info().info, video = kind == FileKind.VIDEO)
        }
        val textCandidate = forceText || FileTypes.isText(file.name) || kind == FileKind.OTHER
        if (!textCandidate || browsable) return info()
        if (file.length() > TextDocument.EDIT_LIMIT) {
            val note = "This file is ${Format.size(file.length())}, too large for the built-in editor (limit ${Format.size(TextDocument.EDIT_LIMIT)})."
            return info(note = note.takeIf { FileTypes.isText(file.name) })
        }
        val bytes = file.readBytes()
        if (!forceText && TextDocument.looksBinary(bytes)) {
            return info(note = "This does not look like a text file.", canOpenAsText = true)
        }
        // A copy in the cache can only be edited if there is somewhere to send it back to.
        val writable = drive != null || file.canWrite() && !Trash.isInTrash(file.path) && !file.path.startsWith(appCache)
        return DetailContent.Text(EditorSession(file, readOnly = !writable, TextDocument.decode(bytes), drive))
    }

    private fun diskRows(file: File): List<InfoRow> = buildList {
        add(InfoRow("Type", FileTypes.describe(file.name, file.isDirectory)))
        if (file.isDirectory) {
            val children = file.listFiles().orEmpty()
            add(InfoRow("Contains", "${plural(children.count { it.isFile }, "file")}, ${plural(children.count { it.isDirectory }, "folder")}"))
            add(InfoRow("Total size", Format.size(FileOps.totalSize(listOf(file)))))
        } else {
            add(InfoRow("Size", "${Format.size(file.length())} (${"%,d".format(file.length())} bytes)"))
            add(InfoRow("MIME type", Launch.mimeType(file.name)))
            addAll(MediaInfo.rows(getApplication(), file))
        }
        trashEntries[file.absolutePath]?.let { entry ->
            add(InfoRow("Deleted from", File(entry.originalPath).parent ?: "/"))
            add(InfoRow("Deleted", Format.date(entry.deletedAt)))
        }
        add(InfoRow("Modified", Format.date(file.lastModified())))
        add(InfoRow("Location", file.parent ?: "/"))
        add(InfoRow("Permissions", buildString {
            append(if (file.canRead()) "Read" else "No read")
            append(if (file.canWrite()) " · Write" else " · Read only")
        }))
    }

    /** Pulls an entry out of its archive into the cache so it can be previewed. */
    private suspend fun entryContent(target: DetailTarget.Entry, forceText: Boolean): DetailContent {
        // openArchive has already asked for the password when it returns null.
        val session = openArchive(target.archivePath) ?: return DetailContent.Failed("This archive is password protected")
        val parentDir = ArchiveIndex.parentOf(target.entryPath)
        val item = session.index.list(parentDir).firstOrNull { it.path == target.entryPath }
            ?: throw IOException("\"${target.name}\" is not in this archive")
        val rows = buildList {
            add(InfoRow("Type", FileTypes.describe(item.name, false)))
            add(InfoRow("Size", Format.size(item.size)))
            if (item.compressedSize >= 0) {
                add(InfoRow("Compressed", Format.size(item.compressedSize) + (Format.ratio(item.compressedSize, item.size)?.let { " · $it" } ?: "")))
            }
            add(InfoRow("Modified", Format.date(item.modified)))
            add(InfoRow("In archive", "${session.file.name} › ${target.entryPath}"))
        }
        val previewable = FileTypes.isPreviewableImage(item.name) || FileTypes.isText(item.name) ||
            FileTypes.kindOf(item.name) in PREVIEWED_KINDS || forceText
        if (!previewable || item.size > PREVIEW_LIMIT) {
            return DetailContent.Info(
                FileInfo(item.name, false, FileTypes.describe(item.name, false), rows, null, false,
                    note = if (item.size > PREVIEW_LIMIT) "Too large to preview. Extract it to open." else null),
            )
        }
        val cached = File(previewCache, "${target.key.hashCode().toUInt()}/${item.name}")
        return withContext(Dispatchers.IO) {
            if (!cached.exists()) Archives.extractEntry(session.file, session.format, target.entryPath, cached, session.password)
            diskContent(cached, forceText, entryRows = rows)
        }
    }

    /** Downloads a file from a network drive into the cache to be shown. Text can be edited, and is sent back when saved. */
    private suspend fun remoteContent(target: DetailTarget.Remote, forceText: Boolean): DetailContent {
        val server = serverFor(target.serverId)
        val entry = withRemote(target.serverId) { it.stat(target.path) } ?: throw IOException("\"${target.name}\" no longer exists")
        val rows = buildList {
            add(InfoRow("Type", FileTypes.describe(entry.name, entry.isDirectory)))
            if (!entry.isDirectory) add(InfoRow("Size", "${Format.size(entry.size)} (${"%,d".format(entry.size)} bytes)"))
            if (entry.modified > 0) add(InfoRow("Modified", Format.date(entry.modified)))
            add(InfoRow("Location", "${server.title} › /${RemotePath.parent(entry.path)}"))
            add(InfoRow("Server", "${server.host} · ${server.protocol.name}"))
        }
        val previewable = FileTypes.isPreviewableImage(entry.name) || FileTypes.isText(entry.name) ||
            FileTypes.kindOf(entry.name) in PREVIEWED_KINDS || forceText
        if (entry.isDirectory || !previewable || entry.size > PREVIEW_LIMIT) {
            val note = if (!entry.isDirectory && entry.size > PREVIEW_LIMIT) "Too large to preview. Copy it to the phone to open it." else null
            return DetailContent.Info(
                FileInfo(entry.name, entry.isDirectory, FileTypes.describe(entry.name, entry.isDirectory), rows, null, false, note = note),
            )
        }
        val cached = File(previewCache, "${target.key.hashCode().toUInt()}/${entry.name}")
        val job = currentCoroutineContext().job
        withRemote(target.serverId) { fs ->
            // Downloaded again only if the file on the drive has changed since.
            if (cached.exists() && cached.length() == entry.size && cached.lastModified() == entry.modified) return@withRemote
            cached.parentFile?.mkdirs()
            val part = File(cached.path + ".part")
            try {
                part.outputStream().use { fs.read(entry.path, it, Progress(isActive = { job.isActive })) }
            } catch (e: Throwable) {
                part.delete()
                throw e
            }
            if (!part.renameTo(cached)) throw IOException("Could not keep a copy of \"${entry.name}\" to show")
            if (entry.modified > 0) cached.setLastModified(entry.modified)
        }
        var opened: RemoteEntry? = entry
        val drive = EditorSession.Drive(server.title) { overwrite ->
            val expected = opened.takeUnless { overwrite }
            var checked = false
            val saved = withRemote(target.serverId) { fs ->
                // Compared once only: if the connection drops half way and this is tried again, the
                // difference on the drive is our own half-written file.
                RemoteTransfers.saveBack(fs, cached, entry.path, expected.takeUnless { checked }) {
                    checked = true
                    opened = null
                }
            }
            opened = saved
            if (saved.modified > 0) cached.setLastModified(saved.modified)
        }
        return withContext(Dispatchers.IO) { diskContent(cached, forceText, entryRows = rows, drive = drive) }
    }

    // ------------------------------------------------------------ network drives

    /** What the side panel and breadcrumbs call a drive. */
    fun driveTitle(serverId: String): String = servers.firstOrNull { it.id == serverId }?.title ?: "Network drive"

    private suspend fun serverFor(id: String): RemoteServer =
        servers.firstOrNull { it.id == id }
            ?: settingsRepo.networkDrives.first().firstOrNull { it.id == id }
            ?: throw RemoteException("This network drive is no longer saved")

    /** Connects to a drive and shows its start folder in [p]. A failure is explained, with a way to fix the drive. */
    fun openServer(server: RemoteServer, p: FolderPane = pane) {
        val from = p.location
        viewModelScope.launch {
            p.loading = true
            try {
                askForLocalNetwork()
                val home = withRemote(server.id) { it.home }
                if (p.location == from) navigate(Location.Remote(server.id, home), p)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IdentityChangedException) {
                // The identity dialog is already showing.
            } catch (e: LocalNetworkBlockedException) {
                message(e.message.orEmpty(), "Allow") { allowLocalNetwork { openServer(server, p) } }
            } catch (e: IOException) {
                message(e.message ?: "Could not connect to ${server.title}", "Edit") { dialog = BrowserDialog.EditServer(server) }
            } finally {
                if (p.location == from) p.loading = false
            }
        }
    }

    /** Saves a new or changed drive. A new address forgets the identity accepted for the old one. */
    fun saveServer(server: RemoteServer) {
        val old = servers.firstOrNull { it.id == server.id }
        val sameServer = old != null && old.protocol == server.protocol && old.host == server.host && old.port == server.port
        val saved = server.copy(fingerprint = if (sameServer) old.fingerprint else "")
        viewModelScope.launch {
            settingsRepo.saveNetworkDrive(saved)
            if (old == null) openServer(saved)
            else if (panes.any { (it.location as? Location.Remote)?.serverId == saved.id }) loadAll()
        }
    }

    /** Forgets a drive. Tabs that showed it go back to the home page. */
    fun removeServer(server: RemoteServer) {
        viewModelScope.launch { settingsRepo.removeNetworkDrive(server.id) }
        disconnect(server.id)
        for (p in panes) {
            val onDrive = { loc: Location -> (loc as? Location.Remote)?.serverId == server.id }
            p.tabs = p.tabs.map { if (it.id != p.activeTabId && onDrive(it.location)) it.copy(location = Location.Home) else it }
            if (onDrive(p.location)) navigate(Location.Home, p)
        }
        if ((clipboard as? Clipboard.Remote)?.serverId == server.id) clipboard = null
        persistTabs()
        message("Removed ${server.title}")
    }

    /** Accepts a drive's new host key or certificate, after the user has been warned, and tries again. */
    fun trustIdentity(server: RemoteServer, fingerprint: String) {
        servers = servers.map { if (it.id == server.id) it.copy(fingerprint = fingerprint) else it }
        disconnect(server.id)
        viewModelScope.launch {
            settingsRepo.setDriveFingerprint(server.id, fingerprint)
            if (panes.any { (it.location as? Location.Remote)?.serverId == server.id }) loadAll() else openServer(server.copy(fingerprint = fingerprint))
        }
    }

    /** Tries the settings in the drive dialog: null when they work, else what went wrong. */
    suspend fun testServer(server: RemoteServer): String? {
        askForLocalNetwork()
        return withContext(Dispatchers.IO) {
            try {
                RemoteFs.open(server).use { fs -> fs.list(fs.home) }
                null
            } catch (e: IOException) {
                explainBlocked(server, e).message ?: "Could not connect"
            }
        }
    }

    private suspend fun listRemote(loc: Location.Remote): List<FileItem> {
        val showHidden = settings.showHidden
        return withRemote(loc.serverId) { fs -> fs.list(loc.path) }
            .filter { showHidden || !it.name.startsWith(".") }
            .map { FileItem(it.name, it.path, it.isDirectory, it.size, it.modified) }
    }

    private fun FileItem.toEntry() = RemoteEntry(name, path, isDirectory, size, modified)

    /**
     * Runs [block] on the drive's open connection, connecting first when there is none. A
     * connection that has gone stale (the server dropped it, the phone changed networks) is
     * replaced and [block] tried once more.
     */
    private suspend fun <T> withRemote(serverId: String, block: (RemoteFs) -> T): T {
        val server = serverFor(serverId)
        val connection = connections.getOrPut(serverId) { Connection() }
        return connection.lock.withLock {
            withContext(Dispatchers.IO) {
                connection.fs?.let { fs ->
                    try {
                        return@withContext block(fs)
                    } catch (_: RemoteException) {
                        runCatching { fs.close() }
                        connection.fs = null
                    }
                }
                connect(server).also { connection.fs = it }.let(block)
            }
        }
    }

    /**
     * A connection of its own for a long transfer, so browsing the drive meanwhile is not held up.
     * It connects again by itself when the network drops. Close it after use.
     */
    private fun openForTransfer(serverId: String, progress: Progress): RemoteFs =
        ReconnectingFs(progress) { runBlocking { connect(serverFor(serverId)) } }

    /** Connects to [server], remembering its identity the first time and asking the user about a changed one. */
    private suspend fun connect(server: RemoteServer): RemoteFs {
        val fs = try {
            RemoteFs.open(server)
        } catch (e: IdentityChangedException) {
            withContext(Dispatchers.Main) { dialog = BrowserDialog.IdentityChanged(server, e.newFingerprint) }
            throw e
        } catch (e: UnreachableException) {
            throw explainBlocked(server, e)
        }
        if (server.fingerprint.isEmpty() && fs.fingerprint.isNotEmpty()) {
            withContext(Dispatchers.Main) { servers = servers.map { if (it.id == server.id) it.copy(fingerprint = fs.fingerprint) else it } }
            settingsRepo.setDriveFingerprint(server.id, fs.fingerprint)
        }
        return fs
    }

    /** Closes a drive's open connection, if it has one. */
    private fun disconnect(serverId: String) {
        val connection = connections.remove(serverId) ?: return
        viewModelScope.launch(Dispatchers.IO) {
            connection.lock.withLock {
                runCatching { connection.fs?.close() }
                connection.fs = null
            }
        }
    }

    override fun onCleared() {
        // Logging off talks to the server, which is not allowed on the main thread.
        val open = connections.values.mapNotNull { it.fs }
        connections.clear()
        if (open.isNotEmpty()) Thread { open.forEach { runCatching { it.close() } } }.start()
    }

    // ------------------------------------------------------------ local network permission

    /** Set while FileFold waits for the user to answer Android's local network prompt, which the UI shows. */
    var localNetworkRequest by mutableStateOf<LocalNetworkRequest?>(null)
        private set
    private val localNetworkLock = Mutex()

    /**
     * Android 17 keeps apps off the home network, where most PCs and NAS boxes are, until the user
     * allows it (the "Nearby devices" permission). Servers on the internet need no permission.
     */
    private fun hasLocalNetwork(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
            getApplication<Application>().checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    /**
     * Shows Android's local network prompt when FileFold lacks the permission, and waits for the
     * answer. Called only on the user's own action: opening or testing a drive, or an "Allow"
     * button ([fromAllow]). Once the user has refused twice, Android stops showing the prompt.
     */
    private suspend fun askForLocalNetwork(fromAllow: Boolean = false) = localNetworkLock.withLock {
        if (hasLocalNetwork()) return@withLock
        val request = LocalNetworkRequest(fromAllow)
        withContext(Dispatchers.Main) { localNetworkRequest = request }
        try {
            request.answered.await()
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { localNetworkRequest = null }
        }
    }

    /** The UI reports that the user has answered the prompt. */
    fun localNetworkAnswered() {
        localNetworkRequest?.answered?.complete(Unit)
    }

    /** "Allow" on a blocked drive: asks again (or opens FileFold's settings), then runs [retry] once allowed. */
    private fun allowLocalNetwork(retry: () -> Unit) {
        viewModelScope.launch {
            askForLocalNetwork(fromAllow = true)
            if (hasLocalNetwork()) retry()
        }
    }

    /** An unreachable drive, put down to Android's local network rule when FileFold lacks the permission. */
    private fun explainBlocked(server: RemoteServer, e: IOException): IOException =
        if (e is UnreachableException && !hasLocalNetwork()) LocalNetworkBlockedException(server.host, e) else e

    // ------------------------------------------------------------ messages

    fun message(text: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        _messages.trySend(UiMessage(text, actionLabel, action))
    }

    private fun plural(count: Int, noun: String) = "$count $noun${if (count == 1) "" else "s"}"

    companion object {
        /** Largest archive entry pulled out automatically for a preview. */
        private const val PREVIEW_LIMIT = 64L * 1024 * 1024

        /** Kinds of archive entry worth pulling out for a preview, besides text and images. */
        /** Recent files listed on the home page. */
        private const val RECENT_ON_HOME = 8

        /** Under the cache folder: files opened from other apps that could not be read in place. */
        const val OPENED_DIR = "opened"

        /** Under the cache folder: files on their way between drives, and files other apps have shared. */
        private const val TRANSFER_PREFIX = "transfer-"
        private const val INCOMING_PREFIX = "incoming-"

        private val PREVIEWED_KINDS = setOf(FileKind.OTHER, FileKind.PDF, FileKind.AUDIO, FileKind.VIDEO)
    }
}

/** Android would not let FileFold reach a drive, because the user has not allowed local network access. */
private class LocalNetworkBlockedException(host: String, cause: Throwable) : RemoteException(
    "Android did not let FileFold reach $host. To reach computers on your network, FileFold needs the " +
        "Nearby devices permission (Settings > Apps > FileFold > Permissions).",
    cause,
)
