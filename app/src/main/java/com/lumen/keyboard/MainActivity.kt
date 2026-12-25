package com.lumen.keyboard

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var testInput: EditText
    private lateinit var primaryButton: LumenButton
    private lateinit var secondaryButton: LumenButton
    private lateinit var enabledDot: View
    private lateinit var selectedDot: View
    private lateinit var enabledLabel: TextView
    private lateinit var selectedLabel: TextView
    private lateinit var statusHint: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        // Keep the launcher icon alias in sync with the saved setting.
        runCatching { AppIconSwitcher.apply(this, prefs.altAppIcon) }
        window.statusBarColor = 0xFF070A18.toInt()
        window.navigationBarColor = 0xFF080B18.toInt()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(0xFF080B18.toInt())
            clipToPadding = false
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF080B18.toInt())
        }
        scroll.addView(root, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)

        root.addView(HeroView(this), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpInt(236f)))

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpInt(20f), dpInt(2f), dpInt(20f), dpInt(36f))
        }
        root.addView(content, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        content.addView(buildStatusCard())
        content.addView(buildTestCard(), marginLp(bottom = 16f))
        content.addView(buildFeatureRow(), marginLp(bottom = 20f))

        val footer = TextView(this).apply {
            text = "No internet permission  ·  No account  ·  Everything stays on this device."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f)
            setTextColor(0xFF7E88AC.toInt())
            gravity = Gravity.CENTER
            typeface = LumenType.regular
        }
        content.addView(footer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun buildStatusCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedDrawable(0xFF10152B.toInt(), dp(22f), 0xFF202843.toInt(), dp(1f))
            setPadding(dpInt(18f), dpInt(18f), dpInt(18f), dpInt(18f))
        }

        card.addView(label("SETUP", 10.5f, 0xFFA99BFF.toInt(), LumenType.bold, letterSpacing = 0.16f))
        card.addView(label("Keyboard status", 21f, Color.WHITE, LumenType.bold).apply {
            setPadding(0, dpInt(4f), 0, 0)
        })
        statusHint = label("Enable Lumen once, then choose it as your input method.", 12.2f, 0xFF9AA4C8.toInt(), LumenType.regular).apply {
            setLineSpacing(dp(2f), 1f)
            setPadding(0, dpInt(4f), 0, dpInt(14f))
        }
        card.addView(statusHint)

        val pills = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val (enabledPill, eDot, eLabel) = statusPill("Enabled")
        val (selectedPill, sDot, sLabel) = statusPill("Selected")
        enabledDot = eDot
        enabledLabel = eLabel
        selectedDot = sDot
        selectedLabel = sLabel
        pills.addView(enabledPill, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dpInt(5f) })
        pills.addView(selectedPill, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dpInt(5f) })
        card.addView(pills, marginLp(bottom = 16f))

        primaryButton = LumenButton(this).apply {
            text = "Enable keyboard"
            setOnClickListener { onPrimaryAction() }
        }
        card.addView(primaryButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        secondaryButton = LumenButton(this).apply {
            text = "Customize in Theme Studio"
            styleButton(false, 0xFF7C5CFF.toInt(), 0xFF2EE6FF.toInt())
            setOnClickListener {
                startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
            }
        }
        card.addView(secondaryButton, marginLp(top = 10f))
        return card
    }

    private fun statusPill(title: String): Triple<LinearLayout, View, TextView> {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable(0xFF0B1022.toInt(), dp(14f), 0xFF232B4A.toInt(), dp(1f))
            setPadding(dpInt(12f), dpInt(11f), dpInt(12f), dpInt(11f))
        }
        val dot = View(this).apply {
            background = roundedDrawable(0xFF566080.toInt(), dp(5f))
        }
        container.addView(dot, LinearLayout.LayoutParams(dpInt(9f), dpInt(9f)).apply { marginEnd = dpInt(8f) })
        val label = label(title, 13f, 0xFFC8D0EC.toInt(), LumenType.medium)
        container.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        return Triple(container, dot, label)
    }

    private fun buildTestCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedDrawable(0xFF10152B.toInt(), dp(22f), 0xFF202843.toInt(), dp(1f))
            setPadding(dpInt(18f), dpInt(18f), dpInt(18f), dpInt(18f))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(label("Try it out", 18f, Color.WHITE, LumenType.bold), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val clear = label("Clear", 12.5f, 0xFFA99BFF.toInt(), LumenType.medium).apply {
            setPadding(dpInt(10f), dpInt(6f), dpInt(2f), dpInt(6f))
            setOnClickListener { testInput.setText("") }
        }
        header.addView(clear)
        card.addView(header)

        val hint = label("Tap the field and type. Swipe the spacebar to move the cursor; double-tap it for a period.", 12f, 0xFF9AA4C8.toInt(), LumenType.regular).apply {
            setLineSpacing(dp(2f), 1f)
            setPadding(0, dpInt(4f), 0, dpInt(12f))
        }
        card.addView(hint)

        testInput = EditText(this).apply {
            background = roundedDrawable(0xFF0B1022.toInt(), dp(16f), 0xFF2A3358.toInt(), dp(1f))
            setTextColor(0xFFF4F6FF.toInt())
            setHintTextColor(0xFF69739A.toInt())
            setHint("Type something fluid…")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            typeface = LumenType.regular
            gravity = Gravity.TOP or Gravity.START
            setPadding(dpInt(14f), dpInt(14f), dpInt(14f), dpInt(14f))
            minHeight = dpInt(112f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_FLAG_NO_ENTER_ACTION
            setSingleLine(false)
            isVerticalScrollBarEnabled = true
        }
        card.addView(testInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpInt(112f)))
        return card
    }

    private fun buildFeatureRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val items = listOf(
            Triple("8", "curated\nthemes", 0xFF9D8CFF.toInt()),
            Triple("20", "clip vault\nslots", 0xFF5FE3F5.toInt()),
            Triple("0", "network\npermissions", 0xFF7CFFCB.toInt())
        )
        for ((i, item) in items.withIndex()) {
            val mini = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedDrawable(0xFF10152B.toInt(), dp(18f), 0xFF1E2642.toInt(), dp(1f))
                setPadding(dpInt(13f), dpInt(13f), dpInt(10f), dpInt(13f))
            }
            mini.addView(label(item.first, 24f, item.third, LumenType.bold))
            mini.addView(label(item.second, 11f, 0xFF9AA4C8.toInt(), LumenType.regular).apply {
                setLineSpacing(dp(1f), 1f)
                setPadding(0, dpInt(2f), 0, 0)
            })
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            if (i > 0) lp.marginStart = dpInt(8f)
            row.addView(mini, lp)
        }
        return row
    }

    private fun onPrimaryAction() {
        if (!isImeEnabled()) {
            runCatching { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
            return
        }
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        runCatching { imm?.showInputMethodPicker() }
    }

    private fun isImeEnabled(): Boolean {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return false
        return imm.enabledInputMethodList.any { it.packageName == packageName }
    }

    private fun isImeSelected(): Boolean {
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: return false
        return current.startsWith("$packageName/")
    }

    private fun refreshStatus() {
        val enabled = isImeEnabled()
        val selected = isImeSelected()
        paintStatus(enabledDot, enabledLabel, enabled)
        paintStatus(selectedDot, selectedLabel, selected)

        when {
            !enabled -> {
                primaryButton.text = "Enable keyboard"
                statusHint.text = "Step 1 of 2 — enable Lumen in Android's keyboard settings."
            }
            !selected -> {
                primaryButton.text = "Choose Lumen"
                statusHint.text = "Step 2 of 2 — Lumen is enabled. Pick it as your active keyboard."
            }
            else -> {
                primaryButton.text = "Switch keyboard"
                statusHint.text = "Lumen is active. Tap the field below and start typing."
            }
        }
        secondaryButton.styleButton(false, 0xFF7C5CFF.toInt(), 0xFF2EE6FF.toInt())
    }

    private fun paintStatus(dot: View, label: TextView, ok: Boolean) {
        val color = if (ok) 0xFF4ADE80.toInt() else 0xFF566080.toInt()
        dot.background = roundedDrawable(color, dp(5f))
        label.setTextColor(if (ok) 0xFFF1FFF8.toInt() else 0xFF9AA4C8.toInt())
    }

    private fun label(text: String, sizeSp: Float, color: Int, typeface: android.graphics.Typeface, letterSpacing: Float = 0f): TextView =
        TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            this.typeface = typeface
            this.letterSpacing = letterSpacing
            includeFontPadding = false
        }

    private fun marginLp(top: Float = 0f, bottom: Float = 0f): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dpInt(top)
            bottomMargin = dpInt(bottom)
        }
}
