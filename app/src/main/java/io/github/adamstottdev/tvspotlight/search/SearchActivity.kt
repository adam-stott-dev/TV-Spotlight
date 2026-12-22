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
import io.github.adamstottdev.tvspotlight.tmdb.MediaType
import io.github.adamstottdev.tvspotlight.tmdb.Providers
import io.github.adamstottdev.tvspotlight.tmdb.TmdbClient
import io.github.adamstottdev.tvspotlight.tmdb.TmdbException
import io.github.adamstottdev.tvspotlight.tmdb.Title
import io.github.adamstottdev.tvspotlight.tmdb.WatchProvider
import io.github.adamstottdev.tvspotlight.watch.WatchApp
import io.github.adamstottdev.tvspotlight.watch.WatchAppStore
import io.github.adamstottdev.updater.AppUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * The popup: a search bar over whatever is on screen. It listens as soon as it opens,
 * and the keyboard is there as a backup.
 */
class SearchActivity : AppCompatActivity(), VoiceInput.Listener {

    private lateinit var prefs: Prefs
    private lateinit var voice: VoiceInput
    private lateinit var input: EditText
    private lateinit var mic: ImageButton
    private lateinit var status: TextView
    private lateinit var panel: View
    private lateinit var connecting: View
    private lateinit var scrim: View
    private lateinit var list: RecyclerView
    private lateinit var adapter: ResultsAdapter

    /** The film and TV search that results are shown from. */
    private var lookup: Lookup? = null
    private val providerLookups = HashMap<Pair<MediaType, Int>, Deferred<List<WatchProvider>>>()
    /** Waiting to open a title that was selected before we knew where to watch it. */
    private var openJob: Job? = null
    private var shownQuery = ""
    private var lastTitles: List<TitleResult>? = null
    private var lastTitlesQuery = ""
    private var titlesNote: Row.Note? = null
    private var loadingTitles = false
    /**
     * Highlight the first result whenever results change, so OK opens it. On after a spoken search
     * or pressing Search on the keyboard; off once the user types or moves the highlight.
     */
    private var keepTopFocused = false
    /** The user has moved the highlight since the mic was last started. */
    private var movedWhileListening = false
    /** Set while voice fills the box, so it isn't treated as typing. */
    private var settingFromVoice = false
    /** Set while settings or the update screen is opened from here. */
    private var openingOwnScreen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search)
        blurBehind()
        prefs = Prefs(this)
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
        // Rows are updated in place. Animating them would take the highlight off the row.
        list.itemAnimator = null

        findViewById<View>(R.id.scrim).setOnClickListener { finish() }
        mic.setOnClickListener {
            if (!voice.isListening) startListening()
            else {
                stopListening()
                // Finish the search with the words heard so far.
                search(input.text.toString(), immediate = true)
            }
        }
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

        loadApps()

        // Start listening once the popup is on screen, so it appears as fast as possible.
        if (savedInstanceState == null) window.decorView.post { begin() } else panel.visibility = View.VISIBLE
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Opened again while already showing: start a fresh search.
        setQuiet("")
        loadApps()
        begin()
    }

    private fun begin() {
        keepTopFocused = false
        clearSearch()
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
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode in MOVE_KEYS) {
            keepTopFocused = false
            movedWhileListening = true
            cancelOpening()
        }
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
        movedWhileListening = false
        cancelOpening()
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
        search(text, immediate = false, early = true)
    }

    override fun onFinal(text: String) {
        showConnecting(false)
        mic.isActivated = false
        status.text = ""
        setQuiet(text)
        keepTopFocused = !choosing()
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
            keepTopFocused = !choosing()
            search(input.text.toString(), immediate = true)
        }
    }

    /** The user has already moved into the results while talking. Leave the highlight there. */
    private fun choosing() = movedWhileListening && list.hasFocus()

    private fun setQuiet(text: String) {
        settingFromVoice = true
        input.setText(text)
        input.setSelection(text.length)
        settingFromVoice = false
    }

    // --- Searching ---------------------------------------------------------------------------

    /** A film and TV search. [early] while words are still being heard, so it may not be the last. */
    private class Lookup(val query: String, var early: Boolean) {
        var job: Job? = null
        /** The pause before asking is over. */
        var asked = false
    }

    /**
     * Searches for [query]. [early]: it's what has been heard so far, so films and TV are looked
     * up once the words pause, ready for when the user finishes.
     */
    private fun search(query: String, immediate: Boolean, early: Boolean = false) {
        cancelOpening()
        val q = query.trim()
        if (q.isEmpty()) {
            clearSearch()
            return
        }
        shownQuery = q
        if (!early) lookup?.early = false
        // Already looked up, or on its way, from the words heard so far.
        if (lookup?.let { it.query.equals(q, true) && (it.asked || !immediate) } == true) {
            render()
            return
        }
        lookup?.job?.cancel()
        lookup = null
        // Keep film results that still fit until the new ones come. Not when the search is
        // finished, as OK would open an old one, unless the user is already choosing from them.
        val keep = lastTitlesQuery.isNotEmpty() && q.startsWith(lastTitlesQuery, true) &&
            (!immediate || !keepTopFocused)
        if (!keep) {
            lastTitles = null
            lastTitlesQuery = ""
        }
        titlesNote = null
        val key = prefs.tmdbKey
        if (!BuildConfig.FILMS_AND_TV || key.isEmpty()) {
            loadingTitles = false
            if (BuildConfig.FILMS_AND_TV && !early) {
                titlesNote = Row.Note(getString(R.string.need_tmdb_key), NoteAction.OPEN_SETTINGS)
            }
            render()
            return
        }
        // Show a spinner, not "nothing found", until films and TV come back.
        loadingTitles = lastTitles == null
        render()
        val next = Lookup(q, early)
        lookup = next
        next.job = lifecycleScope.launch {
            if (!immediate) delay(if (early) SPEAKING_PAUSE_MS else TYPING_PAUSE_MS)
            next.asked = true
            lookUp(next, TmdbClient(key, prefs.region))
        }
    }

    private suspend fun lookUp(next: Lookup, client: TmdbClient) {
        val found = try {
            client.search(next.query)
        } catch (e: TmdbException) {
            lookupFailed(next, Row.Note(e.message ?: "", NoteAction.OPEN_SETTINGS))
            return
        } catch (e: java.io.IOException) {
            lookupFailed(next, Row.Note(getString(R.string.tmdb_offline)))
            return
        }
        // Show the titles straight away, then where to watch each one as it's found.
        showTitles(next, found.map { withApps(it.copy(providers = knownProviders(it))) })
        coroutineScope {
            for (title in found) {
                if (knownProviders(title) != null) continue
                launch {
                    val result = withApps(title.copy(providers = providersOf(client, title).await()))
                    showTitles(next, lastTitles.orEmpty().map { if (it.title.isSameAs(title)) result else it })
                }
            }
        }
    }

    private fun showTitles(from: Lookup, titles: List<TitleResult>) {
        if (lookup !== from) return
        lastTitles = titles
        lastTitlesQuery = from.query
        loadingTitles = false
        render()
    }

    private fun lookupFailed(from: Lookup, note: Row.Note) {
        if (lookup !== from) return
        // Next time, try again.
        lookup = null
        // Still talking: the full search will say if there's a problem.
        if (from.early) return
        titlesNote = note
        lastTitles = null
        lastTitlesQuery = ""
        loadingTitles = false
        render()
    }

    /** Where to watch a title, asking only once however many searches it turns up in. */
    private fun providersOf(client: TmdbClient, title: Title): Deferred<List<WatchProvider>> {
        val id = title.type to title.id
        return providerLookups.getOrPut(id) {
            lifecycleScope.async {
                try {
                    client.providers(title)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    providerLookups.remove(id)
                    emptyList()
                }
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun knownProviders(title: Title): List<WatchProvider>? =
        providerLookups[title.type to title.id]?.takeIf { it.isCompleted && !it.isCancelled }?.getCompleted()

    private fun clearSearch() {
        lookup?.job?.cancel()
        lookup = null
        cancelOpening()
        shownQuery = ""
        lastTitles = null
        lastTitlesQuery = ""
        titlesNote = null
        loadingTitles = false
        adapter.rows = startRows()
    }

    /** Reads the apps in the background, so searching never waits for them. */
    private fun loadApps() {
        lifecycleScope.launch {
            val before = AppIndex.loaded
            if (AppIndex.refresh(this@SearchActivity) != before && shownQuery.isNotEmpty()) render()
        }
    }

    private suspend fun withApps(title: Title): TitleResult {
        val installed = AppIndex.all(this)
        return withContext(Dispatchers.Default) {
            withApps(title, installed, WatchAppStore(this@SearchActivity).load(installed))
        }
    }

    private fun withApps(title: Title, installed: List<InstalledApp>, watchApps: List<WatchApp>): TitleResult {
        val providers = title.providers ?: return TitleResult(title, emptyList(), emptyList())
        val byPackage = installed.associateBy { it.packageName }
        // Which installed app each service TMDB lists is in.
        val serviceApps = providers.mapNotNull { p -> Providers.installedApp(p, installed)?.let { it.packageName to p } }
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
        val elsewhere = providers.filter { p -> options.none { it.provider?.id == p.id } }
        return TitleResult(title, options, elsewhere)
    }

    private fun render() {
        val notes = buildList {
            titlesNote?.let(::add)
            if (AppUpdater.availableUpdate(this@SearchActivity) != null) {
                add(Row.Note(getString(R.string.update_available), NoteAction.INSTALL_UPDATE))
            }
        }
        val apps = AppIndex.loaded
        val rows = ResultsBuilder.build(AppIndex.search(apps.orEmpty(), shownQuery), lastTitles, notes) +
            if (loadingTitles || apps == null) listOf(Row.Loading) else emptyList()
        val focused = list.focusedChild?.let(list::getChildAdapterPosition) ?: RecyclerView.NO_POSITION
        val focusedRow = adapter.rows.getOrNull(focused)
        adapter.rows = rows.ifEmpty { listOf(Row.Note(getString(R.string.no_results, shownQuery))) }
        // Films and TV can arrive after the apps and change the first result: keep it highlighted.
        if (keepTopFocused) focusFirstResult()
        // Nobody is moving through the list, so show it from the top.
        else if (focusedRow == null) list.scrollToPosition(0)
        // The highlighted result has gone: highlight the one in its place.
        else if (adapter.rows.none { it.isSameAs(focusedRow) }) focusNear(focused)
    }

    private fun focusNear(position: Int) {
        val nearest = adapter.rows.indices.filter { adapter.rows[it] is Row.App || adapter.rows[it] is Row.Media }
            .minByOrNull { abs(it - position) } ?: return
        list.scrollToPosition(nearest)
        list.post { list.layoutManager?.findViewByPosition(nearest)?.requestFocus() }
    }

    private fun focusFirstResult() {
        val position = adapter.rows.indexOfFirst { it is Row.App || it is Row.Media }
        if (position < 0) return
        list.scrollToPosition(0)
        list.post {
            // Unless the user has moved in the meantime.
            if (keepTopFocused) list.layoutManager?.findViewByPosition(position)?.requestFocus()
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
        if (result.checking) {
            openWhenChecked(result.title, ::openTitle)
            return
        }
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

    /** Selected before we know where to watch it: open it once we do, unless the user moves on. */
    private fun openWhenChecked(title: Title, open: (TitleResult) -> Unit) {
        // The choice is made, so don't let more words change the results.
        if (voice.isListening) stopListening()
        lookup?.early = false
        cancelOpening()
        status.text = getString(R.string.checking_where)
        openJob = lifecycleScope.launch {
            val client = TmdbClient(prefs.tmdbKey, prefs.region)
            val result = withApps(title.copy(providers = providersOf(client, title).await()))
            openJob = null
            status.text = ""
            open(result)
        }
    }

    private fun cancelOpening() {
        val job = openJob ?: return
        job.cancel()
        openJob = null
        status.text = ""
    }

    /** Choose which app to watch it in (also on Hold Select). */
    private fun chooseApp(result: TitleResult) {
        if (result.checking) {
            openWhenChecked(result.title, ::chooseApp)
            return
        }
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
        private const val SPEAKING_PAUSE_MS = 250L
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
