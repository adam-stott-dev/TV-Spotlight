package io.github.adamstottdev.tvspotlight.apps

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import io.github.adamstottdev.tvspotlight.search.Matcher

data class InstalledApp(
    val packageName: String,
    val label: String,
    val launchIntent: Intent,
    val icon: Drawable?,
)

/** The apps that show on the TV's home screen, plus phone apps if there are no TV ones. */
class AppIndex(private val context: Context) {

    @Volatile
    private var cache: List<InstalledApp>? = null

    fun all(): List<InstalledApp> = cache ?: load().also { cache = it }

    fun refresh() {
        cache = null
    }

    fun find(packageName: String): InstalledApp? = all().firstOrNull { it.packageName == packageName }

    /** Matching apps with their scores, best first. */
    fun search(query: String, limit: Int = 12): List<Pair<InstalledApp, Int>> =
        all().map { it to Matcher.score(query, it.label) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<InstalledApp, Int>> { it.second }.thenBy { it.first.label.length })
            .take(limit)

    private fun load(): List<InstalledApp> {
        val pm = context.packageManager
        val byPackage = LinkedHashMap<String, InstalledApp>()
        for (category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val query = Intent(Intent.ACTION_MAIN).addCategory(category)
            for (info in pm.queryIntentActivities(query, PackageManager.MATCH_ALL)) {
                val pkg = info.activityInfo.packageName
                if (pkg == context.packageName || byPackage.containsKey(pkg)) continue
                val launch = Intent(Intent.ACTION_MAIN)
                    .addCategory(category)
                    .setClassName(pkg, info.activityInfo.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                val icon = runCatching {
                    info.activityInfo.loadBanner(pm) ?: info.loadIcon(pm)
                }.getOrNull()
                byPackage[pkg] = InstalledApp(pkg, info.loadLabel(pm).toString(), launch, icon)
            }
        }
        return byPackage.values.sortedBy { it.label.lowercase() }
    }
}
