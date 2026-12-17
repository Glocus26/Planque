package io.github.glocus26.planque.ui.common

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import androidx.core.view.children
import androidx.core.view.isVisible
import io.github.glocus26.planque.R

/** Des cases de même largeur, en lignes centrées : deux joueurs restent au milieu, quarante passent à la ligne. */
class CenteredRowsLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {

    private val cell = resources.getDimensionPixelSize(R.dimen.member_width)
    private val shown get() = children.filter { it.isVisible }.toList()

    private fun columns(width: Int) = ((width - paddingLeft - paddingRight) / cell).coerceAtLeast(1)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val cellWidth = MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY)
        val freeHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        shown.forEach { it.measure(cellWidth, freeHeight) }
        val height = shown.chunked(columns(width)).sumOf(::heightOf)
        setMeasuredDimension(width, resolveSize(height + paddingTop + paddingBottom, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        var y = paddingTop
        for (row in shown.chunked(columns(width))) {
            var x = (width - row.size * cell) / 2
            for (child in row) {
                child.layout(x, y, x + cell, y + child.measuredHeight)
                x += cell
            }
            y += heightOf(row)
        }
    }

    private fun heightOf(row: List<View>): Int = row.maxOf { it.measuredHeight }
}
