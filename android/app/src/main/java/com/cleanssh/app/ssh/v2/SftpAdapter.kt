package com.cleanssh.app.ssh.v2

import android.content.Context
import android.text.format.Formatter
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors

internal data class SftpItem(
    val name: String,
    val path: String,
    val directory: Boolean,
    val size: Long,
)

internal class SftpAdapter(
    private val context: Context,
    private val onOpen: (SftpItem) -> Unit,
) : RecyclerView.Adapter<SftpAdapter.Holder>() {
    private var items: List<SftpItem> = emptyList()

    fun submit(values: List<SftpItem>) {
        val old = items.size
        items = values
        if (old > 0) notifyItemRangeRemoved(0, old)
        if (values.isNotEmpty()) notifyItemRangeInserted(0, values.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 12, 16, 12)
            background = context.themeDrawable(android.R.attr.selectableItemBackground)
            isClickable = true
            isFocusable = true
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val icon = TextView(context).apply {
            gravity = Gravity.CENTER
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
            layoutParams = LinearLayout.LayoutParams(dp(context, 32), dp(context, 32)).apply {
                marginEnd = dp(context, 12)
            }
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
        row.addView(icon)
        row.addView(text)
        return Holder(row)
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.icon.text = if (item.directory) "▸" else "▤"
        holder.title.text = item.name
        holder.subtitle.text = if (item.directory) {
            context.getString(R.string.sftp_folder)
        } else {
            Formatter.formatFileSize(context, item.size)
        }
        holder.itemView.setOnClickListener { onOpen(item) }
    }

    class Holder(row: LinearLayout) : RecyclerView.ViewHolder(row) {
        val icon = row.getChildAt(0) as TextView
        val title = (row.getChildAt(1) as LinearLayout).getChildAt(0) as TextView
        val subtitle = (row.getChildAt(1) as LinearLayout).getChildAt(1) as TextView
    }
}

private fun dp(context: Context, value: Int): Int =
    (value * context.resources.displayMetrics.density).toInt()