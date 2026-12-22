package io.github.adamstottdev.tvspotlight.apps

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import io.github.adamstottdev.tvspotlight.search.Matcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

data class InstalledApp(
    val packageName: String,
    val label: String,
    val launchIntent: Intent,
    val icon: Drawable?,
)

/**
 * The apps that show on the TV's home screen, plus phone apps if there are no TV ones.
 * Kept for as long as the app is running, because reading every name and picture is slow.
 */
object AppIndex {

    /** What an app looked like when it was read. It changes when the app is updated. */
    private data class Key(val activity: String, val apk: String?, val locale: Locale)

    private class Entry(val key: Key, val app: InstalledApp)

    private val lock = Mutex()
    private var entries: Map<String, Entry> = emptyMap()

    /** The list as last read, or null if it hasn't been read yet. */
    @Volatile
    var loaded: List<InstalledApp>? = null
        private set

    /** The apps, waiting for them to be read if necessary. */
    suspend fun all(context: Context): List<InstalledApp> = withContext(Dispatchers.IO) {
        lock.withLock { loaded ?: read(context.applicationContext) }
    }

    /** Picks up apps installed, updated or removed since the last read. Quick if none were. */
    suspend fun refresh(context: Context): List<InstalledApp> = withContext(Dispatchers.IO) {
        lock.withLock { read(context.applicationContext) }
    }

    /** Apps in [apps] that match, with their scores, best first. */
    fun search(apps: List<InstalledApp>, query: String, limit: Int = 12): List<Pair<InstalledApp, Int>> =
        apps.map { it to Matcher.score(query, it.label) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<InstalledApp, Int>> { it.second }.thenBy { it.first.label.length })
            .take(limit)

    /** Only reads names and pictures of apps that are new or changed. */
    private fun read(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        val locale = context.resources.configuration.locales[0]
        val byPackage = LinkedHashMap<String, Entry>()
        for (category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val query = Intent(Intent.ACTION_MAIN).addCategory(category)
            for (info in pm.queryIntentActivities(query, PackageManager.MATCH_ALL)) {
                val pkg = info.activityInfo.packageName
                if (pkg == context.packageName || byPackage.containsKey(pkg)) continue
                val key = Key(info.activityInfo.name, info.activityInfo.applicationInfo.sourceDir, locale)
                val known = entries[pkg]
                if (known?.key == key) {
                    byPackage[pkg] = known
                    continue
                }
                val launch = Intent(Intent.ACTION_MAIN)
                    .addCategory(category)
                    .setClassName(pkg, info.activityInfo.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                val icon = runCatching {
                    info.activityInfo.loadBanner(pm) ?: info.loadIcon(pm)
                }.getOrNull()
                byPackage[pkg] = Entry(key, InstalledApp(pkg, info.loadLabel(pm).toString(), launch, icon))
            }
        }
        entries = byPackage
        return byPackage.values.map { it.app }.sortedBy { it.label.lowercase() }.also { loaded = it }
    }
}
