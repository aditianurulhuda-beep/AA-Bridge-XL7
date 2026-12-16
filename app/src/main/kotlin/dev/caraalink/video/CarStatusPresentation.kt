package dev.caraalink.video

import android.app.Presentation
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import dev.aditixl7.R

enum class CarScreen { WAITING, STARTING, NOT_RESPONDING, CLOSED }

/** Full-screen car message shown whenever Android Auto isn't on the car screen. */
class CarStatusPresentation(
    context: Context,
    display: Display,
    private val screen: CarScreen,
    private val onOpenAa: () -> Unit,
) : Presentation(context, display) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(SCREEN_PADDING_H), dp(SCREEN_PADDING_V), dp(SCREEN_PADDING_H), dp(SCREEN_PADDING_V))
        }
        val title = when (screen) {
            CarScreen.WAITING -> R.string.car_waiting_title
            CarScreen.STARTING -> R.string.car_starting
            CarScreen.NOT_RESPONDING -> R.string.car_not_responding_title
            CarScreen.CLOSED -> R.string.car_closed_title
        }
        // Amber when the driver has to act, as on the phone.
        val needsDriver = screen == CarScreen.WAITING || screen == CarScreen.NOT_RESPONDING
        column.addView(text(title, TITLE_TEXT_SP, if (needsDriver) AMBER else TEXT, bold = true))
        when (screen) {
            CarScreen.WAITING -> {
                column.addView(text(R.string.car_waiting_body, BODY_TEXT_SP, MUTED))
                column.addView(menuHint(R.string.menu_start_server))
            }
            CarScreen.NOT_RESPONDING -> {
                column.addView(text(R.string.car_not_responding_body, BODY_TEXT_SP, MUTED))
                column.addView(menuHint(R.string.menu_stop_server, R.string.menu_start_server))
            }
            CarScreen.STARTING -> column.addView(
                ProgressBar(context).apply { indeterminateTintList = ColorStateList.valueOf(ACCENT) },
                spaced(dp(PROGRESS_PADDING), dp(PROGRESS_PADDING)),
            )
            CarScreen.CLOSED -> column.addView(openButton(), spaced())
        }
        setContentView(FrameLayout(context).apply {
            setBackgroundColor(BACKGROUND)
            addView(
                column,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        })
    }

    private fun text(res: Int, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        setText(res)
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
        layoutParams = spaced()
    }

    /** The ⋮ button followed by the menu item(s) to tap, highlighted. */
    private fun menuHint(vararg items: Int) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        layoutParams = spaced(top = dp(MENU_TOP_MARGIN))
        addView(chip("⋮", Color.WHITE, SURFACE))
        for (item in items) {
            addView(arrow())
            addView(chip(context.getString(item), ACCENT, HIGHLIGHT))
        }
    }

    private fun chip(label: String, fg: Int, bg: Int) = TextView(context).apply {
        text = label
        textSize = CHIP_TEXT_SP
        setTextColor(fg)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(CHIP_PADDING_H), dp(CHIP_PADDING_V), dp(CHIP_PADDING_H), dp(CHIP_PADDING_V))
        background = GradientDrawable().apply { setColor(bg); cornerRadius = dp(CHIP_CORNER).toFloat() }
    }

    private fun arrow() = TextView(context).apply {
        text = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) "←" else "→"
        textSize = ARROW_TEXT_SP
        setTextColor(MUTED)
        setPadding(dp(ARROW_PADDING), 0, dp(ARROW_PADDING), 0)
    }

    private fun openButton(label: Int = R.string.car_open_aa) = TextView(context).apply {
        setText(label)
        textSize = BUTTON_TEXT_SP
        setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(BUTTON_PADDING_H), dp(BUTTON_PADDING_V), dp(BUTTON_PADDING_H), dp(BUTTON_PADDING_V))
        background = GradientDrawable().apply { setColor(BRAND); cornerRadius = dp(BUTTON_CORNER).toFloat() }
        isClickable = true
        setOnClickListener { onOpenAa() }
    }

    private fun spaced(
        width: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
        height: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
        top: Int = dp(ITEM_TOP_MARGIN),
    ) =
        LinearLayout.LayoutParams(width, height).apply { topMargin = top }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()

    private companion object {
        private const val TITLE_TEXT_SP = 30f
        private const val BODY_TEXT_SP = 18f
        private const val CHIP_TEXT_SP = 18f
        private const val ARROW_TEXT_SP = 20f
        private const val BUTTON_TEXT_SP = 22f
        private const val SCREEN_PADDING_H = 48
        private const val SCREEN_PADDING_V = 32
        private const val PROGRESS_PADDING = 48
        private const val CHIP_PADDING_H = 18
        private const val CHIP_PADDING_V = 10
        private const val CHIP_CORNER = 12
        private const val BUTTON_PADDING_H = 40
        private const val BUTTON_PADDING_V = 18
        private const val BUTTON_CORNER = 40
        private const val ARROW_PADDING = 12
        private const val MENU_TOP_MARGIN = 24
        private const val ITEM_TOP_MARGIN = 16

        // The phone's O21 dashboard palette (ui/theme/Theme.kt Dash).
        val BACKGROUND = Color.parseColor("#0A0E12")
        val SURFACE = Color.parseColor("#121A20")
        val HIGHLIGHT = Color.parseColor("#0F2A2E")
        val ACCENT = Color.parseColor("#5EEAD4")
        val BRAND = Color.parseColor("#0D9488")
        val MUTED = Color.parseColor("#8AA3A8")
        val TEXT = Color.parseColor("#E8F1F2")
        val AMBER = Color.parseColor("#FBBF24")
    }
}
