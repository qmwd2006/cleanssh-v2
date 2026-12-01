package com.cleanssh.app.ssh

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors

internal class TotpAdapter(
    private val context: Context,
    private val onOpen: (TotpAccount) -> Unit,
    private val onCopy: (String) -> Unit,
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

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val text = LinearLayout(context).apply {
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
        val code = TextView(context).apply {
            gravity = Gravity.END
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 24f)
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimary))
            isClickable = true
            isFocusable = true
            setPadding(dp(context, 12), dp(context, 4), 0, dp(context, 4))
        }
        row.addView(text)
        row.addView(code)
        val card = MaterialCardView(context).apply {
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(16, 4, 16, 4) }
            radius = 16f * context.resources.displayMetrics.density
            cardElevation = 0f
            strokeWidth = context.resources.displayMetrics.density.toInt()
            strokeColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant)
            setCardBackgroundColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerLow))
            setContentPadding(12, 10, 12, 10)
            addView(row)
        }
        return Holder(card, text.getChildAt(0) as TextView, text.getChildAt(1) as TextView, code)
    }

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
        holder.code.setOnClickListener { code?.let(onCopy) }
        holder.itemView.setOnClickListener { onOpen(account) }
    }

    class Holder(
        view: MaterialCardView,
        val title: TextView,
        val subtitle: TextView,
        val code: TextView,
    ) : RecyclerView.ViewHolder(view)
}

private fun dp(context: Context, value: Int): Int =
    (value * context.resources.displayMetrics.density).toInt()