package mx.keyguard

import android.content.ClipboardManager
import android.os.SystemClock
import android.text.TextUtils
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
    private val prefs by lazy { getSharedPreferences("keyboard", MODE_PRIVATE) }
    private fun option(key: String) = prefs.getInt(key, 0)
    private var prose = false
    private var numeric = false
    private var locked = false
    private var shiftAt = -1000L
    private var spaceAt = -1000L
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
        locked = false
        shiftAt = -1000L
        spaceAt = -1000L
        val kind = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        numeric = kind == InputType.TYPE_CLASS_NUMBER || kind == InputType.TYPE_CLASS_PHONE
        prose = kind == InputType.TYPE_CLASS_TEXT && variation in setOf(
            InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
            InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT,
            InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT, InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS
        ) && (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0
        upper = shouldCapitalize()
        render()
    }

    private fun shouldCapitalize(): Boolean = prose && option("capital") == 0 &&
        (currentInputConnection?.getCursorCapsMode(TextUtils.CAP_MODE_SENTENCES) ?: 0) != 0

    private fun render() {
        val root = board ?: return
        val dm = resources.displayMetrics
        scale = min((root.width.takeIf { it > 0 } ?: dm.widthPixels)/945f, dm.heightPixels*0.56f/770)
        root.removeAllViews()
        val light = option("theme") == 1
        val ink = if (light) Color.BLACK else Color.WHITE
        val surface = Color.parseColor(if (light) "#E3E6EB" else "#0B0B0B")
        val panel = Color.parseColor(if (light) "#CFD5DE" else "#262626")
        root.setBackgroundColor(surface)
        val hand = option("hand")
        val inset = ((root.width.takeIf { it > 0 } ?: dm.widthPixels) * 0.18f).roundToInt()
        root.setPadding(if (hand == 2) inset else 0, 0, if (hand == 1) inset else 0, px(18))
        if (hand != 0) scale *= 0.82f
        if (tools == 3) {
            fun setting(label: String, action: () -> Unit) {
                val item = TextView(this)
                item.text = label
                item.gravity = Gravity.CENTER
                item.setTextColor(ink)
                item.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(37).toFloat())
                item.setBackgroundColor(panel)
                item.setOnClickListener { action() }
                root.addView(item, LinearLayout.LayoutParams(-1, px(120)).apply { bottomMargin = px(4) })
            }
            setting("←   KeyGuard") { tools = 0; render() }
            val options = layout.getJSONArray("options")
            for (i in 0 until options.length()) {
                val spec = options.getJSONArray(i)
                val id = spec.getString(0)
                val index = option(id)
                setting(spec.getString(1) + "   ·   " + spec.getString(2 + index)) {
                    prefs.edit().putInt(id, (index + 1) % (spec.length() - 2)).apply()
                    if (id == "capital" && !locked) upper = shouldCapitalize()
                    render()
                }
            }
            return
        }
        fun row(keys: List<String>, n: Int) {
            val bar = n == -1
            val line = LinearLayout(this)
            if (bar) line.setBackgroundColor(panel)
            val margin = if (bar) 44 else 13
            line.setPadding(px(margin),0,px(margin),0)
            root.addView(line, LinearLayout.LayoutParams(-1, px(if (bar) 108 else if (n==0) 114 else 131)))
            keys.forEachIndexed { i, key ->
                val special = key in listOf("⇧","⌫","↵","!#1","ABC","◎","1/2","2/2")
                val weight = if (numeric) 1f else when (n) {
                    3 -> if (i==0 || i==8) 1.5f else 1f
                    4 -> listOf(1.38f,1f,1f,4.12f,1f,1.5f)[i]
                    else -> 1f
                }
                val cap = TextView(this)
                cap.text = when {
                    key == "▤" -> "📋"
                    key == "⇧" && locked -> "⇪"
                    else -> key
                }
                if (bar) cap.contentDescription = when (key) {
                    "☺" -> "Emojis"
                    "▤" -> "Pegar del portapapeles"
                    "⚙" -> "Configuración de KeyGuard"
                    "•••" -> "Más opciones"
                    "←" -> "Volver"
                    else -> key
                }
                cap.gravity = Gravity.CENTER
                cap.setTextColor(if (key=="⇧" && upper && !symbols) Color.rgb(79,148,235) else ink)
                cap.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                    px(if (key.length>4) 30 else if (key.length>=3) 38 else if (bar) 43 else 51).toFloat())
                cap.background = GradientDrawable().apply {
                    cornerRadius = px(if (bar) 44 else 13).toFloat()
                    setColor(Color.parseColor(when {
                        key == "•••" -> "#00000000"
                        light && (bar || special) -> "#BFC8D4"
                        light -> "#FFFFFF"
                        bar -> "#404040"
                        special -> "#181818"
                        else -> "#2D2D2D"
                    }))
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
        if (numeric) {
            val input = currentInputEditorInfo?.inputType ?: 0
            val phone = (input and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_PHONE
            row(listOf("1","2","3","⌫"),1)
            row(listOf("4","5","6",if (phone) "+" else "◎"),2)
            row(listOf("7","8","9",if (phone) "*" else "↵"),3)
            val last = mutableListOf("0")
            if (phone) last.addAll(listOf("#","◎","↵"))
            else {
                if (input and InputType.TYPE_NUMBER_FLAG_SIGNED != 0) last.add(0,"-")
                if (input and InputType.TYPE_NUMBER_FLAG_DECIMAL != 0) last.add(".")
            }
            row(last,4)
            return
        }
        val rows = layout.getJSONArray(when (page) {
            1 -> "symbols"
            2 -> "symbols2"
            else -> "letters"
        })
        for (n in 0..3) {
            if (n == 0 && !symbols && option("numbers") != 0) continue
            val keys = rows.getString(n).map {
                if (!upper && !symbols) it.lowercase() else it.toString()
            }
            row(if (symbols && n == 3) listOf("$page/2") + keys + "⌫" else keys, n)
        }
        val bottom = layout.getJSONArray("bottom")
        row((0..5).map { if (it==0 && symbols) "ABC" else bottom.getString(it) },4)

    }

    private fun press(key: String) {
        val editor = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        val isSpace = key.startsWith("Español")
        val doubleSpace = isSpace && now - spaceAt <= 400
        spaceAt = -1000L
        if (key != "⇧") shiftAt = -1000L
        when (key) {
            "☺" -> tools = 1
            "⚙" -> tools = 3
            "•••" -> tools = 2
            "←" -> tools = 0
            "▤" -> getSystemService(ClipboardManager::class.java)?.primaryClip?.let {
                if (it.itemCount > 0) it.getItemAt(0).text?.let { text -> editor.commitText(text,1) }
            }
            "◎" -> getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
            "⇧" -> {
                locked = !locked && now - shiftAt <= 400
                upper = locked || !upper
                shiftAt = if (locked) -1000L else now
            }
            "!#1","2/2" -> page = 1
            "1/2" -> page = 2
            "ABC" -> page = 0
            "⌫" -> if (!editor.getSelectedText(0).isNullOrEmpty()) editor.commitText("",1)
                    else editor.deleteSurroundingTextInCodePoints(1,0)
            "↵" -> if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            else -> {
                if (isSpace) {
                    val replace = doubleSpace && prose && option("period") == 0 &&
                        editor.getSelectedText(0).isNullOrEmpty() &&
                        editor.getTextBeforeCursor(2, 0)?.let {
                            it.length == 2 && it[0].isLetterOrDigit() && it[1] == ' '
                        } == true
                    if (replace) {
                        editor.beginBatchEdit()
                        try {
                            if (editor.deleteSurroundingText(1, 0)) editor.commitText(". ", 1)
                            else editor.commitText(" ", 1)
                        } finally { editor.endBatchEdit() }
                    } else if (editor.commitText(" ", 1)) spaceAt = now
                    upper = locked || shouldCapitalize()
                } else {
                    editor.commitText(key, 1)
                    if (key.first().isLetter() && upper && !locked) upper = false
                    else return
                }
            }
        }
        render()
    }
}
