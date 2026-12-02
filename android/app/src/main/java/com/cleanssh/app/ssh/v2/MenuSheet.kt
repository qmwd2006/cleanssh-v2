package com.cleanssh.app.ssh.v2

import android.view.LayoutInflater
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * M3 bottom-sheet action list. Mirrors the release clone's MenuBottomSheet: a title followed by
 * 56dp rows with a 24dp icon and a 16sp label.
 */
internal object MenuSheet {
    class Item(
        val icon: Int,
        val label: Int,
        val checked: Boolean = false,
        val labelText: String? = null,
        val action: () -> Unit,
    )

    fun show(
        activity: AppCompatActivity,
        title: String,
        items: List<Item>,
        onDismiss: (() -> Unit)? = null,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val dialog = BottomSheetDialog(activity)
        dialog.setOnDismissListener { onDismiss?.invoke() }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(8), activity.dp(8), activity.dp(8), activity.dp(16))
        }
        if (title.isNotBlank()) {
            content.addView(TextView(activity).apply {
                text = title
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleLarge)
                setTextColor(activity.themeColor(com.google.android.material.R.attr.colorOnSurface))
                setPadding(activity.dp(8), activity.dp(16), activity.dp(8), activity.dp(16))
            })
        }
        for (item in items) {
            val row = LayoutInflater.from(activity)
                .inflate(R.layout.menu_bottom_sheet_item, content, false)
            row.findViewById<ImageView>(R.id.bs_icon).setImageResource(item.icon)
            row.findViewById<TextView>(R.id.bs_label).text =
                item.labelText ?: activity.getString(item.label)
            row.findViewById<ImageView>(R.id.bs_check).visibility =
                if (item.checked) android.view.View.VISIBLE else android.view.View.GONE
            row.setOnClickListener {
                dialog.dismiss()
                item.action()
            }
            content.addView(row)
        }
        dialog.setContentView(content)
        dialog.show()
    }
}
