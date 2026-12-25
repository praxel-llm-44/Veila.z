package app.veila

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import app.veila.Ui.dp
import app.veila.Ui.pressable
import app.veila.Ui.rounded

/**
 * New building blocks for the v2 look. Nothing here replaces existing code:
 * screens can switch to these one at a time.
 */
object UiKit {

    /** Small grey heading above a group of cards, e.g. "הורים במשפחה". */
    fun Context.sectionHeader(text: String) = TextView(this).apply {
        this.text = text
        textSize = 14f
        typeface = Ui.BOLD
        setTextColor(Ui.MUTED)
        setPadding(dp(4), dp(18), dp(4), dp(6))
    }

    /** Card heading with an optional one-line explanation under it. */
    fun Context.cardHeader(title: String, subtitle: String? = null) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        addView(TextView(context).apply {
            text = title; textSize = 17f; typeface = Ui.BOLD; setTextColor(Ui.TEXT)
        })
        if (subtitle != null) addView(TextView(context).apply {
            text = subtitle; textSize = 13f; setTextColor(Ui.MUTED); setPadding(0, dp(2), 0, dp(10))
            setLineSpacing(0f, 1.1f)
        })
    }

    /**
     * Segmented control: a grey track with the chosen option on a white pill.
     * Used for filter sensitivity, blocking speed, quick presets.
     */
    fun Context.segmented(options: List<String>, selected: Int, onPick: (Int) -> Unit): LinearLayout {
        val track = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = rounded(context, Ui.CHIP, 14)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(4), 0, dp(4)) }
        }
        var current = selected
        val cells = ArrayList<TextView>()
        fun paint() = cells.forEachIndexed { i, tv ->
            val on = i == current
            tv.setTextColor(if (on) Ui.TEXT else Ui.MUTED)
            tv.typeface = if (on) Ui.BOLD else Ui.MEDIUM
            tv.background = if (on) rounded(this, Color.WHITE, 10) else null
            tv.elevation = if (on) dp(1).toFloat() else 0f
            tv.isSelected = on
        }
        options.forEachIndexed { i, label ->
            val tv = TextView(this).apply {
                text = label; textSize = 14f; gravity = Gravity.CENTER
                minHeight = dp(44)
                setPadding(dp(6), dp(8), dp(6), dp(8))
                isClickable = true
                contentDescription = label
                setOnClickListener { current = i; paint(); onPick(i) }
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            cells.add(tv); track.addView(tv)
        }
        paint()
        return track
    }

    enum class Verdict { BLOCK, BLUR, ALLOW }

    /**
     * One category row with the three-way choice חסום / טשטוש / מותר.
     * Colours carry the meaning everywhere: dark = block, yellow = blur, green = allow.
     */
    fun Context.threeWayRow(name: String, note: String?, value: Verdict, onChange: (Verdict) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            addView(TextView(context).apply { text = name; textSize = 15f; typeface = Ui.MEDIUM; setTextColor(Ui.TEXT) })
            if (note != null) addView(TextView(context).apply { text = note; textSize = 12f; setTextColor(Ui.MUTED) })
        }
        val group = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = rounded(context, Ui.CHIP, 12)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        val labels = listOf(Verdict.BLOCK to "חסום", Verdict.BLUR to "טשטוש", Verdict.ALLOW to "מותר")
        var current = value
        val cells = ArrayList<Pair<Verdict, TextView>>()
        fun paint() = cells.forEach { (v, tv) ->
            val on = v == current
            val (fill, ink) = when (v) {
                Verdict.BLOCK -> Ui.DARK to Color.WHITE
                Verdict.BLUR -> Ui.BLUR_SOFT to Ui.BLUR
                Verdict.ALLOW -> Ui.GREEN_SOFT to Ui.GREEN
            }
            tv.background = if (on) rounded(this, fill, 10) else null
            tv.setTextColor(if (on) ink else Ui.MUTED)
            tv.isSelected = on
        }
        labels.forEach { (v, label) ->
            val tv = TextView(this).apply {
                text = label; textSize = 13f; typeface = Ui.MEDIUM; gravity = Gravity.CENTER
                minHeight = dp(40); minWidth = dp(48)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                contentDescription = "$name: $label"
                setOnClickListener { current = v; paint(); onChange(v) }
            }
            cells.add(v to tv); group.addView(tv)
        }
        paint()
        row.addView(texts); row.addView(group)
        return row
    }

    /** A thin divider between rows inside a card. */
    fun Context.divider() = View(this).apply {
        setBackgroundColor(Color.rgb(239, 238, 245))
        layoutParams = LinearLayout.LayoutParams(-1, dp(1))
    }

    /** Equal chips in a grid, one chosen, e.g. daily limit ללא / 30 דק' / שעה. */
    fun Context.chipGrid(options: List<String>, columns: Int, selected: Int, onPick: (Int) -> Unit): GridLayout {
        val grid = GridLayout(this).apply {
            columnCount = columns
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(6), 0, dp(4)) }
        }
        var current = selected
        val cells = ArrayList<TextView>()
        fun paint() = cells.forEachIndexed { i, tv ->
            val on = i == current
            tv.background = rounded(this, if (on) Ui.ACCENT else Ui.BG, 12)
            tv.setTextColor(if (on) Ui.INK else Ui.TEXT)
            tv.typeface = if (on) Ui.BOLD else Ui.MEDIUM
            tv.isSelected = on
        }
        options.forEachIndexed { i, label ->
            val tv = TextView(this).apply {
                text = label; textSize = 14f; gravity = Gravity.CENTER
                minHeight = dp(44)
                setOnClickListener { current = i; paint(); onPick(i) }
                pressable()
            }
            val lp = GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0; setMargins(dp(4), dp(4), dp(4), dp(4))
            }
            cells.add(tv); grid.addView(tv, lp)
        }
        paint()
        return grid
    }

    /** A row with a title, an explanation and an on/off switch. The whole row toggles. */
    @Suppress("UseSwitchCompatOrMaterialCode")
    fun Context.switchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val sw = Switch(this).apply {
            isChecked = checked
            contentDescription = title
            thumbTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.WHITE, Color.WHITE),
            )
            trackTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Ui.ACCENT, Color.rgb(207, 203, 227)),
            )
            setOnCheckedChangeListener { _, b -> onChange(b) }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(0, dp(8), 0, dp(8))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                addView(TextView(context).apply { text = title; textSize = 15f; typeface = Ui.MEDIUM; setTextColor(Ui.TEXT) })
                if (subtitle != null) addView(TextView(context).apply { text = subtitle; textSize = 12f; setTextColor(Ui.MUTED); setLineSpacing(0f, 1.1f) })
            })
            addView(sw)
            setOnClickListener { sw.toggle() }
        }
    }

    /**
     * A list row: a soft square icon (a letter or a short symbol), a title, an optional
     * second line and an optional view at the end (a badge, a button, an arrow).
     */
    fun Context.listRow(
        icon: String, iconBg: Int, iconInk: Int,
        title: String, subtitle: String? = null, subtitleColor: Int = Ui.MUTED,
        trailing: View? = null, onClick: (() -> Unit)? = null,
    ) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(60)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        addView(TextView(context).apply {
            text = icon; gravity = Gravity.CENTER; textSize = 15f; typeface = Ui.BOLD; setTextColor(iconInk)
            background = rounded(context, iconBg, 12)
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(12) }
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            addView(TextView(context).apply { text = title; textSize = 15f; typeface = Ui.MEDIUM; setTextColor(Ui.TEXT) })
            if (subtitle != null) addView(TextView(context).apply { text = subtitle; textSize = 13f; setTextColor(subtitleColor) })
        })
        if (trailing != null) addView(trailing)
        if (onClick != null) { isClickable = true; setOnClickListener { onClick() }; pressable() }
    }

    /** Status label: "מוגן", "שינה", "מחכה לאישור", "נעול". */
    enum class Tone { GOOD, INFO, WAIT, WARN }

    fun Context.badge(text: String, tone: Tone) = TextView(this).apply {
        this.text = text
        textSize = 12f
        typeface = Ui.MEDIUM
        val (bg, ink) = when (tone) {
            Tone.GOOD -> Ui.GREEN_SOFT to Ui.GREEN
            Tone.INFO -> Ui.ACCENT_SOFT to Color.rgb(75, 59, 201)
            Tone.WAIT -> Ui.AMBER_SOFT to Ui.AMBER
            Tone.WARN -> Ui.RED_SOFT to Color.rgb(166, 64, 26)
        }
        setTextColor(ink)
        background = rounded(this@badge, bg, 999)
        setPadding(dp(10), dp(4), dp(10), dp(4))
    }

    /** A horizontal bar for screen time per app. [fraction] 0..1. */
    fun Context.progressBar(fraction: Float, color: Int = Ui.ACCENT) = FrameLayout(this).apply {
        background = rounded(context, Color.rgb(236, 235, 243), 99)
        layoutParams = LinearLayout.LayoutParams(-1, dp(8))
        addView(View(context).apply { background = rounded(context, color, 99) })
        addOnLayoutChangeListener { v, l, _, r, _, _, _, _, _ ->
            val fill = (v as ViewGroup).getChildAt(0)
            val w = ((r - l) * fraction.coerceIn(0f, 1f)).toInt()
            if (fill.layoutParams.width != w) {
                // RTL: the bar fills from the right.
                fill.layoutParams = FrameLayout.LayoutParams(w, -1, Gravity.END)
            }
        }
    }

    /** A dashed "+ add" button, for adding a child, an app limit, an allowed app. */
    fun Context.addButton(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = "+  $text"
        textSize = 15f
        typeface = Ui.BOLD
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(75, 59, 201))
        minHeight = dp(52)
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(dp(2), Color.rgb(207, 203, 227), dp(6).toFloat(), dp(4).toFloat())
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(8), 0, dp(4)) }
        setOnClickListener { onClick() }
        pressable()
    }

    /** A small stat tile: label on top, big number under it, e.g. "זמן מסך היום / 30 דק'". */
    fun Context.statTile(label: String, value: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(context, Ui.BG, 16)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(5), 0, dp(5), 0) }
        addView(TextView(context).apply { text = label; textSize = 12f; setTextColor(Ui.MUTED) })
        addView(TextView(context).apply { text = value; textSize = 20f; typeface = Ui.BOLD; setTextColor(Ui.TEXT) })
    }

    /**
     * The bottom tab bar: ילדים / פעילות / פרופיל. [selected] is the index of the open tab.
     * Icons are short symbols so the file needs no drawables; swap for vector icons if you have them.
     */
    fun Context.bottomNav(tabs: List<Pair<String, String>>, selected: Int, onPick: (Int) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setBackgroundColor(Color.WHITE)
        elevation = dp(8).toFloat()
        setPadding(dp(12), dp(8), dp(12), dp(14))
        tabs.forEachIndexed { i, (symbol, label) ->
            val on = i == selected
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumHeight = dp(52)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                contentDescription = label
                isSelected = on
                addView(TextView(context).apply {
                    text = symbol; textSize = 18f; gravity = Gravity.CENTER
                    setTextColor(if (on) Ui.ACCENT else Ui.MUTED)
                    background = if (on) rounded(context, Ui.ACCENT_SOFT, 999) else null
                    setPadding(dp(14), dp(2), dp(14), dp(2))
                })
                addView(TextView(context).apply {
                    text = label; textSize = 12f; gravity = Gravity.CENTER
                    typeface = if (on) Ui.BOLD else Ui.MEDIUM
                    setTextColor(if (on) Ui.ACCENT else Ui.MUTED)
                })
                setOnClickListener { onPick(i) }
            })
        }
    }
}
