package com.cleanssh.app.ssh

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors

/** Card rows for the clone-style main shell. */
internal class HostCardAdapter(
    private val context: Context,
    private val onOpen: (SshHost) -> Unit,
    private val onMenu: (SshHost, TextView) -> Unit,
) : RecyclerView.Adapter<HostCardAdapter.Holder>() {
    private var items: List<SshHost> = emptyList()

    fun submit(values: List<SshHost>) {
        val old = items.size
        items = values
        if (old > 0) notifyItemRangeRemoved(0, old)
        if (values.isNotEmpty()) notifyItemRangeInserted(0, values.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val row = row(context).apply {
            addView(icon(context, "▤"))
            addView(textColumn(context))
            addView(more(context))
        }
        return Holder(card(context).apply { addView(row) })
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val host = items[position]
        holder.title.text = host.name
        val credential = SshCredentialStore.find(context, host.credentialId)
        val user = credential?.username?.takeIf { it.isNotBlank() } ?: host.user
        holder.subtitle.text = context.getString(R.string.connection_endpoint, user, host.host, host.port)
        holder.itemView.setOnClickListener { onOpen(host) }
        holder.more.setOnClickListener { onMenu(host, holder.more) }
    }

    class Holder(view: MaterialCardView) : RecyclerView.ViewHolder(view) {
        private val row = view.getChildAt(0) as LinearLayout
        val title: TextView = (row.getChildAt(1) as LinearLayout).getChildAt(0) as TextView
        val subtitle: TextView = (row.getChildAt(1) as LinearLayout).getChildAt(1) as TextView
        val more: TextView = row.getChildAt(2) as TextView
    }
}

internal class CredentialCardAdapter(
    private val context: Context,
    private val onOpen: (SshCredential) -> Unit,
) : RecyclerView.Adapter<CredentialCardAdapter.Holder>() {
    private var items: List<SshCredential> = emptyList()

    fun submit(values: List<SshCredential>) {
        val old = items.size
        items = values
        if (old > 0) notifyItemRangeRemoved(0, old)
        if (values.isNotEmpty()) notifyItemRangeInserted(0, values.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val row = row(context).apply {
            addView(icon(context, "◇"))
            addView(textColumn(context))
        }
        return Holder(card(context).apply { addView(row) })
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val credential = items[position]
        holder.title.text = credential.name
        val count = SshHostStore.load(context).count { it.credentialId == credential.id }
        val usage = if (count == 0) {
            context.getString(R.string.credential_unused)
        } else {
            context.resources.getQuantityString(R.plurals.credential_used, count, count)
        }
        holder.subtitle.text = context.getString(R.string.credential_summary, credential.username, usage)
        holder.itemView.setOnClickListener { onOpen(credential) }
    }

    class Holder(view: MaterialCardView) : RecyclerView.ViewHolder(view) {
        private val row = view.getChildAt(0) as LinearLayout
        val title: TextView = (row.getChildAt(1) as LinearLayout).getChildAt(0) as TextView
        val subtitle: TextView = (row.getChildAt(1) as LinearLayout).getChildAt(1) as TextView
    }
}

internal class ForwardCardAdapter(
    private val context: Context,
    private val onOpen: (SshForwardProfile) -> Unit,
    private val onToggle: (SshForwardProfile, Boolean) -> Unit,
) : RecyclerView.Adapter<ForwardCardAdapter.Holder>() {
    private var items: List<SshForwardProfile> = emptyList()

    fun submit(values: List<SshForwardProfile>) {
        val old = items.size
        items = values
        if (old > 0) notifyItemRangeRemoved(0, old)
        if (values.isNotEmpty()) notifyItemRangeInserted(0, values.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val row = row(context).apply {
            addView(icon(context, "⇄"))
            addView(textColumn(context))
            addView(SwitchCompat(context))
        }
        return Holder(card(context).apply { addView(row) })
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val forward = items[position]
        val host = SshHostStore.find(context, forward.hostId)
        val hostName = host?.name ?: context.getString(R.string.forward_no_hosts)
        holder.title.text = forward.name.ifBlank { forward.summary() }
        holder.subtitle.text = if (forward.name.isBlank()) {
            context.getString(R.string.forward_via, hostName)
        } else {
            context.getString(R.string.forward_via_summary, forward.summary(), hostName)
        }
        holder.itemView.setOnClickListener { onOpen(forward) }
        holder.toggle.setOnCheckedChangeListener(null)
        holder.toggle.isChecked = forward.enabled
        holder.toggle.setOnCheckedChangeListener { _, checked -> onToggle(forward, checked) }
    }

    class Holder(view: MaterialCardView) : RecyclerView.ViewHolder(view) {
        private val row = view.getChildAt(0) as LinearLayout
        val title: TextView = (row.getChildAt(1) as LinearLayout).getChildAt(0) as TextView
        val subtitle: TextView = (row.getChildAt(1) as LinearLayout).getChildAt(1) as TextView
        val toggle: SwitchCompat = row.getChildAt(2) as SwitchCompat
    }
}

internal class SnippetCardAdapter(
    private val context: Context,
    private val onOpen: (SshSnippet) -> Unit,
) : RecyclerView.Adapter<SnippetCardAdapter.Holder>() {
    private var items: List<SshSnippet> = emptyList()

    fun submit(values: List<SshSnippet>) {
        val old = items.size
        items = values
        if (old > 0) notifyItemRangeRemoved(0, old)
        if (values.isNotEmpty()) notifyItemRangeInserted(0, values.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val row = row(context).apply {
            addView(icon(context, "⌘"))
            addView(textColumn(context))
        }
        return Holder(card(context).apply { addView(row) })
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val snippet = items[position]
        holder.title.text = snippet.name
        holder.subtitle.text = snippet.command
        holder.itemView.setOnClickListener { onOpen(snippet) }
    }

    class Holder(view: MaterialCardView) : RecyclerView.ViewHolder(view) {
        private val row = view.getChildAt(0) as LinearLayout
        val title: TextView = (row.getChildAt(1) as LinearLayout).getChildAt(0) as TextView
        val subtitle: TextView = (row.getChildAt(1) as LinearLayout).getChildAt(1) as TextView
    }
}

private fun card(context: Context): MaterialCardView = MaterialCardView(context).apply {
    layoutParams = RecyclerView.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { setMargins(16, 4, 16, 4) }
    radius = 16f * context.resources.displayMetrics.density
    cardElevation = 0f
    strokeWidth = context.resources.displayMetrics.density.toInt()
    strokeColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant)
    setCardBackgroundColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerLow))
    isClickable = true
    isFocusable = true
    setContentPadding(12, 10, 12, 10)
}

private fun row(context: Context): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    layoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    )
}

private fun icon(context: Context, glyph: String): TextView = TextView(context).apply {
    text = glyph
    gravity = Gravity.CENTER
    setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
    setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
    val fill = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerHigh)
    background = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fill)
    }
    layoutParams = LinearLayout.LayoutParams(dp(context, 40), dp(context, 40)).apply { marginEnd = dp(context, 12) }
}

private fun textColumn(context: Context): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    addView(TextView(context).apply {
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
    })
    addView(TextView(context).apply {
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
        setPadding(0, dp(context, 2), 0, 0)
    })
}

private fun more(context: Context): TextView = TextView(context).apply {
    text = "⋮"
    gravity = Gravity.CENTER
    setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 20f)
    setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
    layoutParams = LinearLayout.LayoutParams(dp(context, 36), dp(context, 40))
    isClickable = true
    isFocusable = true
}

private fun dp(context: Context, value: Int): Int =
    (value * context.resources.displayMetrics.density).toInt()