package io.github.adamstottdev.tvspotlight

import android.app.Application
import io.github.adamstottdev.tvspotlight.search.SearchActivity
import io.github.adamstottdev.updater.AppUpdater
import io.github.adamstottdev.updater.PromptGate
import io.github.adamstottdev.updater.UpdaterConfig

class SpotlightApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppUpdater.init(this, UpdaterConfig(owner = "adam-stott-dev", repo = "TV-Spotlight"))
        // Never cover the search popup or whatever the user is watching behind it.
        AppUpdater.promptGate = PromptGate { !SearchActivity.isShowing }
    }
}
