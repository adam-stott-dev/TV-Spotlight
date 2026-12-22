package io.github.adamstottdev.tvspotlight.search

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.adamstottdev.tvspotlight.AssistantRole
import io.github.adamstottdev.tvspotlight.BuildConfig
import io.github.adamstottdev.tvspotlight.Prefs
import io.github.adamstottdev.tvspotlight.R
import io.github.adamstottdev.tvspotlight.apps.AppIndex
import io.github.adamstottdev.tvspotlight.apps.InstalledApp
import io.github.adamstottdev.tvspotlight.launch.TitleLauncher
import io.github.adamstottdev.tvspotlight.settings.SettingsActivity
import io.github.adamstottdev.tvspotlight.tmdb.Providers
import io.github.adamstottdev.tvspotlight.tmdb.TmdbClient
import io.github.adamstottdev.tvspotlight.tmdb.TmdbException
import io.github.adamstottdev.tvspotlight.tmdb.Title
import io.github.adamstottdev.tvspotlight.watch.WatchApp
import io.github.adamstottdev.tvspotlight.watch.WatchAppStore
import io.github.adamstottdev.updater.AppUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The popup: a search bar over whatever is on screen. It listens as soon as it opens,
 * and the keyboard is there as a backup.
 */
class SearchActivity : AppCompatActivity(), VoiceInput.Listener {

    private lateinit var prefs: Prefs
    private lateinit var apps: AppIndex
    private lateinit var voice: VoiceInput
    private lateinit var input: EditText
    private lateinit var mic: ImageButton
    private lateinit var status: TextView
    private lateinit var panel: View
    private lateinit var connecting: View
    private lateinit var scrim: View
    private lateinit var list: RecyclerView
    private lateinit var adapter: ResultsAdapter

    private var searchJob: Job? = null
    private var lastTitles: List<TitleResult>? = null
    private var lastTitlesQuery = ""
    private var titlesNote: Row.Note? = null
    private var loadingTitles = false
    /**
     * Highlight the top result whenever results change, so OK opens it. On after a spoken search
     * or pressing Search on the keyboard; off once the user types or moves the highlight.
     */
    private var keepTopFocused = false
    /** Set while voice fills the box, so it isn't treated as typing. */
    private var settingFromVoice = false
    /** Set while settings or the update screen is opened from here. */
    private var openingOwnScreen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search)
        blurBehind()
        prefs = Prefs(this)
        apps = AppIndex(applicationContext)
        voice = VoiceInput(this, this)

        input = findViewById(R.id.query)
        mic = findViewById(R.id.mic)
        status = findViewById(R.id.status)
        panel = findViewById(R.id.panel)
        connecting = findViewById(R.id.connecting)
        scrim = findViewById(R.id.scrim)
        list = findViewById(R.id.results)

        adapter = ResultsAdapter(ImageLoader(lifecycleScope), ::onRowClicked, ::onRowLongClicked)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        findViewById<View>(R.id.scrim).setOnClickListener { finish() }
        mic.setOnClickListener { if (voice.isListening) stopListening() else startListening() }
        findViewById<ImageButton>(R.id.settings).setOnClickListener { openSettings() }

        input.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                if (!settingFromVoice) {
                    // Still typing: leave the focus in the search box.
                    keepTopFocused = false
                    if (voice.isListening) stopListening()
                    search(s?.toString().orEmpty(), immediate = false)
                }
            }

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                keepTopFocused = true
                search(input.text.toString(), immediate = true)
                true
            } else false
        }

        // Load the app list in the background so the first search is instant.
        lifecycleScope.launch(Dispatchers.IO) { apps.all() }

        // Start listening once the popup is on screen, so it appears as fast as possible.
        if (savedInstanceState == null) window.decorView.post { begin() } else panel.visibility = View.VISIBLE
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Opened again while already showing: start a fresh search.
        setQuiet("")
        begin()
    }

    private fun begin() {
        keepTopFocused = false
        apps.refresh()
        adapter.rows = startRows()
        input.requestFocus()
        fadeIn()
        if (prefs.listenOnOpen) {
            // Only "Connecting…" until the microphone is ready, then the search bar.
            showConnecting(true)
            startListening()
        } else {
            showConnecting(false)
            showKeyboard()
        }
    }

    /**
     * Blur what's playing behind the popup. Android only allows this from Android 12, and only
     * where the device turns it on, so on the Shield (Android 11) the background is just darkened.
     */
    private fun blurBehind() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (!windowManager.isCrossWindowBlurEnabled) return
        window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        window.attributes = window.attributes.apply { blurBehindRadius = BLUR_RADIUS }
    }

    /** Fade in the darkened background over whatever is playing. */
    private fun fadeIn() {
        scrim.animate().cancel()
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(FADE_MS).start()
    }

    private val connectingTimeout = Runnable { showConnecting(false) }
    private val showSpinner = Runnable { connecting.visibility = View.VISIBLE }

    private fun showConnecting(on: Boolean) {
        panel.removeCallbacks(connectingTimeout)
        panel.removeCallbacks(showSpinner)
        if (on) {
            // Only show the spinner if connecting takes a noticeable time.
            panel.postDelayed(showSpinner, SPINNER_DELAY_MS)
            panel.visibility = View.INVISIBLE
            // Don't wait for ever if the microphone never reports in.
            panel.postDelayed(connectingTimeout, CONNECT_TIMEOUT_MS)
        } else if (panel.visibility != View.VISIBLE) {
            connecting.visibility = View.GONE
            panel.alpha = 0f
            panel.visibility = View.VISIBLE
            panel.animate().alpha(1f).setDuration(FADE_MS).start()
        }
    }

    override fun onStart() {
        super.onStart()
        openingOwnScreen = false
        isShowing = true
        // Back from the assistant picker: drop the tip if it's done.
        if (input.text.isBlank()) adapter.rows = startRows()
    }

    /** Shown before anything is searched. */
    private fun startRows(): List<Row> {
        if (prefs.hideAssistantTip || AssistantRole.isDefault(this)) return emptyList()
        return listOf(
            Row.Note(getString(R.string.assistant_tip), NoteAction.SET_ASSISTANT),
            Row.Note(getString(R.string.assistant_tip_hide), NoteAction.HIDE_ASSISTANT_TIP),
        )
    }

    override fun onStop() {
        super.onStop()
        isShowing = false
        voice.stop()
        // A popup: once the user has gone to another app, it shouldn't come back on Back.
        // Our own screens (settings, updates) return here instead.
        if (!isChangingConfigurations && !openingOwnScreen) finish()
    }

    override fun onDestroy() {
        voice.stop()
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode in MOVE_KEYS) keepTopFocused = false
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // The search key, or a long press on the mic, while open: listen again.
        if (keyCode == KeyEvent.KEYCODE_SEARCH || keyCode == KeyEvent.KEYCODE_VOICE_ASSIST) {
            startListening()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // --- Voice -------------------------------------------------------------------------------

    private fun startListening() {
        keepTopFocused = false
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            return
        }
        if (!voice.isAvailable) {
            showConnecting(false)
            status.text = getString(R.string.voice_unavailable)
            showKeyboard()
            return
        }
        hideKeyboard()
        status.text = getString(R.string.starting_mic)
        mic.isActivated = true
        voice.start()
    }

    private fun stopListening() {
        voice.stop()
        mic.isActivated = false
        status.text = ""
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_MIC) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startListening()
        } else {
            showConnecting(false)
            status.text = getString(R.string.mic_denied)
            showKeyboard()
        }
    }

    override fun onListening() {
        showConnecting(false)
        status.text = getString(R.string.listening)
    }

    override fun onPartial(text: String) {
        showConnecting(false)
        setQuiet(text)
        search(text, immediate = false, appsOnly = true)
    }

    override fun onFinal(text: String) {
        showConnecting(false)
        mic.isActivated = false
        status.text = ""
        setQuiet(text)
        keepTopFocused = true
        search(text, immediate = true)
    }

    override fun onStopped(message: String?) {
        showConnecting(false)
        mic.isActivated = false
        // Something was typed or heard: no need to say the mic missed it.
        status.text = if (input.text.isEmpty()) message ?: getString(R.string.didnt_hear) else ""
        if (input.text.isEmpty()) showKeyboard()
        // Voice stopped after hearing some words: finish the search with them.
        else {
            keepTopFocused = true
            search(input.text.toString(), immediate = true)
        }
    }

    private fun setQuiet(text: String) {
        settingFromVoice = true
        input.setText(text)
        input.setSelection(text.length)
        settingFromVoice = false
    }

    // --- Searching ---------------------------------------------------------------------------

    private fun search(query: String, immediate: Boolean, appsOnly: Boolean = false) {
        searchJob?.cancel()
        val q = query.trim()
        if (q.isEmpty()) {
            loadingTitles = false
            adapter.rows = startRows()
            return
        }
        // Apps are local, so show them straight away, keeping film results that still fit.
        val keepTitles = lastTitles.takeIf { lastTitlesQuery.isNotEmpty() && q.startsWith(lastTitlesQuery, true) }
        // Also while words are still being heard: the full search runs once they are.
        val lookUpTitles = BuildConfig.FILMS_AND_TV && prefs.tmdbKey.isNotEmpty()
        // Show a spinner, not "nothing found", until films and TV come back.
        loadingTitles = lookUpTitles && keepTitles == null
        render(q, keepTitles)
        if (appsOnly || !BuildConfig.FILMS_AND_TV) return

        searchJob = lifecycleScope.launch {
            if (!immediate) delay(TYPING_PAUSE_MS)
            val key = prefs.tmdbKey
            if (key.isEmpty()) {
                titlesNote = Row.Note(getString(R.string.need_tmdb_key), NoteAction.OPEN_SETTINGS)
                render(q, null)
                return@launch
            }
            titlesNote = null
            val titles = try {
                val found = TmdbClient(key, prefs.region).search(q)
                withContext(Dispatchers.Default) {
                    val watchApps = WatchAppStore(this@SearchActivity).load(apps.all())
                    found.map { withApps(it, watchApps) }
                }
            } catch (e: TmdbException) {
                titlesNote = Row.Note(e.message ?: "", NoteAction.OPEN_SETTINGS)
                null
            } catch (e: java.io.IOException) {
                titlesNote = Row.Note(getString(R.string.tmdb_offline))
                null
            }
            lastTitles = titles
            lastTitlesQuery = q
            loadingTitles = false
            render(q, titles)
        }
    }

    private fun withApps(title: Title, watchApps: List<WatchApp>): TitleResult {
        val installed = apps.all()
        val byPackage = installed.associateBy { it.packageName }
        // Which installed app each service TMDB lists is in.
        val serviceApps = title.providers.mapNotNull { p -> Providers.installedApp(p, installed)?.let { it.packageName to p } }
        val options = watchApps.filter { it.enabled }.mapNotNull { w ->
            val app = byPackage[w.packageName] ?: return@mapNotNull null
            val provider = serviceApps.firstOrNull { it.first == w.packageName }?.second
            when {
                provider != null -> WatchOption(app, w, provider)
                w.hasEverything -> WatchOption(app, w, null)
                else -> null
            }
        }
        // Services that have it but aren't among the user's enabled apps.
        val elsewhere = title.providers.filter { p -> options.none { it.provider?.id == p.id } }
        return TitleResult(title, options, elsewhere)
    }

    private fun render(query: String, titles: List<TitleResult>?) {
        val notes = buildList {
            titlesNote?.let(::add)
            if (AppUpdater.availableUpdate(this@SearchActivity) != null) {
                add(Row.Note(getString(R.string.update_available), NoteAction.INSTALL_UPDATE))
            }
        }
        val rows = ResultsBuilder.build(apps.search(query), titles, notes) +
            if (loadingTitles) listOf(Row.Loading) else emptyList()
        adapter.rows = rows.ifEmpty { listOf(Row.Note(getString(R.string.no_results, query))) }
        // Films and TV can arrive after the apps and change the top result: keep it highlighted.
        if (keepTopFocused) focusFirstResult()
    }

    private fun focusFirstResult() {
        val position = adapter.rows.indexOfFirst { it is Row.App || it is Row.Media }
        if (position < 0) return
        list.post {
            list.scrollToPosition(position)
            list.post { list.layoutManager?.findViewByPosition(position)?.requestFocus() }
        }
    }

    // --- Opening results ---------------------------------------------------------------------

    private fun onRowClicked(row: Row) {
        when (row) {
            is Row.App -> if (TitleLauncher.openApp(this, row.app)) finish()
            is Row.Media -> openTitle(row.result)
            is Row.Note -> when (row.action) {
                NoteAction.OPEN_SETTINGS -> openSettings()
                NoteAction.INSTALL_UPDATE -> {
                    isShowing = false
                    if (!AppUpdater.showIfAvailable(this)) AppUpdater.checkNow(this)
                    // The update screen has its own task: close the popup so it isn't hidden
                    // behind it when the popup runs as the assistant (see openSettings).
                    finish()
                }
                NoteAction.SET_ASSISTANT -> openAssistantPicker()
                NoteAction.HIDE_ASSISTANT_TIP -> {
                    prefs.hideAssistantTip = true
                    adapter.rows = startRows()
                    input.requestFocus()
                }
                null -> Unit
            }
            is Row.Header, Row.Loading -> Unit
        }
    }

    private fun openAssistantPicker() {
        stopListening()
        openingOwnScreen = true
        if (AssistantRole.openPicker(this)) return
        // Android only lets the system open it, so ask the TV's own adb to.
        status.text = getString(R.string.assistant_opening)
        lifecycleScope.launch {
            val error = AssistantRole.openPickerWithAdb(this@SearchActivity)
            if (error == null) {
                status.text = ""
                return@launch
            }
            openingOwnScreen = false
            status.text = ""
            AlertDialog.Builder(this@SearchActivity)
                .setTitle(R.string.assistant_adb_title)
                .setMessage(getString(R.string.assistant_adb_message, error, AssistantRole.ADB_COMMAND))
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    private fun openSettings() {
        // Settings gets its own task and the popup closes. Opened with the mic button, the popup
        // runs as the TV's assistant, and Android keeps the assistant above every other task, so
        // screens Settings opens in their own task (the update screen, the installer) would show
        // up behind it.
        startActivity(
            Intent(this, SettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    /** Select: open in the user's top app that has it. */
    private fun openTitle(result: TitleResult) {
        val best = result.onYourApps.firstOrNull()
        if (best == null) {
            val where = result.elsewhere.take(3).joinToString(", ") { it.name }
            val msg = if (where.isEmpty()) getString(R.string.not_streaming, result.title.name)
            else getString(R.string.not_on_your_apps, result.title.name, where)
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            return
        }
        // On several of your apps: ask which one.
        if (result.onYourApps.size > 1) chooseApp(result) else openIn(result, best)
    }

    /** Choose which app to watch it in (also on Hold Select). */
    private fun chooseApp(result: TitleResult) {
        val choices = result.onYourApps
        if (choices.size < 2) {
            choices.firstOrNull()?.let { openIn(result, it) } ?: openTitle(result)
            return
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.watch_in, result.title.name))
            .setItems(choices.map { it.app.label }.toTypedArray()) { _, which -> openIn(result, choices[which]) }
            .show()
    }

    private fun onRowLongClicked(row: Row) {
        when (row) {
            is Row.Media -> chooseApp(row.result)
            else -> onRowClicked(row)
        }
    }

    private fun openIn(result: TitleResult, option: WatchOption) {
        val app = option.app
        when (TitleLauncher.open(this, app, result.title, option.settings.link)) {
            TitleLauncher.Result.TITLE_LINK, TitleLauncher.Result.SEARCH_LINK, TitleLauncher.Result.SEARCH_INTENT -> finish()
            TitleLauncher.Result.APP_HOME -> {
                Toast.makeText(this, getString(R.string.search_in_app, result.title.name, app.label), Toast.LENGTH_LONG).show()
                finish()
            }
            TitleLauncher.Result.FAILED ->
                Toast.makeText(this, getString(R.string.couldnt_open, app.label), Toast.LENGTH_LONG).show()
        }
    }

    // --- Keyboard ----------------------------------------------------------------------------

    private fun showKeyboard() {
        input.requestFocus()
        input.post {
            getSystemService(InputMethodManager::class.java)?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(input.windowToken, 0)
    }

    companion object {
        private const val REQ_MIC = 1
        private const val TYPING_PAUSE_MS = 400L
        private const val FADE_MS = 200L
        private val MOVE_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        )
        private const val SPINNER_DELAY_MS = 200L
        private const val BLUR_RADIUS = 40
        private const val CONNECT_TIMEOUT_MS = 5000L

        /** True while the popup is on screen, so update prompts wait. */
        @Volatile
        var isShowing = false
            private set
    }
}
