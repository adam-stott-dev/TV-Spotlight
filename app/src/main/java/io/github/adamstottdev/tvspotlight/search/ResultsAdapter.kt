package io.github.adamstottdev.tvspotlight.search

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import io.github.adamstottdev.tvspotlight.R
import io.github.adamstottdev.tvspotlight.tmdb.MediaType
import io.github.adamstottdev.tvspotlight.tmdb.WatchProvider

class ResultsAdapter(
    private val images: ImageLoader,
    private val onClick: (Row) -> Unit,
    private val onLongClick: (Row) -> Unit = {},
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    var rows: List<Row> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun getItemCount() = rows.size

    override fun getItemViewType(position: Int) = when (rows[position]) {
        is Row.Header -> R.layout.item_header
        is Row.App -> R.layout.item_app
        is Row.Media -> R.layout.item_media
        is Row.Note -> R.layout.item_note
        Row.Loading -> R.layout.item_loading
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(viewType, parent, false)
        return object : RecyclerView.ViewHolder(view) {}
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val v = holder.itemView
        when (val row = rows[position]) {
            is Row.Header -> (v as TextView).text = row.text
            is Row.App -> {
                v.findViewById<ImageView>(R.id.icon).setImageDrawable(row.app.icon)
                v.findViewById<TextView>(R.id.label).text = row.app.label
                v.findViewById<TextView>(R.id.detail).text = v.context.getString(R.string.open_app)
                clickable(v, row)
            }
            is Row.Media -> {
                val t = row.result.title
                images.load(t.posterUrl, v.findViewById(R.id.poster))
                v.findViewById<TextView>(R.id.label).text = t.name
                val kind = if (t.type == MediaType.MOVIE) "Film" else "TV"
                v.findViewById<TextView>(R.id.detail).text = listOfNotNull(kind, t.year).joinToString(" · ")
                v.findViewById<TextView>(R.id.providers).text = providerLine(row.result)
                clickable(v, row)
            }
            Row.Loading -> Unit
            is Row.Note -> {
                (v as TextView).text = row.text
                v.isFocusable = row.action != null
                v.setOnClickListener(if (row.action != null) View.OnClickListener { onClick(row) } else null)
            }
        }
    }

    private fun clickable(v: View, row: Row) {
        v.isFocusable = true
        v.setOnClickListener { onClick(row) }
        v.setOnLongClickListener { onLongClick(row); true }
    }

    private fun providerLine(r: TitleResult): String {
        val services = r.onYourApps.filter { it.provider != null }
            .map { o -> o.app.label + suffix(o.provider!!.kind) }.distinct()
        val anything = r.onYourApps.filter { it.provider == null }.map { it.app.label }
        if (services.isNotEmpty() || anything.isNotEmpty()) {
            val on = if (services.isNotEmpty()) "On " + services.joinToString(", ") else "Not streaming on your apps"
            return if (anything.isEmpty()) on else on + "  ·  " + anything.joinToString(", ")
        }
        if (r.elsewhere.isNotEmpty()) {
            return "Not on your apps. On " + r.elsewhere.take(3).joinToString(", ") { it.name + suffix(it.kind) }
        }
        return "No streaming found"
    }

    private fun suffix(kind: WatchProvider.Kind) = when (kind) {
        WatchProvider.Kind.STREAM, WatchProvider.Kind.FREE, WatchProvider.Kind.ADS -> ""
        WatchProvider.Kind.RENT -> " (rent)"
        WatchProvider.Kind.BUY -> " (buy)"
    }
}
