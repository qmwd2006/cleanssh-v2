package com.cleanssh.app.ssh.v2

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** Launch-screen frequent connections: one plain row per used host. */
internal class FrequentHostAdapter(
    private val context: Context,
    private val onOpen: (SshHost) -> Unit,
    private val onLongPress: (SshHost) -> Unit,
) : RecyclerView.Adapter<FrequentHostAdapter.Holder>() {
    private var items: List<Pair<SshHost, Int>> = emptyList()

    fun submit(values: List<Pair<SshHost, Int>>) {
        val old = items.size
        items = values
        if (old > 0) notifyItemRangeRemoved(0, old)
        if (values.isNotEmpty()) notifyItemRangeInserted(0, values.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(context).inflate(R.layout.item_frequent_host, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val (host, count) = items[position]
        holder.title.text = host.name
        holder.subtitle.text = when (count) {
            1 -> context.getString(R.string.connected_once)
            2 -> context.getString(R.string.connected_twice)
            else -> context.resources.getQuantityString(R.plurals.connected_x_times, count, count)
        }
        holder.itemView.setOnClickListener { onOpen(host) }
        holder.itemView.setOnLongClickListener {
            onLongPress(host)
            true
        }
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.item_title)
        val subtitle: TextView = view.findViewById(R.id.item_subtitle)
    }
}
