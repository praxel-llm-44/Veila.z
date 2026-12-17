package app.veila

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Tiny view helpers so the screens stay readable without XML. */
object Ui {
    val BG = Color.rgb(7, 9, 10)
    val PANEL = Color.rgb(17, 20, 22)
    val LINE = Color.rgb(38, 43, 47)
    val TEXT = Color.rgb(242, 245, 243)
    val MUTED = Color.rgb(152, 162, 157)
    val LIME = Color.rgb(181, 242, 61)
    val RED = Color.rgb(255, 107, 107)

    fun Activity.dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics,
    ).toInt()

    fun Activity.column(padding: Int = 20) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
        layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    fun Activity.card(): LinearLayout = column(16).apply {
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(PANEL)
            setStroke(dp(1), LINE)
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(8), 0, dp(8)) }
    }

    fun Activity.title(text: String, size: Float = 26f) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(TEXT)
        paint.isFakeBoldText = true
    }

    fun Activity.body(text: String, color: Int = MUTED, size: Float = 15f) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        setPadding(0, dp(4), 0, dp(4))
        gravity = Gravity.START
    }

    fun Activity.input(hintText: String, type: Int = InputType.TYPE_CLASS_TEXT) = EditText(this).apply {
        hint = hintText
        inputType = type
        isSingleLine = true
        textSize = 15f
        setTextColor(TEXT)
        setHintTextColor(Color.rgb(100, 108, 104))
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(Color.rgb(11, 13, 14))
            setStroke(dp(1), LINE)
        }
    }

    fun Activity.button(text: String, primary: Boolean = true, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 15f
        setTextColor(if (primary) Color.rgb(11, 15, 5) else TEXT)
        background = GradientDrawable().apply {
            cornerRadius = dp(999).toFloat()
            setColor(if (primary) LIME else Color.rgb(24, 28, 31))
            setStroke(dp(1), if (primary) LIME else LINE)
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(6), 0, dp(6)) }
        setOnClickListener { onClick() }
    }
}
