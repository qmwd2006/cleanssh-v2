package com.cleanssh.app.ssh.v2

import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import org.json.JSONObject

/** Lists the open-source components and opens their license texts. */
class SoftwareLicensesActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        setContentView(R.layout.activity_component_list)
        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }
        val list = findViewById<LinearLayout>(R.id.component_list)
        list.addView(TextView(this).apply {
            text = getString(R.string.about_components)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            setPadding(0, 0, 0, dp(16))
        })
        runCatching { parseComponents(list) }.onFailure {
            Toast.makeText(this, R.string.could_not_load_license, Toast.LENGTH_SHORT).show()
        }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun parseComponents(list: LinearLayout) {
        val raw = resources.openRawResource(R.raw.licenses)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        val components = JSONObject(raw).getJSONArray("components")
        for (index in 0 until components.length()) {
            val component = components.getJSONObject(index)
            val licenseRes = rawLicenseResId(component.getString("licenseFile")) ?: continue
            list.addView(
                componentCard(
                    component.getString("name"),
                    "${component.getString("author")} / ${component.getString("licenseName")}",
                    component.getString("description"),
                    licenseRes,
                ),
            )
        }
    }

    private fun componentCard(
        name: String,
        subtitle: String,
        description: String,
        licenseRes: Int,
    ): MaterialCardView {
        val card = MaterialCardView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(12) }
            radius = dp(12).toFloat()
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(8))
        }
        column.addView(TextView(this).apply {
            text = name
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
        })
        column.addView(TextView(this).apply {
            text = subtitle
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            setPadding(0, dp(2), 0, 0)
        })
        column.addView(TextView(this).apply {
            text = description
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            setPadding(0, dp(8), 0, 0)
        })
        column.addView(MaterialButton(this).apply {
            text = getString(R.string.view_license)
            setOnClickListener {
                startActivity(
                    Intent(this@SoftwareLicensesActivity, ViewLicenseActivity::class.java)
                        .putExtra(ViewLicenseActivity.EXTRA_LICENSE_RESOURCE, licenseRes),
                )
            }
        })
        card.addView(column)
        return card
    }

    private fun rawLicenseResId(name: String): Int? = when (name) {
        "license_sshj" -> R.raw.license_sshj
        "license_bouncycastle" -> R.raw.license_bouncycastle
        "license_androidx" -> R.raw.license_androidx
        "license_terminal" -> R.raw.license_terminal
        else -> null
    }
}
