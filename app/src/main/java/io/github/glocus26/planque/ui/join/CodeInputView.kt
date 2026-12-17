package io.github.glocus26.planque.ui.join

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.InputFilter
import android.text.InputType
import android.util.AttributeSet
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatEditText
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.GameCode
import kotlin.math.roundToInt

/** Saisie d'un code de partie, dessinée en cases. Reste un EditText pour le clavier et TalkBack. */
class CodeInputView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : AppCompatEditText(context, attrs) {

    private val gap = resources.getDimension(R.dimen.code_cell_gap)
    private val corner = resources.getDimension(R.dimen.code_cell_corner)

    /** Une plaque de verre par case. */
    private val cells = List(GameCode.LENGTH) {
        AppCompatResources.getDrawable(context, R.drawable.glass_button)?.also { it.callback = this }
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.getDimension(R.dimen.field_border)
    }

    var hasError: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    init {
        background = null
        isCursorVisible = false
        inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        // Ce type de saisie impose une police à chasse fixe : on remet la nôtre.
        typeface = resources.getFont(R.font.space_grotesk)
        filters = arrayOf(
            InputFilter { source, start, end, _, _, _ ->
                source.subSequence(start, end).filter(Char::isLetterOrDigit).toString().uppercase()
            },
            InputFilter.LengthFilter(GameCode.LENGTH),
        )
    }

    /** Sans curseur visible, la saisie se fait toujours à la fin. */
    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        val end = text?.length ?: 0
        if (selStart != end || selEnd != end) setSelection(end)
    }

    override fun onDraw(canvas: Canvas) {
        val code = text?.toString().orEmpty()
        val cellWidth = (width - gap * (GameCode.LENGTH - 1)) / GameCode.LENGTH
        val inset = borderPaint.strokeWidth / 2f
        val baseline = height / 2f - (paint.ascent() + paint.descent()) / 2f
        val activeCell = code.length.coerceAtMost(GameCode.LENGTH - 1)
        paint.color = currentTextColor

        for (index in 0 until GameCode.LENGTH) {
            val left = scrollX + index * (cellWidth + gap)
            val right = left + cellWidth
            cells[index]?.apply {
                setBounds(left.roundToInt(), 0, right.roundToInt(), height)
                draw(canvas)
            }
            borderPaint.color = context.getColor(
                when {
                    hasError -> R.color.danger
                    isFocused && index == activeCell -> R.color.hunter
                    else -> R.color.field_border
                },
            )
            canvas.drawRoundRect(left + inset, inset, right - inset, height - inset, corner, corner, borderPaint)
            if (index < code.length) {
                val textWidth = paint.measureText(code, index, index + 1)
                canvas.drawText(code, index, index + 1, (left + right - textWidth) / 2f, baseline, paint)
            }
        }
    }
}
