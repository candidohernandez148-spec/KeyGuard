package mx.keyguard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.widget.TextView
import org.json.JSONObject

// Shared 24-unit paths keep control icons independent of the device emoji font.
class KeyLabel(context: Context) : TextView(context) {
    private var glyph: Path? = null
    private var side = 0f
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    fun bind(paths: JSONObject, key: String, size: Int) {
        if (!paths.has(key)) return
        val tokens = paths.getString(key).split(' ').iterator()
        fun nextFloat() = tokens.next().toFloat()
        glyph = Path().apply {
            while (tokens.hasNext()) when (tokens.next()) {
                "M" -> moveTo(nextFloat(), nextFloat())
                "L" -> lineTo(nextFloat(), nextFloat())
                "Q" -> quadTo(nextFloat(), nextFloat(), nextFloat(), nextFloat())
                "C" -> cubicTo(nextFloat(), nextFloat(), nextFloat(), nextFloat(), nextFloat(), nextFloat())
                "Z" -> close()
            }
        }
        text = ""
        side = size.toFloat()
        pen.strokeWidth = if (key == "•••") 3f else 1.8f
    }
    override fun onDraw(canvas: Canvas) {
        val icon = glyph ?: return super.onDraw(canvas)
        val edge = minOf(side, width*.83f, height*.83f)
        pen.color = currentTextColor
        canvas.save()
        canvas.translate((width-edge)/2f,(height-edge)/2f)
        canvas.scale(edge/24f,edge/24f)
        canvas.drawPath(icon,pen)
        canvas.restore()
    }
}
