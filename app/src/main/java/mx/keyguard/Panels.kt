package mx.keyguard

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject

class Panels(
    private val root: LinearLayout, private val state: PanelState,
    private val layout: JSONObject, private val px: (Int)->Int,
    private val ink: Int, private val panel: Int, private val contrast: Boolean, private val prose: Boolean,
    private val refresh: ()->Unit, private val close: ()->Unit
) {
    private val context = root.context
    private val blue = if (contrast) Color.YELLOW else Color.parseColor(if (ink == Color.WHITE) "#9BC6FA" else "#205EA6")
    private val paths = layout.getJSONObject("glyphs")
    private fun notice(message:String) = Toast.makeText(context,message,Toast.LENGTH_SHORT).show()
    private fun bar(height: Int, color: Int = panel): LinearLayout {
        val line = LinearLayout(context)
        line.setBackgroundColor(color)
        root.addView(line, LinearLayout.LayoutParams(-1,px(height)))
        return line
    }
    private fun LinearLayout.cell(label:String, size:Int, width:Float=1f, active:Boolean=false,
        description:String=label, click:(()->Unit)?=null): TextView {
        val item = KeyLabel(context)
        item.text=label
        item.contentDescription=description
        if(size<55 && paths.has(label)) item.bind(paths,label,px(size))
        item.gravity=Gravity.CENTER
        item.includeFontPadding=false
        item.setTextColor(if (active || contrast) blue else ink)
        if (click != null) item.background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x3382B9FA),null,android.graphics.drawable.ColorDrawable(Color.WHITE))
        item.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(size).toFloat())
        if (click!=null) item.setOnClickListener { click() }
        addView(item,LinearLayout.LayoutParams(0,-1,width))
        return item
    }
    private fun body(height:Int): LinearLayout {
        val scroll=ScrollView(context)
        val rows=LinearLayout(context)
        rows.orientation=LinearLayout.VERTICAL
        scroll.addView(rows)
        root.addView(scroll,LinearLayout.LayoutParams(-1,px(height)))
        return rows
    }
    fun emojis(put:(String)->Unit, erase:()->Unit) {
        val tabs=layout.getJSONArray("tabs")
        val icons=layout.getJSONArray("icons")
        val header=bar(108)
        header.cell("←",46,description="Volver al teclado",click=close)
        header.cell("Emojis",40,3.4f).gravity=Gravity.CENTER_VERTICAL
        header.cell("★",45,active=state.tab == -1,description="Favoritos") { state.tab=-1;state.filter="";refresh() }
        header.cell("⌕",45,active=state.tab == -2,description="Explorar temas") { state.tab=-2;state.filter="";refresh() }
        header.cell("⌫",45,description="Borrar",click=erase).holdToRepeat(erase)
        val nav=bar(98,Color.TRANSPARENT)
        for(i in 0 until tabs.length()) {
            nav.cell(icons.getString(i),43,active=state.tab==i,description=tabs.getString(i)) {
                state.tab=i;state.filter="";refresh()
            }.apply { if (state.tab==i) background=GradientDrawable().apply {
                cornerRadius=px(26).toFloat();setColor(if(contrast) Color.BLACK else panel);setStroke(px(2),blue)
            } }
        }
        val body=body(554)
        val filters=layout.getJSONObject("filters")
        if (state.tab == -2) {
            for(group in filters.keys().asSequence().toList().chunked(3)) {
                val line=LinearLayout(context)
                body.addView(line,LinearLayout.LayoutParams(-1,px(90)))
                for (name in group) line.cell(name,36,active=state.filter==name) { state.filter=name;refresh() }
            }
        }
        val list=when (state.tab) {
            -2 -> if(state.filter.isEmpty()) emptyList() else filters.getString(state.filter).split(" ")
            -1 -> state.favorites
            0 -> if(prose) state.recent else emptyList()
            else -> layout.getJSONObject("categories").getString(tabs.getString(state.tab)).split(" ")
        }
        if(list.isEmpty()) {
            val line=LinearLayout(context)
            body.addView(line,LinearLayout.LayoutParams(-1,px(140)))
            line.cell(when(state.tab) {
                -1 -> "Mantén pulsado un emoji para añadirlo"
                -2 -> "Elige un tema"
                else -> "Sin emojis recientes"
            },34)
        }
        for(group in list.chunked(8)) {
            val line=LinearLayout(context)
            body.addView(line,LinearLayout.LayoutParams(-1,px(92)))
            for(emoji in group) {
                line.cell(emoji,57) {
                    put(emoji)
                    if (prose) state.remember(emoji)
                }.setOnLongClickListener {
                    state.star(emoji)
                    notice(if(emoji in state.favorites) "Añadido a favoritos" else "Quitado de favoritos")
                    if(state.tab == -1) refresh()
                    true
                }
            }
            repeat(8-group.size) { line.cell("",1) }
        }
    }

    fun clips(save:()->Boolean, paste:()->Unit, insert:(String)->Unit) {
        fun now()=SystemClock.elapsedRealtime()
        state.prune(now())
        val header=bar(108)
        header.cell("←",46,description="Volver",click=close)
        header.cell("Portapapeles",40,3.4f).gravity=Gravity.CENTER_VERTICAL
        if(prose) for ((icon,name) in listOf("＋" to "Guardar","📌" to "Fijar","🗑" to "Borrar")) {
            header.cell(icon,45,active=state.action==name,description=name) {
                if(name=="Guardar") {
                    if(!save()) notice("No se pudo guardar el texto")
                    state.action=""
                } else state.action=if(state.action==name) "" else name
                refresh()
            }
        }
        val line=bar(97,Color.TRANSPARENT)
        line.cell(when(state.action) {
            "Fijar" -> "Fijar o soltar"
            "Borrar" -> "Toca para borrar"
            else -> "Recientes"
        },33,1.2f)
        line.cell("Pegar actual",30,active=true,click=paste)
        if (!prose) return
        line.cell(if(state.expanded) "Mostrar menos" else "Mostrar más",30) {
            state.expanded=!state.expanded;refresh()
        }
        val rows=body(555)
        if(state.cards.isEmpty()) {
            val empty=LinearLayout(context)
            rows.addView(empty,LinearLayout.LayoutParams(-1,px(190)))
            empty.cell("Pulsa ＋ para guardar texto durante 60 s",34)
            return
        }

        val columns=LinearLayout(context)
        rows.addView(columns,LinearLayout.LayoutParams(-1,-2))
        columns.setPadding(px(8),0,px(8),0)
        val lanes=List(3) { LinearLayout(context).apply {
            orientation=LinearLayout.VERTICAL
            columns.addView(this,LinearLayout.LayoutParams(0,-2,1f))
        } }
        val cards=state.cards.sortedByDescending { it.pinned }
        for ((i,card) in cards.take(if(state.expanded) 12 else 3).withIndex()) {
            val view=TextView(context)
            view.text=card.text
            view.contentDescription=(if(card.pinned) "Fijado, " else "")+card.text
            view.setTextColor(if(contrast) Color.YELLOW else ink)
            view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(34).toFloat())
            view.background=GradientDrawable().apply {
                setColor(if(contrast) Color.BLACK else panel)
                cornerRadius=px(22).toFloat()
                if (card.pinned || contrast) setStroke(px(if(card.pinned) 5 else 2),blue)
            }
            view.setPadding(px(21),px(15),px(21),px(15))
            view.maxLines=5
            view.ellipsize=android.text.TextUtils.TruncateAt.END
            view.height=px(244)
            view.setOnClickListener {
                if (card.expires<=now() || card !in state.cards) { refresh();return@setOnClickListener }
                when(state.action) {
                    "Fijar" -> {state.toggle(card,now());notice(if(card.pinned) "Fijado por 10 min" else "Disponible por 60 s")}
                    "Borrar" -> state.cards.remove(card)
                    else -> {insert(card.text);return@setOnClickListener}
                }
                state.action=""
                refresh()
            }
            lanes[i%3].addView(view,LinearLayout.LayoutParams(-1,-2).apply {
                setMargins(px(9),px(9),px(9),px(9))
            })
        }
    }
}
