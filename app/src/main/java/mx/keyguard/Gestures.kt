package mx.keyguard

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.KeyEvent
import android.widget.LinearLayout
import kotlin.math.abs

class Pad(context: Context) : LinearLayout(context) {
    var onHistory: ((Boolean) -> Unit)? = null
    private var start: Float? = null
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) start = null
        if (e.actionMasked == MotionEvent.ACTION_POINTER_DOWN && e.pointerCount == 2 && onHistory != null) {
            start = (e.getX(0) + e.getX(1)) / 2
            val cancel = MotionEvent.obtain(e)
            cancel.action = MotionEvent.ACTION_CANCEL
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        val x = start
        if (x != null) {
            if (e.actionMasked == MotionEvent.ACTION_POINTER_UP && e.pointerCount == 2) {
                val dx = (e.getX(0)+e.getX(1))/2-x
                if (abs(dx)>width*0.16f) onHistory?.invoke(dx>0)
            }
            return true
        }
        return super.dispatchTouchEvent(e)
    }
}

@SuppressLint("ClickableViewAccessibility")
fun View.holdToRepeat(erase: () -> Unit) {
    val repeat = object : Runnable {
        override fun run() {
            if (isAttachedToWindow && isPressed) {
                erase()
                postDelayed(this, 80)
            }
        }
    }
    setOnLongClickListener { erase(); postDelayed(repeat,100); true }
    setOnTouchListener { _, e ->
        if (e.actionMasked != MotionEvent.ACTION_MOVE) removeCallbacks(repeat)
        false
    }
}

@SuppressLint("ClickableViewAccessibility")
fun View.spaceDrag(move: (Int) -> Unit) {
    var x = 0f
    var active = false
    setOnLongClickListener { active = true; true }
    setOnTouchListener { _, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x = e.rawX; active = false }
            MotionEvent.ACTION_MOVE -> if (active) {
                val step = resources.displayMetrics.density * 14
                val delta = ((e.rawX-x)/step).toInt().coerceIn(-10,10)
                repeat(abs(delta)) { move(if (delta<0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT) }
                x += step*delta
            } else x = e.rawX
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> active = false
        }
        false
    }
}

@SuppressLint("ClickableViewAccessibility")
fun View.traceLetters(letters: Map<View,String>, accept: (String) -> Unit) {
    val location = IntArray(2)
    var path = ""
    var tracing = false
    var longPress = false
    val longTimeout = Runnable { longPress = true }
    setOnTouchListener { _, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                path = letters[this].orEmpty()
                tracing = false
                longPress = false
                postDelayed(longTimeout, android.view.ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (!longPress || tracing) {
                for ((key, label) in letters) {
                    key.getLocationOnScreen(location)
                    if (abs(e.rawX-location[0]-key.width/2f)<key.width*0.55f &&
                        abs(e.rawY-location[1]-key.height/2f)<key.height*0.55f) {
                        if (!path.endsWith(label) && path.length<64) {
                            path += label
                            tracing = true
                            cancelLongPress()
                            isPressed = false
                        }
                        break
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longTimeout)
                if (tracing) {
                    isPressed = false
                    if (e.actionMasked == MotionEvent.ACTION_UP) accept(path)
                    return@setOnTouchListener true
                }
            }
        }
        false
    }
}
