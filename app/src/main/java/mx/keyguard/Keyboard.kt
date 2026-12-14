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
    private var addressKey: String? = null
    private fun duration(id:String) = layout.getJSONObject("timing").getJSONArray(id).getLong(option(id))
    private var locked = false
    private var shiftAt = -1000L
    private var spaceAt = -1000L
    private var cursor = -1
    private var pendingSpaceEnd = -1
    private var spaceLeft: String? = null
    private var selectionVersion = 0L

    private fun clearBoundary() {
        spaceAt = -1000L
        pendingSpaceEnd = -1
        spaceLeft = null
        correction = null
    }

    private fun markSpace(now: Long, expectedEnd: Int) {
        if (!prose || expectedEnd < 0) return
        val before = currentInputConnection?.getTextBeforeCursor(32,0)?.toString() ?: return
        if (!before.endsWith(" ")) return
        pendingSpaceEnd = expectedEnd
        spaceLeft = before
        spaceAt = now
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int,
        newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart,oldSelEnd,newSelStart,newSelEnd,candidatesStart,candidatesEnd)
        if (oldSelStart == newSelStart && oldSelEnd == newSelEnd) return
        cursor = if (newSelStart == newSelEnd) newSelStart else -1
        if (pendingSpaceEnd != cursor || cursor < 0) clearBoundary()
        requestStripUpdate()
    }

    private fun requestStripUpdate() {
        val version = ++selectionVersion
        val pad = board ?: return
        if (!prose || tools != 0 || !isInputViewShown) return
        pad.postDelayed({
            if (selectionVersion == version && board === pad && prose && tools == 0 &&
                !symbols && !showTools && option("suggest")==0 &&
                !pad.touching && isInputViewShown && displayedWindow != contextWords()) render()
        }, 75L)
    }

    private var page = 0
    private val symbols get() = page != 0
    private var tools = 0
    private var scale = 1f
    private fun px(n: Int) = (n * scale).roundToInt()

    private val words by lazy { Words(this, layout) }
    private var calculator = Calculator()
    private var correction: Pair<String,String>? = null
    private val panels = PanelState()
    private var showTools = false
    private var settingsPage = 0
    private val expireClip = Runnable {
        panels.prune(SystemClock.elapsedRealtime())
        if (tools == 6 && isInputViewShown) render() else scheduleExpiry()
    }

    private fun scheduleExpiry() {
        mainHandler.removeCallbacks(expireClip)
        val next = panels.cards.minOfOrNull { it.expires } ?: return
        mainHandler.postDelayed(expireClip, (next-SystemClock.elapsedRealtime()).coerceAtLeast(1L))
    }

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onFinishInput() {
        clearBoundary()
        displayedWindow = null
        cursor = -1
        selectionVersion++
        calculator = Calculator()
        prose=false
        tools=0
        board?.removeAllViews()
        super.onFinishInput()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(expireClip)
        panels.cards.clear()
        words.close()
        super.onDestroy()
    }

    private var displayedWindow: WordWindow? = null
    private fun contextWords(): WordWindow? {
        if (!prose) return null
        val editor = currentInputConnection ?: return null
        if (!editor.getSelectedText(0).isNullOrEmpty()) return null
        val left = editor.getTextBeforeCursor(80,0)?.toString() ?: return null
        val right = editor.getTextAfterCursor(4,0)?.toString() ?: return null
        // Short fields expose the complete prefix in most editors. The callback
        // can arrive after the edit, so avoid redrawing for its offset alone.
        val window = WordWindow(if (left.length<80) left.length else cursor,left,right)
        return window.takeIf { it.valid }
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
        if (!isInputViewShown) return
        val editor = currentInputConnection ?: return
        val undo = correction?.takeIf {
            pendingSpaceEnd >= 0 && editor.getTextBeforeCursor(32,0)?.toString() == spaceLeft
        }
        clearBoundary()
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
        clearBoundary()
    }

    private fun saveClipboard(): Boolean {
        if (!prose) return false
        val manager = getSystemService(ClipboardManager::class.java) ?: return false
        val clip = manager.primaryClip ?: return false
        if (clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true ||
            clip.itemCount == 0) return false
        val text = clip.getItemAt(0).text?.toString() ?: return false
        return panels.add(text, SystemClock.elapsedRealtime())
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
        root.onRelease = { if (board === root) requestStripUpdate() }
        root.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ ->
            if (board===root) positionPad()
            if (r-l > 0 && r-l != oldR-oldL) root.post { if (board === root) render() }
        }
        render()
        return host
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        clearBoundary()
        displayedWindow = null
        selectionVersion++
        cursor = if (info.initialSelStart == info.initialSelEnd) info.initialSelStart else -1
        panels.reset()
        showTools=false
        settingsPage=0
        page = 0
        tools = 0
        locked = false
        shiftAt = -1000L
        spaceAt = -1000L
        val kind = info.inputType and InputType.TYPE_MASK_CLASS
        numeric = kind == InputType.TYPE_CLASS_NUMBER || kind == InputType.TYPE_CLASS_PHONE
        addressKey = Editing.addressKey(info.inputType)
        prose = Editing.allowWords(info.inputType,info.imeOptions)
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
        val glyphs = layout.getJSONObject("glyphs")
        val accentColor = Color.parseColor(if (light) "#205EA6" else "#9BC6FA")
        val ink = if (light) Color.BLACK else Color.WHITE
        val surface = Color.parseColor(if (light) "#E7EBF1" else "#14171C")
        val panel = Color.parseColor(if (light) "#F8FAFD" else "#242930")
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
                val item = KeyLabel(this)
                item.includeFontPadding = false
                item.maxLines = 2
                item.ellipsize = android.text.TextUtils.TruncateAt.END
                item.setPadding(px(8),0,px(8),0)
                item.gravity = Gravity.CENTER
                item.text = key
                item.contentDescription = when (key) {
                    "◀" -> "Izquierda"
                    "▶" -> "Derecha"
                    "▲" -> "Arriba"
                    "▼" -> "Abajo"
                    "←" -> "Volver"
                    else -> key
                }
                item.bind(glyphs,key,px(45))
                item.setTextColor(if (contrast) Color.YELLOW else ink)
                item.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(when {
                    key.length>14 -> 30
                    key.length>2 -> 33
                    else -> 41
                }).toFloat())
                item.background = GradientDrawable().apply {
                    cornerRadius = px(14).toFloat()
                    setColor(if (contrast) Color.BLACK else panel)
                    if (contrast) setStroke(px(3), Color.YELLOW)
                }
                item.background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x3382B9FA),item.background,null)
                item.setOnClickListener { action(key) }
                line.addView(item,LinearLayout.LayoutParams(0,-1,1f).apply { setMargins(px(6),px(5),px(6),px(5)) })
            }
        }
        fun open(id: Int) { panels.action=""; tools = id; render() }
        fun insert(text: String) { currentInputConnection?.commitText(text,1); upper = locked; open(0) }
        if (tools == 3) {
            val options = layout.getJSONArray("options")
            val groups = layout.getJSONArray("sections")
            val names = List(groups.length()) { groups.getJSONArray(it).getString(0) }
            val nav = LinearLayout(this)
            root.addView(nav,LinearLayout.LayoutParams(-1,px(110)))
            for ((i,title) in (listOf("←")+names).withIndex()) {
                val tab = KeyLabel(this)
                tab.text = title
                tab.gravity = Gravity.CENTER
                tab.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(29).toFloat())
                tab.setTextColor(if (contrast) Color.YELLOW else if (i==settingsPage+1) accentColor else ink)
                if(i==0) {
                    tab.contentDescription="Volver"
                    tab.bind(glyphs,title,px(45))
                }
                if(i==settingsPage+1) tab.setBackgroundColor(panel)
                tab.setOnClickListener { if(i==0) open(0) else {settingsPage=i-1;render()} }
                nav.addView(tab,LinearLayout.LayoutParams(0,-1,when(i){0->.42f;3->1.25f;else->1f}))
            }
            buttons(listOf("Herramientas")) { open(2) }
            val group=groups.getJSONArray(settingsPage)
            for (i in 1 until group.length()) {
                val id=group.getString(i)
                val spec=(0 until options.length()).map { options.getJSONArray(it) }.first { it.getString(0)==id }
                val index=option(id)
                val line=LinearLayout(this)
                line.setPadding(px(36),0,px(36),0)
                line.background=android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x3382B9FA),android.graphics.drawable.ColorDrawable(panel),null)
                root.addView(line,LinearLayout.LayoutParams(-1,px(125)).apply { bottomMargin=px(2) })
                for (value in listOf(false,true)) {
                    val label=TextView(this)
                    label.text=spec.getString(if(value) index+2 else 1)
                    label.setTextColor(if(contrast) Color.YELLOW else if(value) accentColor else ink)
                    label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(if(value) 32 else 35).toFloat())
                    label.gravity=Gravity.CENTER_VERTICAL or (if(value) Gravity.END else Gravity.START)
                    line.addView(label,LinearLayout.LayoutParams(0,-1,if(value) 1f else 2.2f))
                }
                line.contentDescription=spec.getString(1)+", "+spec.getString(index+2)
                line.setOnClickListener {
                    val next=(index+1)%(spec.length()-2)
                    if (id=="swipe" && next==1 && !Trace.loaded) {
                        android.widget.Toast.makeText(this,"Esta compilación no incluye el motor de trazos",android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        prefs.edit().putInt(id,next).apply()
                        if(id=="capital" && !locked) upper=shouldCapitalize()
                        if(id=="learn") words.loadPersonal(next==1)
                        render()
                    }
                }
            }
            if (settingsPage==2) buttons(listOf("Borrar palabras","Restablecer ajustes")) {
                open(if(it.startsWith("Borrar")) 8 else 9)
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
        if (tools == 1 || tools == 6) {
            val view = Panels(root, panels, layout, ::px, ink, panel, contrast, prose, ::render) { open(0) }
            if (tools == 1) view.emojis({ currentInputConnection?.commitText(it,1) }, ::erase)
            else {
                view.clips(::saveClipboard, { press("▤"); open(0) }, ::insert)
                scheduleExpiry()
            }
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
        val letters = mutableMapOf<View,String>()
        fun row(keys: List<String>, n: Int) {
            val bar = n == -1
            val line = LinearLayout(this)
            if (bar) line.setBackgroundColor(surface)
            val margin = 12
            line.setPadding(px(margin),0,px(margin),0)
            root.addView(line, LinearLayout.LayoutParams(-1, px(if (bar) 116 else ((if(n==0) 110 else 129)*height).roundToInt())))
            keys.forEachIndexed { i, key ->
                val special = key in listOf("⇧","⌫","↵","!#1","ABC","◎","1/2","2/2")
                val weight = if (numeric) 1f else when (n) {
                    3 -> if (i==0 || i==8) 1.5f else 1f
                    4 -> listOf(1.38f,1f,1f,4.12f,1f,1.5f)[i]
                    else -> 1f
                }
                val cap = KeyLabel(this)
                val legend = if (key=="⇧" && locked) "⇪" else key
                cap.text = legend
                cap.gravity = Gravity.CENTER
                cap.includeFontPadding = false
                cap.setSingleLine(true)
                cap.contentDescription = when (key) {
                    "☺" -> "Emojis"
                    "▤" -> "Portapapeles"
                    "⚙" -> "Ajustes"
                    "⇧" -> if(locked) "Mayúsculas bloqueadas" else "Mayúsculas"
                    "⌫" -> "Borrar"
                    "↵" -> "Intro"
                    "◎" -> "Cambiar teclado"
                    else -> key
                }
                cap.bind(glyphs,legend,px(if(bar) 49 else 46))
                cap.setTextColor(when {
                    contrast -> Color.YELLOW
                    key=="↵" -> Color.parseColor(if(light) "#FFFFFF" else "#102945")
                    key=="⇧" && upper && !symbols -> accentColor
                    key.startsWith("Español") -> if(light) Color.DKGRAY else Color.parseColor("#D1D7E2")
                    else -> ink
                })
                cap.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(when {
                    key.length>4 -> 30
                    key.length>=3 -> 36
                    n==0 -> 42
                    else -> 49
                }).toFloat())
                val face = GradientDrawable().apply {
                    cornerRadius = px(if(bar) 28 else listOf(16,4,30)[option("shape")]).toFloat()
                    if (contrast) setStroke(px(2),Color.YELLOW)
                    setColor(when {
                        contrast -> Color.BLACK
                        bar -> Color.TRANSPARENT
                        key=="↵" -> accentColor
                        special -> if(light) Color.parseColor("#D0D9E6") else panel
                        else -> if(light) Color.WHITE else Color.parseColor("#333840")
                    })
                }
                val gap = px(if(bar) 0 else gapSize)
                val vgap = px(if(bar) 0 else 10)
                val insetFace=android.graphics.drawable.InsetDrawable(face,gap,vgap,gap,vgap)
                cap.background=android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x4482B9FA),insetFace,
                    android.graphics.drawable.ColorDrawable(Color.WHITE))
                cap.setPadding(0,0,0,0)
                cap.setOnClickListener {
                    if (option("vibrate")==1) it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    press(key)
                }
                cap.delayMs=duration("hold")
                cap.previewEnabled=prose && !bar && key.length==1 && key[0].isLetterOrDigit() && option("peek")==1
                if (key=="⌫") {
                    cap.repeatMs=duration("repeat")
                    cap.onHold={erase()}
                }
                if (key.startsWith("Español")) {
                    when (option("space")) {
                        0 -> {
                            cap.onHold={clearBoundary()}
                            cap.onSlide={ dx ->
                                repeat(kotlin.math.abs(dx)) {
                                    sendDownUpKeyEvents(if(dx<0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
                                }
                            }
                        }
                        1 -> {
                            cap.repeatMs=110L
                            cap.onHold={clearBoundary();currentInputConnection?.commitText(" ",1);Unit}
                        }
                    }
                }
                if (key.length==1 && key[0].isLetter() && prose && !symbols && option("swipe")==1 && Trace.loaded) {
                    letters[cap] = key.lowercase()
                    cap.traceLetters(letters) { trace ->
                        Trace.decode(trace,words.base)?.let { match ->
                            insert((if (upper) match.replaceFirstChar { it.uppercase() } else match)+" ")
                        }
                    }
                }
                val alt = layout.getJSONObject("secondary")
                val low = key.lowercase()
                val alternate = option("alternate")==1
                if (!bar && alt.has(low) && (alternate || low in listOf("a","e","i","o","u"))) {
                    val value = alt.getString(low)
                    val output = if (upper && !symbols) value.uppercase() else value
                    if (alternate) cap.hintKey=output
                    cap.onHold={press(output)}
                }
                if (key=="." && !symbols && addressKey!=null) cap.onHold={press(".com")}
                line.addView(cap,LinearLayout.LayoutParams(0,-1,weight))
            }
        }
        val toolbar = layout.getJSONArray("toolbar")
        val snapshot = if (prose && !symbols && option("suggest")==0 && !showTools)
            contextWords() else null
        displayedWindow = snapshot
        val choices = if (snapshot == null) emptyList() else words.choices(snapshot.raw,snapshot.previous)
        if (choices.isEmpty() || snapshot == null) row(List(toolbar.length()) { toolbar.getString(it) }, -1)
        else {
            val strip=LinearLayout(this)
            root.addView(strip,LinearLayout.LayoutParams(-1,px(116)))
            val expand=KeyLabel(this)
            expand.bind(glyphs,"←",px(44))
            expand.setTextColor(if(contrast) Color.YELLOW else accentColor)
            expand.contentDescription="Mostrar herramientas"
            expand.setOnClickListener { showTools=true;render() }
            strip.addView(expand,LinearLayout.LayoutParams(px(108),-1))
            for ((index,candidate) in choices.withIndex()) {
                val item=TextView(this)
                item.text=candidate
                item.setSingleLine(true)
                item.ellipsize=android.text.TextUtils.TruncateAt.END
                item.gravity=Gravity.CENTER
                item.setPadding(px(9),0,px(9),0)
                item.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(35).toFloat())
                item.setTextColor(if(contrast) Color.YELLOW else if(index==0) accentColor else ink)
                item.setOnClickListener {
                    if (contextWords()==snapshot && replaceTail(snapshot.raw,snapshot.completion(candidate,locked,upper))) {
                        upper=locked
                        clearBoundary()
                    }
                    render()
                }
                strip.addView(item,LinearLayout.LayoutParams(0,-1,1f))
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
        row((0..5).map {
            when {
                it==0 && symbols -> "ABC"
                it==2 && !symbols -> addressKey ?: bottom.getString(it)
                else -> bottom.getString(it)
            }
        },4)

    }

    private fun press(key: String) {
        val editor = currentInputConnection ?: return
        if (key !in listOf("☺","▤","⚙","←")) showTools=false
        val spaceStart = cursor
        val now = SystemClock.uptimeMillis()
        val isSpace = key.startsWith("Español")
        val doubleSpace = isSpace && prose && now-spaceAt in 0L..400L &&
            pendingSpaceEnd >= 0 && spaceLeft != null && editor.getTextBeforeCursor(32,0)?.toString()==spaceLeft
        if (key != "⌫") clearBoundary()
        if (key != "⇧") shiftAt = -1000L
        when (key) {
            "☺" -> tools = 1
            "⚙" -> tools = 3
            "←" -> tools = 0
            "▤" -> if (tools!=6) { panels.action=""; tools=6 } else getSystemService(ClipboardManager::class.java)?.primaryClip?.let {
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
            "↵" -> if (!sendDefaultEditorAction(true)) {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                upper = locked || (prose && option("capital")==0)
            }
            else -> {
                if (isSpace) {
                    var learnWord = ""
                    if (prose && !doubleSpace && (option("learn")==1 || option("correct")==1)) {
                        val raw = contextWords()?.raw.orEmpty()
                        val fix = if (option("correct")==1) words.fix(raw) else null
                        if (fix!=null && replaceTail(raw,fix+" ")) {
                            markSpace(now, if(spaceStart<0) -1 else spaceStart-raw.length+fix.length+1)
                            correction = raw to (fix+" ")
                            upper=locked
                            render()
                            return
                        }
                        if (option("learn")==1) learnWord=raw
                    }
                    val replace = doubleSpace && prose && option("period") == 0 &&
                        editor.getSelectedText(0).isNullOrEmpty() &&
                        editor.getTextAfterCursor(1,0)?.let { right ->
                            Editing.canAddPeriod(editor.getTextBeforeCursor(2,0)?.toString().orEmpty(),right.toString())
                        } == true
                    if (replace) {
                        if (!replaceTail(" ", ". ")) editor.commitText(" ",1)
                    } else if (editor.commitText(" ", 1)) {
                        if (learnWord.isNotEmpty()) words.learn(learnWord)
                        markSpace(now, if(spaceStart<0) -1 else spaceStart+1)
                    }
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
