package com.cleanssh.app.ssh.v2

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.materialswitch.MaterialSwitch

internal class ForwardRowAdapter(
    private val context: Context,
    private val onOpen: (SshForwardProfile) -> Unit,
    private val onToggle: (SshForwardProfile, Boolean) -> Unit,
    private val onLongPress: (SshForwardProfile) -> Unit = {},
) : RecyclerView.Adapter<ForwardRowAdapter.Holder>() {
    private var items: List<SshForwardProfile> = emptyList()

    fun submit(values: List<SshForwardProfile>) {
        val old = items.size
        items = values
        if (old > 0) notifyItemRangeRemoved(0, old)
        if (values.isNotEmpty()) notifyItemRangeInserted(0, values.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(context).inflate(R.layout.item_forward, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val forward = items[position]
        holder.title.text = forward.name.ifBlank { forward.summary() }
        val host = SshHostStore.find(context, forward.hostId)
        holder.subtitle.text = if (host != null) {
            context.getString(R.string.forward_for, host.name)
        } else {
            context.getString(R.string.invalid_connection)
        }
        holder.toggle.setOnCheckedChangeListener(null)
        holder.toggle.isChecked = forward.enabled
        holder.toggle.setOnCheckedChangeListener { _, checked -> onToggle(forward, checked) }
        holder.itemView.setOnClickListener { onOpen(forward) }
        holder.itemView.setOnLongClickListener {
            onLongPress(forward)
            true
        }
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.item_title)
        val subtitle: TextView = view.findViewById(R.id.item_subtitle)
        val toggle: MaterialSwitch = view.findViewById(R.id.item_toggle)
    }
}

internal class HostRowAdapter(
    private val context: Context,
    private val onOpen: (SshHost) -> Unit,
    private val onLongPress: (SshHost) -> Unit = {},
) : RecyclerView.Adapter<HostRowAdapter.Holder>() {
    private var items: List<SshHost> = emptyList()

    fun submit(values: List<SshHost>) {
        val old = items.size
        items = values
        if (old > 0) notifyItemRangeRemoved(0, old)
        if (values.isNotEmpty()) notifyItemRangeInserted(0, values.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(context).inflate(R.layout.item_frequent_host, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val host = items[position]
        holder.title.text = host.name
        val credential = SshCredentialStore.find(context, host.credentialId)
        val user = credential?.username?.takeIf { it.isNotBlank() } ?: host.user
        holder.subtitle.text = context.getString(R.string.connection_endpoint, user, host.host, host.port)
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

internal class IdentityRowAdapter(
    private val context: Context,
    private val onOpen: (SshCredential) -> Unit,
    private val onLongPress: (SshCredential) -> Unit = {},
) : RecyclerView.Adapter<IdentityRowAdapter.Holder>() {
    private var items: List<SshCredential> = emptyList()

    fun submit(values: List<SshCredential>) {
        val old = items.size
        items = values
        if (old > 0) notifyItemRangeRemoved(0, old)
        if (values.isNotEmpty()) notifyItemRangeInserted(0, values.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(context).inflate(R.layout.item_frequent_host, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val credential = items[position]
        holder.title.text = credential.name
        val auth = context.getString(
            if (credential.keyAuth) R.string.credential_key_auth else R.string.credential_password_auth,
        )
        holder.subtitle.text = listOf(credential.username, auth)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        holder.itemView.setOnClickListener { onOpen(credential) }
        holder.itemView.setOnLongClickListener {
            onLongPress(credential)
            true
        }
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.item_title)
        val subtitle: TextView = view.findViewById(R.id.item_subtitle)
    }
}
