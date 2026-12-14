package mx.keyguard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.widget.TextView
import org.json.JSONObject

// Shared 24-unit paths keep control icons independent of the device emoji font.
class KeyLabel(context: Context) : TextView(context) {
    var hintKey: String? = null
    var previewEnabled = false
    var delayMs = 420L
    var repeatMs = 0L
    var onHold: (() -> Unit)? = null
    var onSlide: ((Int) -> Unit)? = null
    private var active = false
    private var anchor = 0f
    private var popup: android.widget.PopupWindow? = null
    private val timed = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow || !isShown || !isPressed) return
            active = true
            popup?.dismiss()
            onHold?.invoke()
            if (repeatMs > 0 && isAttachedToWindow) postDelayed(this,repeatMs)
        }
    }

    private fun showLetter() {
        if (!previewEnabled || !isAttachedToWindow || windowToken == null) return
        val label=TextView(context)
        label.text=text
        label.gravity=android.view.Gravity.CENTER
        label.setTextColor(android.graphics.Color.WHITE)
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,textSize*1.22f)
        label.background=android.graphics.drawable.GradientDrawable().apply {
            cornerRadius=width*.18f
            setColor(android.graphics.Color.rgb(45,84,128))
        }
        popup=android.widget.PopupWindow(label,(width*1.32f).toInt(),height,false).apply {
            isTouchable=false
            showAsDropDown(this@KeyLabel, -this@KeyLabel.width/6,-2*this@KeyLabel.height)
        }
    }
    override fun cancelLongPress() {
        super.cancelLongPress()
        removeCallbacks(timed)
        popup?.dismiss()
        popup=null
    }
    override fun onDetachedFromWindow() {
        cancelLongPress()
        super.onDetachedFromWindow()
    }
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                cancelLongPress()
                active=false
                anchor=e.rawX
                val handled=super.onTouchEvent(e)
                if (handled && onHold != null) postDelayed(timed,delayMs)
                if (handled) showLetter()
                return handled
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (active && onSlide!=null) {
                    val step=14f*resources.displayMetrics.density
                    val dx=((e.rawX-anchor)/step).toInt().coerceIn(-10,10)
                    if (dx!=0) onSlide?.invoke(dx)
                    anchor+=dx*step
                    return true
                }
                if (!active) anchor=e.rawX
            }
            android.view.MotionEvent.ACTION_CANCEL, android.view.MotionEvent.ACTION_UP -> {
                cancelLongPress()
                if (active) {
                    active=false
                    val cancel=android.view.MotionEvent.obtain(e)
                    cancel.action=android.view.MotionEvent.ACTION_CANCEL
                    super.onTouchEvent(cancel)
                    cancel.recycle()
                    return true
                }
            }
        }
        return super.onTouchEvent(e)
    }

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
        pen.strokeWidth = 1.8f
    }
    override fun onDraw(canvas: Canvas) {
        val icon = glyph
        if (icon==null) {
            super.onDraw(canvas)
            hintKey?.let { value ->
                val hintPaint=paint
                val size=hintPaint.textSize
                val color=hintPaint.color
                hintPaint.textSize=size*.42f
                hintPaint.alpha=185
                canvas.drawText(value,width*.69f,height*.27f,hintPaint)
                hintPaint.color=color
                hintPaint.textSize=size
            }
            return
        }
        val edge = minOf(side, width*.83f, height*.83f)
        pen.color = currentTextColor
        canvas.save()
        canvas.translate((width-edge)/2f,(height-edge)/2f)
        canvas.scale(edge/24f,edge/24f)
        canvas.drawPath(icon,pen)
        canvas.restore()
    }
}
