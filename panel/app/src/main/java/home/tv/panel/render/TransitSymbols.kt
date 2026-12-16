package home.tv.panel.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import home.tv.panel.panel.Kind

/**
 * Front views of a bus, tram, train, boat and cable car, drawn on a 24-unit grid in one [colour] with their windows
 * cut out in the page's black: plain shapes, crisp at any size.
 */
class TransitSymbols(colour: Int) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour }
    private val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colour
        style = Paint.Style.STROKE
        strokeWidth = 1.6f
        strokeCap = Paint.Cap.ROUND
    }

    /** The symbol for [kind], [size] units square, centred on [cx], [cy]. */
    fun draw(canvas: Canvas, kind: Kind, cx: Float, cy: Float, size: Float) {
        canvas.save()
        canvas.translate(cx - size / 2, cy - size / 2)
        canvas.scale(size / GRID, size / GRID)
        when (kind) {
            Kind.BUS -> bus(canvas)
            Kind.TRAM -> tram(canvas)
            Kind.TRAIN -> train(canvas)
            Kind.BOAT -> boat(canvas)
            Kind.CABLEWAY -> cableway(canvas)
        }
        canvas.restore()
    }

    private fun bus(canvas: Canvas) {
        canvas.drawRoundRect(RectF(4f, 2f, 20f, 19f), 3f, 3f, fill)
        canvas.drawRect(6f, 4.5f, 18f, 11f, cut)
        canvas.drawCircle(7.8f, 15f, 1.3f, cut)
        canvas.drawCircle(16.2f, 15f, 1.3f, cut)
        canvas.drawRoundRect(RectF(5.5f, 18f, 8.5f, 22f), 1f, 1f, fill)
        canvas.drawRoundRect(RectF(15.5f, 18f, 18.5f, 22f), 1f, 1f, fill)
    }

    private fun tram(canvas: Canvas) {
        canvas.drawLine(8f, 1.2f, 16f, 1.2f, line)
        canvas.drawLine(12f, 1.2f, 12f, 4f, line)
        canvas.drawRoundRect(RectF(5f, 4f, 19f, 19f), 4f, 4f, fill)
        canvas.drawRect(7f, 6.5f, 17f, 11.5f, cut)
        canvas.drawCircle(8.8f, 15.3f, 1.2f, cut)
        canvas.drawCircle(15.2f, 15.3f, 1.2f, cut)
        canvas.drawLine(8f, 19f, 6f, 22.8f, line)
        canvas.drawLine(16f, 19f, 18f, 22.8f, line)
    }

    private fun train(canvas: Canvas) {
        canvas.drawRoundRect(RectF(5f, 1.5f, 19f, 18f), 5f, 5f, fill)
        canvas.drawRect(7.5f, 5f, 16.5f, 10f, cut)
        canvas.drawCircle(9f, 14f, 1.3f, cut)
        canvas.drawCircle(15f, 14f, 1.3f, cut)
        canvas.drawLine(8.5f, 18f, 6f, 22.8f, line)
        canvas.drawLine(15.5f, 18f, 18f, 22.8f, line)
        canvas.drawLine(7.2f, 20.5f, 16.8f, 20.5f, line)
    }

    private fun boat(canvas: Canvas) {
        canvas.drawRect(10.8f, 3f, 13.2f, 8f, fill)
        canvas.drawRoundRect(RectF(6.5f, 7.5f, 17.5f, 13.5f), 1.5f, 1.5f, fill)
        canvas.drawRect(8.5f, 9f, 11f, 11.5f, cut)
        canvas.drawRect(13f, 9f, 15.5f, 11.5f, cut)
        val hull = Path().apply {
            moveTo(2f, 13f)
            lineTo(22f, 13f)
            lineTo(18.5f, 18.5f)
            lineTo(5.5f, 18.5f)
            close()
        }
        canvas.drawPath(hull, fill)
        val waves = Path().apply {
            moveTo(2f, 21.5f)
            quadTo(4.5f, 19.8f, 7f, 21.5f)
            quadTo(9.5f, 23.2f, 12f, 21.5f)
            quadTo(14.5f, 19.8f, 17f, 21.5f)
            quadTo(19.5f, 23.2f, 22f, 21.5f)
        }
        canvas.drawPath(waves, line)
    }

    private fun cableway(canvas: Canvas) {
        canvas.drawLine(1.5f, 4.5f, 22.5f, 1.5f, line)
        canvas.drawLine(12f, 3f, 12f, 7.5f, line)
        canvas.drawRoundRect(RectF(5.5f, 7.5f, 18.5f, 22f), 3f, 3f, fill)
        canvas.drawRect(7.5f, 10f, 16.5f, 15.5f, cut)
    }

    private companion object {
        const val GRID = 24f
    }
}
