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
    private var board: Pad? = null
    private var frame: android.widget.FrameLayout? = null
    private var floating = false
    private var relativeX = .5f
    private var relativeY = .85f

    private fun positionPad() {
        val host = frame ?: return
        val pad = board ?: return
        pad.translationX = if (floating) (host.width-pad.width).coerceAtLeast(0)*relativeX else 0f
        pad.translationY = if (floating) (host.height-pad.height).coerceAtLeast(0)*relativeY else 0f

    }

    override fun onComputeInsets(outInsets: InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        val pad = board ?: return
        val host = frame ?: return
        if (!floating || !pad.isShown) return
        val pos = IntArray(2)
        host.getLocationInWindow(pos)
        outInsets.contentTopInsets = pos[1]+host.height
        outInsets.visibleTopInsets = outInsets.contentTopInsets
        pad.getLocationInWindow(pos)
        outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(pos[0],pos[1],pos[0]+pad.width,pos[1]+pad.height)
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun addHandle(pad: Pad, ink: Int) {
        val handle = TextView(this)
        handle.gravity = Gravity.CENTER
        handle.setTextColor(ink)
        handle.text = "⠿    Mover    ·    Toca para anclar"
        handle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(34).toFloat())
        handle.setOnClickListener { floating=false; render() }
        var x=0f
        var y=0f
        var startX=0f
        var startY=0f
        var dragging=false
        handle.setOnTouchListener { view,event ->
            val host=frame ?: return@setOnTouchListener false
            when(event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    x=event.rawX; y=event.rawY
                    startX=pad.translationX; startY=pad.translationY
                    dragging=false
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx=event.rawX-x
                    val dy=event.rawY-y
                    if (kotlin.math.abs(dx)+kotlin.math.abs(dy)>px(18)) dragging=true
                    if (dragging) {
                        relativeX=((startX+dx)/(host.width-pad.width).coerceAtLeast(1)).coerceIn(0f,1f)
                        relativeY=((startY+dy)/(host.height-pad.height).coerceAtLeast(1)).coerceIn(0f,1f)
                        positionPad()
                        host.requestLayout()
                    }
                }
                android.view.MotionEvent.ACTION_UP -> if (!dragging) view.performClick()
            }
            true
        }
        pad.addView(handle, LinearLayout.LayoutParams(-1,px(85)))
    }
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

    private val words by lazy { Words(this, layout) }
    private var calculator = Calculator()
    private var correction: Pair<String,String>? = null
    private var category = 0
    private var settingsPage = 0
    private var clipAt = 0L
    private var savedClip: String? = null
    private val expireClip = Runnable { savedClip = null }
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onFinishInput() {
        correction = null
        calculator = Calculator()
        prose=false
        tools=0
        board?.removeAllViews()
        super.onFinishInput()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(expireClip)
        savedClip = null
        words.close()
        super.onDestroy()
    }

    private fun contextWords(): Pair<String,String> {
        val editor = currentInputConnection ?: return "" to ""
        if (!prose || !editor.getSelectedText(0).isNullOrEmpty()) return "" to ""
        val text = editor.getTextBeforeCursor(80,0)?.toString().orEmpty()
        val word = text.takeLastWhile { it.isLetter() }
        val before = text.dropLast(word.length)
        if (before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in "¡¿(") return "" to ""
        if (word.length > 30) return "" to ""
        return word to before.trimEnd().takeLastWhile { it.isLetter() }
    }

    private fun replaceTail(old: String, value: String): Boolean {
        val editor = currentInputConnection ?: return false
        if (!prose || !editor.getSelectedText(0).isNullOrEmpty()) return false
        if (old.isNotEmpty() && editor.getTextBeforeCursor(old.length,0)?.toString() != old) return false
        editor.beginBatchEdit()
        try {
            if (old.isNotEmpty() && !editor.deleteSurroundingText(old.length,0)) return false
            if (editor.commitText(value,1)) return true
            if (old.isNotEmpty()) editor.commitText(old,1)
            return false
        } finally { editor.endBatchEdit() }
    }

    private fun erase() {
        val editor = currentInputConnection ?: return
        val undo = correction
        correction = null
        spaceAt = -1000L
        if (undo != null && replaceTail(undo.second,undo.first)) return
        if (!editor.getSelectedText(0).isNullOrEmpty()) {
            editor.commitText("",1)
            return
        }
        if (!prose) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            return
        }
        val text = editor.getTextBeforeCursor(256,0)?.toString()
        if (text.isNullOrEmpty()) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            return
        }
        val iterator = android.icu.text.BreakIterator.getCharacterInstance()
        iterator.setText(text)
        val boundary = iterator.preceding(text.length)
        if (boundary < 0 || !editor.deleteSurroundingText(text.length-boundary,0))
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    private fun command(action: Int) {
        currentInputConnection?.performContextMenuAction(action)
        correction = null
        spaceAt = -1000L
    }

    private fun saveClipboard() {
        if (!prose) return
        val manager = getSystemService(ClipboardManager::class.java) ?: return
        val clip = manager.primaryClip ?: return
        if (clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true ||
            clip.itemCount == 0) return
        val text = clip.getItemAt(0).text?.toString() ?: return
        if (text.isBlank() || text.length > 2000) return
        savedClip = text
        clipAt = SystemClock.elapsedRealtime()
        mainHandler.removeCallbacks(expireClip)
        mainHandler.postDelayed(expireClip, 60000)
    }

    override fun onCreateInputView(): View {
        val host = android.widget.FrameLayout(this)
        frame = host
        val root = Pad(this)
        host.addView(root,android.widget.FrameLayout.LayoutParams(-1,-2))
        host.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> if (frame===host) positionPad() }
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.rgb(11,11,11))
        board = root
        root.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ ->
            if (board===root) positionPad()
            if (r-l > 0 && r-l != oldR-oldL) root.post { if (board === root) render() }
        }
        render()
        return host
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        correction=null
        settingsPage=0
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
        if (!prose) floating=false
        calculator = Calculator()
        words.loadPersonal(prose && option("learn")==1)
        upper = shouldCapitalize()
        render()
    }

    private fun shouldCapitalize(): Boolean = prose && option("capital") == 0 &&
        (currentInputConnection?.getCursorCapsMode(TextUtils.CAP_MODE_SENTENCES) ?: 0) != 0

    private fun render() {
        val root = board ?: return
        val dm = resources.displayMetrics
        val host = frame ?: return
        val available = host.width.takeIf { it > 0 } ?: dm.widthPixels
        val padWidth = if (floating) (available*.82f).roundToInt() else available
        val targetWidth = if (floating) padWidth else -1
        if (root.layoutParams.width != targetWidth) {
            root.layoutParams = android.widget.FrameLayout.LayoutParams(targetWidth,-2)
        }
        host.minimumHeight = if (floating) (dm.heightPixels*.68f).roundToInt() else 0
        scale = min(padWidth/945f, dm.heightPixels*0.56f/(if (floating) 960f else 890f))
        root.post { if (board===root) positionPad() }
        root.removeAllViews()
        root.onHistory = if (tools==0 && prose) { right ->
            command(if (right) android.R.id.redo else android.R.id.undo)
        } else null
        val height = listOf(1f,0.88f,1.1f)[option("height")]
        val gapSize = listOf(7,4,10)[option("gap")]
        val light = option("theme") == 1
        val ink = if (light) Color.BLACK else Color.WHITE
        val surface = Color.parseColor(if (light) "#E3E6EB" else "#0B0B0B")
        val panel = Color.parseColor(if (light) "#CFD5DE" else "#262626")
        root.setBackgroundColor(surface)
        val hand = if (floating) 0 else option("hand")
        val inset = (padWidth * 0.18f).roundToInt()
        root.setPadding(if (hand == 2) inset else 0, 0, if (hand == 1) inset else 0, px(18))
        if (hand != 0) scale *= 0.82f
        if (floating) addHandle(root,ink)
        val contrast = option("theme") == 2
        fun buttons(keys: List<String>, action: (String) -> Unit) {
            val line = LinearLayout(this)
            root.addView(line, LinearLayout.LayoutParams(-1,px(117)))
            for (key in keys) {
                val item = TextView(this)
                item.gravity = Gravity.CENTER
                item.text = key
                item.setTextColor(if (contrast) Color.YELLOW else ink)
                item.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(when {
                    key.length>24 -> 28
                    key.length>8 -> 33
                    else -> 40
                }).toFloat())
                item.background = GradientDrawable().apply {
                    cornerRadius = px(14).toFloat()
                    setColor(if (contrast) Color.BLACK else panel)
                    if (contrast) setStroke(px(3), Color.YELLOW)
                }
                item.setOnClickListener { action(key) }
                line.addView(item,LinearLayout.LayoutParams(0,-1,1f).apply { setMargins(px(6),px(5),px(6),px(5)) })
            }
        }
        fun open(id: Int) { tools = id; render() }
        fun insert(text: String) { currentInputConnection?.commitText(text,1); upper = locked; open(0) }
        if (tools == 3) {
            val options = layout.getJSONArray("options")
            val pages = (options.length()+4)/5
            buttons(listOf("←   KeyGuard","Ajustes ${settingsPage+1}/$pages  ›")) {
                if (it.startsWith("←")) open(0)
                else { settingsPage=(settingsPage+1)%pages; render() }
            }
            for (i in settingsPage*5 until min(options.length(), settingsPage*5+5)) {
                val spec = options.getJSONArray(i)
                val id = spec.getString(0)
                val index = option(id)
                buttons(listOf(spec.getString(1)+"  ·  "+spec.getString(2+index))) {
                    val next = (index+1)%(spec.length()-2)
                    if (id == "swipe" && next == 1 && !Trace.loaded) {
                        android.widget.Toast.makeText(this,"Esta compilación no incluye el motor de trazos",android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        prefs.edit().putInt(id,next).apply()
                        if (id == "capital" && !locked) upper=shouldCapitalize()
                        if (id == "learn") words.loadPersonal(next == 1)
                        render()
                    }
                }
            }
            if (settingsPage==pages-1) {
                buttons(listOf("Borrar palabras","Restablecer ajustes")) { open(if(it.startsWith("Borrar")) 8 else 9) }
            }
            return
        }
        if (tools == 8 || tools == 9) {
            buttons(listOf("Cancelar",if (tools==8) "Confirmar borrado" else "Restablecer")) {
                if (it != "Cancelar") {
                    if (tools==8) words.clearWords()
                    else { prefs.edit().clear().apply(); words.loadPersonal(false) }
                }
                open(3)
            }
            return
        }
        if (tools == 1) {
            val categories = layout.getJSONObject("categories")
            val names = listOf("Caras","Manos","Favoritos")
            buttons(listOf("←")+names) { if(it=="←") open(0) else {category=names.indexOf(it);render()} }
            for (group in categories.getString(names[category]).split(" ").chunked(6))
                buttons(group) { currentInputConnection?.commitText(it,1) }
            buttons(listOf("⌫","Listo")) { if(it=="⌫") erase() else open(0) }
            return
        }
        if (tools == 2) {
            buttons(listOf("←","¿","¡","ü","@","#")) { if(it=="←") open(0) else insert(it) }
            val arrows = mapOf("◀" to KeyEvent.KEYCODE_DPAD_LEFT,"▲" to KeyEvent.KEYCODE_DPAD_UP,
                "▼" to KeyEvent.KEYCODE_DPAD_DOWN,"▶" to KeyEvent.KEYCODE_DPAD_RIGHT)
            buttons(arrows.keys.toList()) { sendDownUpKeyEvents(arrows.getValue(it)) }
            val actions = mapOf("Seleccionar todo" to android.R.id.selectAll,"Copiar" to android.R.id.copy,
                "Cortar" to android.R.id.cut,"Pegar" to android.R.id.paste,
                "Deshacer" to android.R.id.undo,"Rehacer" to android.R.id.redo)
            for (group in actions.keys.chunked(3)) buttons(group) { command(actions.getValue(it)) }
            buttons(listOf("Frases","Calculadora","Una mano")) {
                when(it) {
                    "Frases" -> open(4)
                    "Calculadora" -> open(5)
                    else -> { floating=false; prefs.edit().putInt("hand",(hand+1)%3).apply(); open(0) }
                }
            }
            buttons(listOf("Ajustes","Portapapeles",if(floating) "Anclar" else "Flotante")) {
                when(it) {
                    "Ajustes" -> open(3)
                    "Portapapeles" -> open(6)
                    else -> { floating=!floating; open(0) }
                }
            }
            return
        }
        if (tools==4) {
            buttons(listOf("←   Frases rápidas")) { open(2) }
            val phrases = layout.getJSONObject("phrases")
            for (group in phrases.keys().asSequence().map { phrases.getString(it) }.toList().chunked(2))
                buttons(group) { insert(it) }
            return
        }
        if (tools==5) {
            buttons(listOf("←",calculator.display,"Insertar")) {
                if (it=="←") open(2)
                if (it=="Insertar" && calculator.display!="Error") insert(calculator.display)
            }
            for (group in listOf("789÷","456×","123−","0.=+","C⌫"))
                buttons(group.map { it.toString() }) { calculator.input(it); render() }
            return
        }
        if (tools==6) {
            buttons(listOf("←  Portapapeles")) { open(0) }
            buttons(listOf("Pegar texto actual")) { press("▤"); open(0) }
            if (prose) {
                buttons(listOf("Guardar copia 60 s")) { saveClipboard(); render() }
                if (savedClip != null && SystemClock.elapsedRealtime()-clipAt < 60000)
                    buttons(listOf("Pegar copia","Borrar copia")) {
                        if (it=="Pegar copia" && SystemClock.elapsedRealtime()-clipAt < 60000)
                            savedClip?.let { value -> insert(value) }
                        else { savedClip=null; render() }
                    }
            }
            return
        }
        val letters = mutableMapOf<View,String>()
        fun row(keys: List<String>, n: Int) {
            val bar = n == -1
            val line = LinearLayout(this)
            if (bar) line.setBackgroundColor(panel)
            val margin = if (bar) 44 else 13
            line.setPadding(px(margin),0,px(margin),0)
            root.addView(line, LinearLayout.LayoutParams(-1, px(if (bar) 108 else ((if(n==0) 114 else 131)*height).roundToInt())))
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
                cap.setTextColor(if (key=="⇧" && upper && !symbols) Color.rgb(79,148,235) else if(contrast) Color.YELLOW else ink)
                cap.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                    px(if (key.length>4) 30 else if (key.length>=3) 38 else if (bar) 43 else 51).toFloat())
                cap.background = GradientDrawable().apply {
                    cornerRadius = px(if (bar) 44 else listOf(13,3,30)[option("shape")]).toFloat()
                    if (contrast) setStroke(px(2),Color.YELLOW)
                    setColor(Color.parseColor(when {
                        key == "•••" -> "#00000000"
                        light && (bar || special) -> "#BFC8D4"
                        light -> "#FFFFFF"
                        bar -> "#404040"
                        special -> "#181818"
                        else -> "#2D2D2D"
                    }))
                }
                cap.setOnClickListener {
                    if (option("vibrate")==1) it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    press(key)
                }
                if (key=="⌫") cap.holdToRepeat { erase() }
                if (key.startsWith("Español")) cap.spaceDrag {
                    spaceAt = -1000L
                    correction = null
                    sendDownUpKeyEvents(it)
                }
                if (key.length==1 && key[0].isLetter() && prose && !symbols && option("swipe")==1 && Trace.loaded) {
                    letters[cap] = key.lowercase()
                    cap.traceLetters(letters) { trace ->
                        Trace.decode(trace,words.base)?.let { match ->
                            insert((if (upper) match.replaceFirstChar { it.uppercase() } else match)+" ")
                        }
                    }
                }
                val accent = mapOf("a" to "á","e" to "é","i" to "í","o" to "ó","u" to "ú")[key.lowercase()]
                if (accent != null) cap.setOnLongClickListener {
                    press(if (upper) accent.uppercase() else accent)
                    true
                }
                if (bar && i > 0) {
                    line.addView(android.widget.Space(this), LinearLayout.LayoutParams(0, 1, 1f))
                }
                val gap = px(if (bar) 0 else gapSize)
                val params = if (bar) LinearLayout.LayoutParams(px(79),px(79))
                    else LinearLayout.LayoutParams(0,-1,weight)
                line.addView(cap, params.apply {
                    setMargins(gap,px(if (n==0) 20 else 14),gap,px(if (n==0) 10 else 15))
                })
            }
        }
        val toolbar = layout.getJSONArray("toolbar")
        row(List(toolbar.length()) { toolbar.getString(it) }, -1)
        if (prose && !symbols && option("suggest")==0) {
            val (raw,previous) = contextWords()
            val choices = words.choices(raw,previous)
            if (choices.isNotEmpty()) buttons(choices) { candidate ->
                val word = if (raw.firstOrNull()?.isUpperCase()==true || upper)
                    candidate.replaceFirstChar { it.uppercase() } else candidate
                if (contextWords() == (raw to previous) && replaceTail(raw,word+" ")) {
                    upper=locked
                    correction=null
                    spaceAt = -1000L
                }
                render()
            }
        }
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
        if (key != "⌫") correction = null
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
            "▤" -> if (tools!=6) tools=6 else getSystemService(ClipboardManager::class.java)?.primaryClip?.let {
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
            "⌫" -> erase()
            "↵" -> if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            else -> {
                if (isSpace) {
                    if (prose && !doubleSpace && (option("learn")==1 || option("correct")==1)) {
                        val raw = contextWords().first
                        val fix = if (option("correct")==1) words.fix(raw) else null
                        if (fix!=null && replaceTail(raw,fix+" ")) {
                            correction = raw to (fix+" ")
                            upper=locked
                            spaceAt=now
                            render()
                            return
                        }
                        if (option("learn")==1) words.learn(raw)
                    }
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
                    if (key.first().isLetter() && !locked) upper = false
                    if (!prose && !key.first().isLetter()) return
                }
            }
        }
        render()
    }
}
