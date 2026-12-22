package io.github.adamstottdev.tvspotlight.settings

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.github.adamstottdev.tvspotlight.R
import io.github.adamstottdev.tvspotlight.apps.AppIndex
import io.github.adamstottdev.tvspotlight.apps.InstalledApp
import io.github.adamstottdev.tvspotlight.watch.KnownApps
import io.github.adamstottdev.tvspotlight.watch.WatchApp
import io.github.adamstottdev.tvspotlight.watch.WatchAppStore
import kotlinx.coroutines.runBlocking

/**
 * The apps films and TV open in. Top of the list is tried first. Select an app to turn it
 * on or off, move it, or change how it opens titles.
 */
class WatchAppsActivity : AppCompatActivity() {

    private lateinit var store: WatchAppStore
    private lateinit var installed: List<InstalledApp>
    private var apps = mutableListOf<WatchApp>()
    private lateinit var list: RecyclerView
    private val adapter = Adapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_watch_apps)
        store = WatchAppStore(this)
        installed = runBlocking { AppIndex.refresh(applicationContext) }
        apps = store.load(installed).toMutableList()
        list = findViewById(R.id.list)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
    }

    private fun label(pkg: String) = installed.firstOrNull { it.packageName == pkg }?.label ?: pkg

    private fun save(focus: Int) {
        store.save(apps)
        adapter.notifyDataSetChanged()
        list.post { list.layoutManager?.findViewByPosition(focus)?.requestFocus() }
    }

    private fun showOptions(index: Int) {
        val app = apps[index]
        val options = listOf(
            getString(if (app.enabled) R.string.watch_turn_off else R.string.watch_turn_on) to {
                apps[index] = app.copy(enabled = !app.enabled); save(index)
            },
            getString(R.string.watch_move_up) to {
                if (index > 0) { apps.add(index - 1, apps.removeAt(index)); save(index - 1) }
            },
            getString(R.string.watch_move_down) to {
                if (index < apps.size - 1) { apps.add(index + 1, apps.removeAt(index)); save(index + 1) }
            },
            getString(R.string.watch_move_top) to {
                apps.add(0, apps.removeAt(index)); save(0)
            },
            getString(if (app.hasEverything) R.string.watch_everything_off else R.string.watch_everything_on) to {
                apps[index] = app.copy(hasEverything = !app.hasEverything); save(index)
            },
            getString(R.string.watch_set_link) to { editLink(index) },
            getString(R.string.watch_remove) to { apps.removeAt(index); save(index.coerceAtMost(apps.size)) },
        )
        AlertDialog.Builder(this)
            .setTitle(label(app.packageName))
            .setItems(options.map { it.first }.toTypedArray()) { _, which -> options[which].second() }
            .show()
    }

    private fun editLink(index: Int) {
        val app = apps[index]
        val field = EditText(this).apply {
            setText(app.link)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            hint = "nuvio://tmdb/{tmdb_type}/{tmdb_id}"
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.watch_set_link)
            .setMessage(R.string.watch_link_help)
            .setView(field)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                apps[index] = app.copy(link = field.text.toString().trim()); save(index)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun addApp() {
        val listed = apps.map { it.packageName }.toSet()
        val choices = installed.filter { it.packageName !in listed }
        if (choices.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle(R.string.watch_add)
            .setItems(choices.map { it.label }.toTypedArray()) { _, which ->
                val pkg = choices[which].packageName
                apps.add(WatchApp(pkg, hasEverything = !KnownApps.isService(choices[which]), link = KnownApps.defaultLink(pkg)))
                save(apps.size - 1)
            }
            .show()
    }

    private fun reset() {
        AlertDialog.Builder(this)
            .setMessage(R.string.watch_reset_confirm)
            .setPositiveButton(R.string.watch_reset) { _, _ ->
                store.reset()
                apps = store.load(installed).toMutableList()
                save(0)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        // Rows: the apps, then "Add an app", then "Reset".
        override fun getItemCount() = apps.size + 2

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val v = holder.itemView
            val icon = v.findViewById<ImageView>(R.id.icon)
            val labelView = v.findViewById<TextView>(R.id.label)
            val detail = v.findViewById<TextView>(R.id.detail)
            v.isFocusable = true
            when (position) {
                apps.size -> {
                    icon.setImageResource(android.R.drawable.ic_input_add)
                    labelView.text = getString(R.string.watch_add)
                    detail.text = ""
                    v.setOnClickListener { addApp() }
                }
                apps.size + 1 -> {
                    icon.setImageDrawable(null)
                    labelView.text = getString(R.string.watch_reset)
                    detail.text = ""
                    v.setOnClickListener { reset() }
                }
                else -> {
                    val app = apps[position]
                    icon.setImageDrawable(installed.firstOrNull { it.packageName == app.packageName }?.icon)
                    labelView.text = "${position + 1}. ${label(app.packageName)}"
                    detail.text = listOfNotNull(
                        if (app.enabled) null else getString(R.string.watch_off),
                        if (app.hasEverything) getString(R.string.watch_everything) else null,
                        if (app.link.isNotBlank()) getString(R.string.watch_has_link) else null,
                    ).joinToString(" · ")
                    v.alpha = if (app.enabled) 1f else 0.5f
                    v.setOnClickListener { showOptions(holder.bindingAdapterPosition) }
                }
            }
            if (position >= apps.size) v.alpha = 1f
        }
    }
}
