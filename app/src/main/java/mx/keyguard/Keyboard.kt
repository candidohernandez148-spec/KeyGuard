package mx.keyguard

import android.content.ClipboardManager
import android.content.Intent
import android.provider.Settings
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import kotlin.math.min
import kotlin.math.roundToInt

class Keyboard : InputMethodService() {
    private val layout by lazy {
        JSONObject(assets.open("layout.json").bufferedReader().use { it.readText() })
    }
    private var board: LinearLayout? = null
    private var upper = true
    private var page = 0
    private val symbols get() = page != 0
    private var tools = 0
    private var scale = 1f
    private fun px(n: Int) = (n * scale).roundToInt()

    override fun onCreateInputView(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.rgb(11,11,11))
        board = root
        root.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ ->
            if (r-l > 0 && r-l != oldR-oldL) root.post { if (board === root) render() }
        }
        render()
        return root
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        page = 0
        tools = 0
        upper = (info.inputType and InputType.TYPE_MASK_VARIATION) !in listOf(128,144,224,32) &&
            info.inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT
        render()
    }

    private fun render() {
        val root = board ?: return
        val dm = resources.displayMetrics
        scale = min((root.width.takeIf { it > 0 } ?: dm.widthPixels)/945f, dm.heightPixels*0.56f/770)
        root.removeAllViews()
        fun row(keys: List<String>, n: Int) {
            val bar = n == -1
            val line = LinearLayout(this)
            if (bar) line.setBackgroundColor(Color.rgb(38,38,38))
            val margin = if (bar) 44 else 13
            line.setPadding(px(margin),0,px(margin),0)
            root.addView(line, LinearLayout.LayoutParams(-1, px(if (bar) 108 else if (n==0) 114 else 131)))
            keys.forEachIndexed { i, key ->
                val special = key in listOf("⇧","⌫","↵","!#1","ABC","◎","1/2","2/2")
                val weight = when (n) {
                    3 -> if (i==0 || i==8) 1.5f else 1f
                    4 -> listOf(1.38f,1f,1f,4.12f,1f,1.5f)[i]
                    else -> 1f
                }
                val cap = TextView(this)
                cap.text = if (key == "▤") "📋" else key
                if (bar) cap.contentDescription = when (key) {
                    "☺" -> "Emojis"
                    "▤" -> "Pegar del portapapeles"
                    "⚙" -> "Configuración de teclados"
                    "•••" -> "Más opciones"
                    "←" -> "Volver"
                    else -> key
                }
                cap.gravity = Gravity.CENTER
                cap.setTextColor(if (key=="⇧" && upper && !symbols) Color.rgb(79,148,235) else Color.WHITE)
                cap.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                    px(if (key.length>4) 30 else if (key.length>=3) 38 else if (bar) 43 else 51).toFloat())
                cap.background = GradientDrawable().apply {
                    cornerRadius = px(if (bar) 44 else 13).toFloat()
                    setColor(Color.parseColor(if (key == "•••") "#00000000" else if (bar) "#404040" else if (special) "#181818" else "#2D2D2D"))
                }
                cap.setOnClickListener { press(key) }
                val accent = mapOf("a" to "á","e" to "é","i" to "í","o" to "ó","u" to "ú")[key.lowercase()]
                if (accent != null) cap.setOnLongClickListener {
                    press(if (upper) accent.uppercase() else accent)
                    true
                }
                if (bar && i > 0) {
                    line.addView(android.widget.Space(this), LinearLayout.LayoutParams(0, 1, 1f))
                }
                val gap = px(if (bar) 0 else 7)
                val params = if (bar) LinearLayout.LayoutParams(px(79),px(79))
                    else LinearLayout.LayoutParams(0,-1,weight)
                line.addView(cap, params.apply {
                    setMargins(gap,px(if (n==0) 20 else 14),gap,px(if (n==0) 10 else 15))
                })
            }
        }
        val toolbar = layout.getJSONArray(when (tools) {
            1 -> "emoji"
            2 -> "shortcuts"
            else -> "toolbar"
        })
        row(List(toolbar.length()) { toolbar.getString(it) }, -1)
        val rows = layout.getJSONArray(when (page) {
            1 -> "symbols"
            2 -> "symbols2"
            else -> "letters"
        })
        for (n in 0..3) {
            val keys = rows.getString(n).map {
                if (!upper && !symbols) it.lowercase() else it.toString()
            }
            row(if (symbols && n == 3) listOf("$page/2") + keys + "⌫" else keys, n)
        }
        val bottom = layout.getJSONArray("bottom")
        row((0..5).map { if (it==0 && symbols) "ABC" else bottom.getString(it) },4)
        root.setPadding(0,0,0,px(18))
    }

    private fun press(key: String) {
        val editor = currentInputConnection ?: return
        when (key) {
            "☺" -> tools = 1
            "⚙" -> startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "•••" -> tools = 2
            "←" -> tools = 0
            "▤" -> getSystemService(ClipboardManager::class.java).primaryClip?.let {
                if (it.itemCount > 0) it.getItemAt(0).text?.let { text -> editor.commitText(text,1) }
            }
            "◎" -> getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            "⇧" -> upper = !upper
            "!#1","2/2" -> page = 1
            "1/2" -> page = 2
            "ABC" -> page = 0
            "⌫" -> if (!editor.getSelectedText(0).isNullOrEmpty()) editor.commitText("",1)
                    else editor.deleteSurroundingTextInCodePoints(1,0)
            "↵" -> if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            else -> {
                editor.commitText(if (key.startsWith("Español")) " " else key,1)
                if (key.first().isLetter() && !key.startsWith("Español") && upper) upper = false
                else return
            }
        }
        render()
    }
}
