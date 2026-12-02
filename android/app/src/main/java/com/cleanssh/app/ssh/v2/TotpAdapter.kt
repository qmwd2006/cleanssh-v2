package com.cleanssh.app.ssh.v2

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

internal class TotpAdapter(
    private val context: Context,
    private val onOpen: (TotpAccount) -> Unit,
    private val onCopy: (String) -> Unit,
    private val onLongPress: (TotpAccount) -> Unit = {},
) : RecyclerView.Adapter<TotpAdapter.Holder>() {
    private var items: List<TotpAccount> = emptyList()
    private var secrets: Map<String, String> = emptyMap()

    fun submit(accounts: List<TotpAccount>, values: Map<String, String>) {
        val old = items.size
        items = accounts
        secrets = values
        if (old > 0) notifyItemRangeRemoved(0, old)
        if (accounts.isNotEmpty()) notifyItemRangeInserted(0, accounts.size)
    }

    fun update() {
        if (items.isNotEmpty()) notifyItemRangeChanged(0, items.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(context).inflate(R.layout.item_authenticator, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val account = items[position]
        holder.title.text = account.issuer.ifBlank { account.account }
        holder.subtitle.text = account.account
        val secret = secrets[account.id]
        val epoch = System.currentTimeMillis() / 1000
        val code = runCatching {
            secret?.let { TotpGenerator.code(it, epoch, account.digits, account.period, account.algorithm) }
        }.getOrNull()
        holder.code.text = code ?: "--"
        holder.remaining.text = context.getString(
            R.string.totp_remaining,
            account.period - (epoch % account.period),
        )
        holder.code.setOnClickListener { code?.let(onCopy) }
        holder.itemView.setOnClickListener {
            if (code != null) onCopy(code) else onOpen(account)
        }
        holder.itemView.setOnLongClickListener {
            onLongPress(account)
            true
        }
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.item_title)
        val subtitle: TextView = view.findViewById(R.id.item_subtitle)
        val code: TextView = view.findViewById(R.id.totp_code)
        val remaining: TextView = view.findViewById(R.id.totp_remaining)
    }
}
