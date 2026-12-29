package com.lighttube.app

import android.Manifest
import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import com.lighttube.app.ui.actionButton
import com.lighttube.app.ui.entryField
import com.lighttube.app.ui.dp
import android.text.format.Formatter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.lighttube.app.boost.DeviceHealth
import com.lighttube.app.clean.DuplicateScanner
import com.lighttube.app.data.Documents
import com.lighttube.app.databinding.ActivityExploreBinding
import com.lighttube.app.databinding.ViewLighttubeBrandBinding
import com.lighttube.app.download.DownloadQueue
import com.lighttube.app.network.MediaLinks
import com.lighttube.app.player.Playlist
import com.lighttube.app.player.VideoPlaybackActivity
import com.lighttube.app.vault.VaultActivity
import com.lighttube.app.web.WebTabs
import com.lighttube.app.whatsapp.StatusFolder
import java.util.concurrent.Executors

class ExploreActivity : AppCompatActivity() {
    private lateinit var binding: ActivityExploreBinding
    private val playlist by lazy { Playlist(this) }
    private val downloads by lazy { DownloadQueue(this) }
    private val tabs by lazy { WebTabs(this) }
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("appearance", MODE_PRIVATE) }
    private var exportUri: Uri? = null
    private var screenLink: Uri? = null
    private var showingSharedMedia = false
    private var scanGeneration = 0
    private var queueFilter = ""
    private var statusTree: Uri? = null
    private var statusFiles = emptyList<Uri>()
    private var scanTree: Uri? = null
    private var page = ""
    private var editor: EditText? = null
    private var poll: Runnable? = null
    private var showQueue = false

    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            VideoPlaybackActivity.open(this, uri)
        }
    }
    private val statusPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) openStatuses(uri)
    }
    private val statusFilesPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) openStatusFiles(uris.take(30))
    }
    private val cleanerPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scanDuplicates(uri)
    }
    private val exportPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val source = exportUri
        val destination = result.data?.data
        exportUri = null
        if (source != null && destination != null && result.resultCode == RESULT_OK) {
            if (source == destination) {
                message("Choose a different file.")
            } else {
                runWork({ Documents.copy(contentResolver, source, destination) }) { message("File saved.") }
            }
        }
    }
    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (page == "Settings") settings()
        message(if (granted) "Notifications enabled." else "Notifications are disabled.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityExploreBinding.inflate(layoutInflater)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, windowInsets ->
            val bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            windowInsets
        }
        setContentView(binding.root)
        val callback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = home()
        }
        backCallback = callback
        onBackPressedDispatcher.addCallback(this, callback)
        exportUri = savedInstanceState?.getString("exportUri")?.let(Uri::parse)
        when {
            savedInstanceState == null -> { home(); handleIncoming(intent) }
            savedInstanceState.getBoolean("downloadsVisible") -> queue(savedInstanceState.getString("queueFilter").orEmpty())
            savedInstanceState.getString("screenLink") != null ->
                savedInstanceState.getString("screenLink")?.let(MediaLinks::https)?.let(::showLink) ?: home()
            savedInstanceState.getBoolean("sharedMediaVisible") -> { home(); handleIncoming(intent) }
            else -> when (savedInstanceState.getString("page")) {
                "Playlist" -> showPlaylist()
                "Settings" -> settings()
                "Bookmarks" -> bookmarks()
                "Battery and memory" -> deviceHealth()
                "Photo cleaner" -> savedInstanceState.getString("scanTree")?.let { scanDuplicates(Uri.parse(it)) } ?: cleaner()
                "WhatsApp statuses" -> {
                    val tree = savedInstanceState.getString("statusTree")
                    val files = savedInstanceState.getStringArrayList("statusFiles").orEmpty()
                    when {
                        tree != null -> openStatuses(Uri.parse(tree))
                        files.isNotEmpty() -> openStatusFiles(files.map(Uri::parse))
                        else -> statuses()
                    }
                }
                else -> home()
            }
        }
        savedInstanceState?.getString("draft")?.let { editor?.setText(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("scanTree", scanTree?.toString())
        outState.putString("statusTree", statusTree?.toString())
        outState.putStringArrayList("statusFiles", ArrayList(statusFiles.map(Uri::toString)))
        outState.putString("page", page)
        outState.putString("draft", editor?.text?.toString())
        outState.putString("exportUri", exportUri?.toString())
        outState.putString("screenLink", screenLink?.toString())
        outState.putBoolean("sharedMediaVisible", showingSharedMedia)
        outState.putBoolean("downloadsVisible", showQueue)
        outState.putString("queueFilter", queueFilter)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncoming(intent)
    }

    private fun handleIncoming(intent: Intent) {
        intent.data?.toString()?.let(MediaLinks::https)?.let { showLink(it); return }
        val clips = intent.clipData ?: return
        val sources = (0 until minOf(clips.itemCount, 30)).mapNotNull { clips.getItemAt(it).uri }
        if (sources.isEmpty()) return
        screen("Shared media")
        showingSharedMedia = true
        val status = liveStatus("Reading shared files…")
        runWork({ describeMedia(sources) }, onError = { status.text = getString(R.string.share_error) }) { items ->
            status.text = if (items.isEmpty()) "No supported media available." else "Shared files: ${items.size}"
            items.forEach { item ->
                if (item.mime.startsWith("image/")) paragraph(item.name)
                else button("Play ${item.name}") { VideoPlaybackActivity.open(this, item.uri) }
            }
            val vaultMedia = items.filterNot { it.mime.startsWith("audio/") }.map { it.uri }
            if (vaultMedia.isNotEmpty()) button("Import photos and videos to vault") {
                VaultActivity.launch(this, vaultMedia)
            }
        }
    }

    private fun describeMedia(uris: List<Uri>) = uris.mapNotNull { uri ->
        val mime = runCatching { contentResolver.getType(uri) }.getOrNull().orEmpty()
        if (mime.substringBefore('/') in setOf("image", "video", "audio")) {
            StatusFolder.Item(Documents.name(contentResolver, uri), uri, mime)
        } else null
    }

    private fun home() {
        screen(getString(R.string.home_title), isHome = true)
        paragraph(getString(R.string.home_description))
        val input = field("Paste an HTTPS link", uri = true, submit = ::parseInput)
        button("Open link") { parseInput(input.text.toString()) }
        button("Use clipboard link") {
            val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            val clip = clipboard.primaryClip
            val value = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text else null
            parseInput(value?.toString().orEmpty())
        }
        heading("Your media")
        button("Playlist") { showPlaylist() }
        button("Downloads") { queue("") }
        button("Play a local file") { attempt { filePicker.launch(arrayOf("audio/*", "video/*")) } }
        button("Private vault") { VaultActivity.launch(this, emptyList()) }
        heading("Utilities")
        button("WhatsApp statuses") { statuses() }
        button("Bookmarks") { bookmarks() }
        button("Photo cleaner") { cleaner() }
        button("Battery and memory") { deviceHealth() }
        button("Settings") { settings() }
    }

    private fun parseInput(text: String) {
        val link = MediaLinks.fromText(text)
        if (link == null) {
            editor?.requestFocus()
            editor?.error = "Enter a valid HTTPS link."
        } else showLink(link)
    }

    private fun showLink(uri: Uri) {
        screen("Open link")
        screenLink = uri
        paragraph(uri.toString())
        val mime = MediaLinks.mime(uri)
        if (mime != null) {
            button("Stream in LightTube") { VideoPlaybackActivity.open(this, uri) }
            button("Add to playlist") {
                addTrack(Playlist.Track(uri, uri.lastPathSegment ?: uri.host.orEmpty()))
            }
            if (MediaLinks.isFile(uri)) {
                binding.content.actionButton("Download original file") { download ->
                    download.isEnabled = false
                    runWork({ downloads.enqueue(uri) }, onError = {
                        download.isEnabled = true
                        message("Could not start the download. Check available storage and try again.")
                    }) { queue("") }
                }
            }
        } else paragraph("This link opens as a web page. To download, use a direct media file URL.")
        button("Open in browser tab") { attempt { tabs.open(uri) } }
        button("Save bookmark") { tabs.save(uri); message("Bookmark saved.") }
    }

    private fun addTrack(track: Playlist.Track) {
        if (playlist.add(track)) showPlaylist() else message("Already in playlist.")
    }

    private fun showPlaylist() {
        screen("Playlist")
        val tracks = playlist.tracks()
        if (tracks.isEmpty()) {
            paragraph("Open a media link or select a finished download and choose Add to playlist.")
            button("Downloads") { queue("") }
            return
        }
        paragraph("Playback continues in the background. Edits apply the next time you start the playlist.")
        button("Play all") { VideoPlaybackActivity.playPlaylist(this, 0) }
        button("Now playing") { startActivity(Intent(this, VideoPlaybackActivity::class.java)) }
        tracks.forEachIndexed { index, track ->
            val source = if (track.downloadId >= 0) "Downloaded" else "Online"
            button("${index + 1}. ${track.title} · $source") {
                val actions = mutableListOf<Pair<String, () -> Unit>>()
                fun edit(destination: Int?) {
                    val changed = tracks.toMutableList()
                    changed.removeAt(index)
                    if (destination != null) changed.add(destination, track)
                    playlist.save(changed)
                    showPlaylist()
                }
                actions += "Play from here" to { VideoPlaybackActivity.playPlaylist(this, index) }
                if (index > 0) actions += "Move up" to { edit(index - 1) }
                if (index < tracks.lastIndex) actions += "Move down" to { edit(index + 1) }
                actions += "Remove from playlist" to { edit(null) }
                MaterialAlertDialogBuilder(this).setTitle(track.title)
                    .setItems(actions.map { it.first }.toTypedArray()) { _, i -> actions[i].second() }.show()
            }
        }
    }

    private fun queue(filter: String) {
        screen("Downloads")
        showQueue = true
        queueFilter = filter
        val input = field("Search download names", filter, submit = ::queue)
        button("Search or refresh") { queue(input.text.toString().trim()) }
        val generation = scanGeneration
        val summary = liveStatus("Loading downloads…")
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        binding.content.addView(rows)
        val buttons = mutableMapOf<Long, android.widget.Button>()
        var loading = false
        val refresh = object : Runnable {
            override fun run() {
                if (generation != scanGeneration || loading || !started) return
                loading = true
                runWork({ downloads.items() }, onError = {
                    loading = false
                    summary.text = getString(R.string.queue_error)
                }) { items ->
                    loading = false
                    if (generation != scanGeneration) return@runWork
                    val visible = items.filter { it.title.contains(filter, ignoreCase = true) }
                    val count = when {
                        items.isEmpty() -> "No downloads yet."
                        visible.isEmpty() -> "No matching downloads."
                        else -> "Downloads found: ${visible.size}"
                    }
                    if (summary.text != count) summary.text = count
                    val ids = visible.map { it.id }.toSet()
                    for (id in buttons.keys - ids) rows.removeView(buttons.remove(id))
                    for (item in visible) {
                        val state = when (item.status) {
                            DownloadManager.STATUS_SUCCESSFUL -> "Ready"
                            DownloadManager.STATUS_RUNNING -> item.progress?.let { "$it%" } ?: "Downloading"
                            DownloadManager.STATUS_PENDING -> "Queued"
                            DownloadManager.STATUS_PAUSED -> "Waiting for Android"
                            DownloadManager.STATUS_FAILED -> "Failed (code ${item.reason})"
                            else -> "Unknown status"
                        }
                        val label = "${item.title} · $state"
                        val row = buttons.getOrPut(item.id) { rows.actionButton(label) { downloadActions(item) } }
                        if (row.text != label) {
                            row.text = label
                            row.setOnClickListener { downloadActions(item) }
                        }
                    }
                    if (started && visible.any { it.status != DownloadManager.STATUS_SUCCESSFUL &&
                            it.status != DownloadManager.STATUS_FAILED }) {
                        binding.root.postDelayed(this, 2000)
                    }
                }
            }
        }
        poll = refresh
        refresh.run()
    }

    private var started = false

    override fun onStart() {
        super.onStart()
        started = true
        poll?.run()
    }

    override fun onStop() {
        started = false
        poll?.let { binding.root.removeCallbacks(it) }
        super.onStop()
    }

    private fun downloadActions(item: DownloadQueue.Item) {
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (item.status == DownloadManager.STATUS_SUCCESSFUL) {
            actions += "Play" to {
                val uri = downloads.open(item.id)
                if (uri == null) message("The downloaded file is unavailable.") else VideoPlaybackActivity.open(this, uri)
            }
            actions += "Add to playlist" to {
                val uri = downloads.open(item.id)
                if (uri == null) message("The downloaded file is unavailable.")
                else addTrack(Playlist.Track(uri, item.title, item.id))
            }
            actions += "Save a copy" to {
                val uri = downloads.open(item.id)
                if (uri == null) message("The downloaded file is unavailable.")
                else export(uri, item.title, contentResolver.getType(uri) ?: "application/octet-stream")
            }
        }
        if (item.status == DownloadManager.STATUS_FAILED) {
            actions += "Retry" to {
                val uri = MediaLinks.https(item.source)
                if (uri == null) message("The source link is unavailable.")
                else runWork({ downloads.enqueue(uri) }) { queue(queueFilter) }
            }
        }
        val active = item.status != DownloadManager.STATUS_SUCCESSFUL
        actions += (if (active) "Cancel or remove" else "Delete") to {
            MaterialAlertDialogBuilder(this).setTitle("Remove download?")
                .setMessage(item.title)
                .setNegativeButton("Keep", null)
                .setPositiveButton("Remove") { _, _ ->
                    runWork({ downloads.remove(item.id) }) { removed ->
                        playlist.save(playlist.tracks().filterNot { it.downloadId == item.id })
                        if (!removed) message("The download was already removed.")
                        queue(queueFilter)
                    }
                }.show()
        }
        MaterialAlertDialogBuilder(this).setTitle(item.title)
            .setItems(actions.map { it.first }.toTypedArray()) { _, index -> attempt(actions[index].second) }.show()
    }

    private fun bookmarks() {
        screen("Bookmarks")
        fun save(value: String) {
            val uri = MediaLinks.https(value)
            if (uri == null) editor?.error = "Enter a valid HTTPS link."
            else {
                tabs.save(uri)
                bookmarks()
            }
        }
        val link = field("HTTPS address", uri = true, submit = ::save)
        button("Add bookmark") { save(link.text.toString()) }
        val entries = tabs.bookmarks()
        if (entries.isEmpty()) paragraph("No saved bookmarks.")
        entries.forEach { uri ->
            button(uri.toString()) {
                MaterialAlertDialogBuilder(this).setTitle(uri.host)
                    .setItems(arrayOf("Open in LightTube", "Open in browser", "Remove")) { _, i ->
                        when (i) {
                            0 -> showLink(uri)
                            1 -> attempt { tabs.open(uri) }
                            else -> { tabs.remove(uri); bookmarks() }
                        }
                    }.show()
            }
        }
    }

    private fun statuses() {
        screen("WhatsApp statuses")
        paragraph("Choose .Statuses or the WhatsApp Media folder. If your device hides .Statuses, you can pick a saved image or video directly.")
        button("Choose folder") { attempt { statusPicker.launch(null) } }
        button("Choose saved status files") { attempt { statusFilesPicker.launch(arrayOf("image/*", "video/*")) } }
    }

    private fun openStatusFiles(files: List<Uri>) {
        statuses()
        statusFiles = files
        loadStatuses { describeMedia(files).filterNot { it.mime.startsWith("audio/") } }
    }

    private fun openStatuses(tree: Uri) {
        statuses()
        statusTree = tree
        loadStatuses { StatusFolder.list(this, tree) }
    }

    private fun loadStatuses(load: () -> List<StatusFolder.Item>) {
        val status = liveStatus("Reading statuses…")
        runWork(load, onError = { status.text = getString(R.string.status_error) }) { items ->
            status.text = if (items.isEmpty()) "No images or videos available." else "Statuses found: ${items.size}"
            items.forEach(::showStatus)
        }
    }

    private fun showStatus(item: StatusFolder.Item) {
        button(item.name) {
            MaterialAlertDialogBuilder(this).setTitle(item.name)
                .setItems(arrayOf(
                    if (item.mime.startsWith("video/")) "Play video" else "Open in image viewer",
                    "Save a copy", "Copy to vault"
                )) { _, which ->
                    when (which) {
                        0 -> if (item.mime.startsWith("video/")) VideoPlaybackActivity.open(this, item.uri)
                        else attempt {
                            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(item.uri, item.mime)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                        }
                        1 -> export(item.uri, item.name, item.mime)
                        else -> VaultActivity.launch(this, listOf(item.uri))
                    }
                }.show()
        }
    }

    private fun export(uri: Uri, name: String, mime: String) {
        exportUri = uri
        attempt {
            exportPicker.launch(Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name))
        }
    }

    private fun cleaner() {
        screen("Photo cleaner")
        paragraph("Scan one folder for byte-identical photos. You choose which copies to delete.")
        button("Choose folder to scan") { attempt { cleanerPicker.launch(null) } }
    }

    private fun scanDuplicates(tree: Uri) {
        cleaner()
        val generation = scanGeneration
        scanTree = tree
        val status = liveStatus("Scanning photos…")
        runWork({ DuplicateScanner.scan(this, tree) }, onError = { status.text = getString(R.string.scan_error) }) { result ->
            if (generation != scanGeneration) return@runWork
            status.text = getString(R.string.scan_result, result.matches.size, result.skipped)
            if (result.matches.isEmpty()) return@runWork
            button("Review duplicate copies") {
                val selected = BooleanArray(result.matches.size)
                val choices = result.matches.map {
                    "${it.duplicate.name ?: "Photo"} · keep ${it.original}"
                }.toTypedArray()
                MaterialAlertDialogBuilder(this).setTitle("Select copies to delete")
                    .setMultiChoiceItems(choices, selected) { _, index, checked -> selected[index] = checked }
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Continue") { _, _ ->
                        val files = result.matches.filterIndexed { index, _ -> selected[index] }
                        if (files.isEmpty()) return@setPositiveButton
                        MaterialAlertDialogBuilder(this).setTitle("Delete ${files.size} selected copies?")
                            .setNegativeButton("Keep", null)
                            .setPositiveButton("Delete") { _, _ ->
                                runWork({
                                    val freshMatches = DuplicateScanner.scan(this, tree).matches.associateBy { it.duplicate.uri }
                                    files.count { selectedFile ->
                                        val current = freshMatches[selectedFile.duplicate.uri]
                                        current != null && current.original == selectedFile.original &&
                                            runCatching { current.duplicate.delete() }.getOrDefault(false)
                                    }
                                }) { count ->
                                    message("Deleted $count of ${files.size} selected copies.")
                                    scanDuplicates(tree)
                                }
                            }.show()
                    }.show()
            }
        }
    }

    private fun deviceHealth() {
        screen("Battery and memory")
        val health = DeviceHealth.read(this)
        paragraph("Battery: ${health.battery?.let { "$it%" } ?: "Unavailable"}")
        paragraph("Battery saver: ${if (health.powerSaver) "On" else "Off"}")
        paragraph("Available memory: ${Formatter.formatShortFileSize(this, health.available)} of ${Formatter.formatShortFileSize(this, health.total)}")
        if (Build.VERSION.SDK_INT >= 22) {
            button("Battery saver settings") { attempt { startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) } }
        } else {
            button("Android settings") { attempt { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
        }
    }

    private fun settings() {
        screen("Settings")
        showBrand()
        paragraph(getString(R.string.app_version, BuildConfig.VERSION_NAME))
        button("Appearance") {
            val modes = intArrayOf(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.MODE_NIGHT_YES)
            MaterialAlertDialogBuilder(this).setTitle("Appearance")
                .setSingleChoiceItems(arrayOf("System", "Light", "Dark"), modes.indexOf(AppCompatDelegate.getDefaultNightMode())) { dialog, i ->
                    prefs.edit().putInt("mode", modes[i]).apply()
                    dialog.dismiss()
                    AppCompatDelegate.setDefaultNightMode(modes[i])
                }.setNegativeButton("Cancel", null).show()
        }
        if (Build.VERSION.SDK_INT >= 33 && !NotificationManagerCompat.from(this).areNotificationsEnabled()) button("Enable notifications") {
            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        button("Manage notifications") {
            attempt {
                val intent = if (Build.VERSION.SDK_INT >= 26) {
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                } else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                startActivity(intent)
            }
        }
        paragraph("Downloads and bookmarks are stored on this device. Browser tabs use your chosen browser.")
    }

    private fun screen(title: String, isHome: Boolean = false) {
        poll?.let { binding.root.removeCallbacks(it) }
        poll = null
        statusTree = null
        statusFiles = emptyList()
        scanTree = null
        page = title
        val editorWasFocused = editor?.hasFocus() == true
        editor = null
        this.title = title
        ViewCompat.setAccessibilityPaneTitle(binding.content, title)
        scanGeneration++
        showQueue = false
        screenLink = null
        showingSharedMedia = false
        if (editorWasFocused) {
            androidx.core.view.WindowCompat.getInsetsController(window, binding.root)
                .hide(WindowInsetsCompat.Type.ime())
        }
        binding.content.removeAllViews()
        binding.root.scrollTo(0, 0)
        backCallback?.isEnabled = !isHome
        if (isHome) showBrand()
        else button("Home") { home() }
        heading(title, 30f)
    }

    private fun showBrand() {
        ViewLighttubeBrandBinding.inflate(layoutInflater, binding.content, true)
    }

    private var backCallback: OnBackPressedCallback? = null

    private fun heading(title: String, size: Float = 21f) = paragraph(title).apply {
        textSize = size
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        ViewCompat.setAccessibilityHeading(this, true)
    }

    private fun liveStatus(value: String) = paragraph(value).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private fun paragraph(value: String): TextView = TextView(this).apply {
        text = value
        textSize = 16f
        setPadding(0, dp(6), 0, dp(8))
        binding.content.addView(this)
    }

    private fun field(label: String, value: String = "", uri: Boolean = false, submit: (String) -> Unit) =
        binding.content.entryField(label, value, uri, submit).also { editor = it }

    private fun button(label: String, action: () -> Unit) {
        binding.content.actionButton(label) { action() }
    }

    private fun <T> runWork(work: () -> T, onError: (() -> Unit)? = null, complete: (T) -> Unit) {
        val generation = scanGeneration
        worker.execute {
            val result = runCatching(work)
            runOnUiThread {
                if (!isDestroyed && !isFinishing && generation == scanGeneration) result.fold(complete) {
                    if (onError != null) onError() else message("The operation could not be completed.")
                }
            }
        }
    }

    private fun attempt(action: () -> Unit) {
        runCatching(action).onFailure { message("No compatible app or file provider is available.") }
    }

    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
