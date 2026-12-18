package mx.nexa

import androidx.compose.foundation.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.text.Normalizer

object PhotoLabels {
    private val locale=Locale.forLanguageTag("es-MX")
    private val short=DateTimeFormatter.ofPattern("EEE, d 'de' MMM",locale)
    private val long=DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy",locale)
    fun day(date:LocalDate,today:LocalDate)=when(date) {
        today -> "Hoy"
        today.minusDays(1) -> "Ayer"
        else -> date.format(if(today.year==date.year) short else long).replaceFirstChar { it.uppercase(locale) }
    }
    private val accents=Regex("\\p{M}+")
    fun normalize(value:String)=Normalizer.normalize(value.trim(),Normalizer.Form.NFD).replace(accents,"").lowercase(locale)
    fun match(normalizedQuery:String,index:String)=normalizedQuery.split(' ').all { index.contains(it) }
}

enum class Mark(val svg:String) {
    Photos("M5 3H19Q21 3 21 5V19Q21 21 19 21H5Q3 21 3 19V5Q3 3 5 3Z M3 17L9 11L14 16L17 13L21 17 M15 7A1.5 1.5 0 1 0 18 7A1.5 1.5 0 1 0 15 7"),
    Albums("M7 3H19Q21 3 21 5V15Q21 17 19 17H8Q6 17 6 15V5Q6 3 7 3Z M2 8V18Q2 21 5 21H16 M7 14L11 10L14 13L17 10L21 14"),
    Folder("M2.5 6Q2.5 4 5 4H10L12.5 7H19Q21.5 7 21.5 9V18Q21.5 20 19 20H5Q2.5 20 2.5 18Z M3 10H21"),
    Search("M3 10A7 7 0 1 0 17 10A7 7 0 1 0 3 10 M15 15L21 21"),
    Cloud("M7 19H17.5A4.5 4.5 0 0 0 18.5 10A7 7 0 0 0 5 9A5.1 5.1 0 0 0 7 19Z"),
    More("M4 12H5 M11.5 12H12.5 M19 12H20"),
    Heart("M12 21L4 13C-2 5 7 1 12 7C17 1 26 5 20 13Z"),
    Bin("M3 6H21 M9 6V3H15V6 M6 6L7 21H17L18 6 M10 10V17 M14 10V17"),
    Lock("M7 10V7A5 5 0 1 1 17 7V10 M6 10H18Q20 10 20 12V19Q20 21 18 21H6Q4 21 4 19V12Q4 10 6 10Z M12 14V17"),
    Copies("M9 3H19Q21 3 21 5V15H9Z M5 8H3V21H15V19"),
    Check("M5 12L10 17L19 7"),
    Document("M6 2H14L20 8V20Q20 22 18 22H6Q4 22 4 20V4Q4 2 6 2Z M14 2V8H20 M8 13H16 M8 17H14"),
    Download("M12 3V15 M7 10L12 15L17 10 M4 16V19Q4 21 6 21H18Q20 21 20 19V16"),
    Chevron("M15 5L8 12L15 19"),
    Back("M20 12H4 M11 5L4 12L11 19"),
    Play("M7 4L20 12L7 20Z"),
    Close("M5 5L19 19 M19 5L5 19"),
    Plus("M4 12H20 M12 4V20"),
    Settings("M3 6H8 M12 6H21 M3 18H12 M16 18H21 M3 12H14 M18 12H21 M8 6A2 2 0 1 0 12 6A2 2 0 1 0 8 6 M14 12A2 2 0 1 0 18 12A2 2 0 1 0 14 12 M12 18A2 2 0 1 0 16 18A2 2 0 1 0 12 18"),
    Transfer("M7 20V4L3 8 M7 4L11 8 M17 4V20L13 16 M17 20L21 16"),
    Clock("M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12 M12 7V12L15 14"),
    Phone("M7 2H17Q19 2 19 4V20Q19 22 17 22H7Q5 22 5 20V4Q5 2 7 2 M11 18H13"),
    Calendar("M5 5H19Q21 5 21 7V19Q21 21 19 21H5Q3 21 3 19V7Q3 5 5 5 M3 10H21 M8 3V7 M16 3V7 M8 15H10"),
    Video("M4 6H14Q16 6 16 8V16Q16 18 14 18H4Q2 18 2 16V8Q2 6 4 6 M16 10L22 7V17L16 14"),
    Pause("M9 5V19 M15 5V19"),
    Edit("M4 16L16 4Q17 3 18 4L20 6Q21 7 20 8L8 20L3 21Z M14 6L18 10"),
    Expand("M3 9V4H9 M15 4H21V9 M3 15V20H9 M15 20H21V15"),
    Info("M3 12A9 9 0 1 0 21 12A9 9 0 1 0 3 12 M12 11V16 M12 7.5V8"),
    View("M4 4H10V10H4Z M14 4H20V10H14Z M4 14H10V20H4Z M14 14H20V20H14Z"),
    Sync("M4 10A8 8 0 0 1 18 7L20 9M20 4V9H15 M20 14A8 8 0 0 1 6 17L4 15 M4 20V15H9")
}
@Composable
fun Symbol(mark:Mark,label:String?=null,sizeDp:Int=24,tint:Color=LocalContentColor.current,heavy:Boolean=false) {
    val path=remember(mark) { PathParser().parsePathString(mark.svg).toPath() }
    Canvas(Modifier.size(sizeDp.dp).semantics { if(label!=null) contentDescription=label }) {
        scale(size.width/24f,size.height/24f,pivot=Offset.Zero) {
            drawPath(path,tint,style=if(mark==Mark.Play) Fill else Stroke(
                width=if(mark==Mark.More) 3.6f else if(heavy) 2.35f else 1.75f,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}

@Composable
fun DriveWordmark(modifier:Modifier=Modifier) {
    val colors=MaterialTheme.colorScheme
    Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Canvas(Modifier.size(32.dp)) {
            val u=size.width/32f
            drawRoundRect(colors.primary,cornerRadius=androidx.compose.ui.geometry.CornerRadius(10*u))
            fun stroke(x:Float,y:Float,xx:Float,yy:Float,opacity:Float=1f) =
                drawLine(colors.onPrimary.copy(alpha=opacity),Offset(x*u,y*u),Offset(xx*u,yy*u),3.4f*u,StrokeCap.Round)
            stroke(8.5f,22f,8.5f,10f,.72f)
            stroke(23.5f,22f,23.5f,10f,.72f)
            stroke(8.5f,10f,23.5f,22f)
        }
        Text("NexaDrive",fontSize=22.sp,letterSpacing=(-.8).sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
fun PhotoHeader(tab:Int,label:String,waiting:Int,busy:Boolean,onTab:(Int)->Unit,sync:()->Unit,fraction:Float?=null) {
    val colors=MaterialTheme.colorScheme
    val secondary=tab==1 || tab==2
    Row(Modifier.fillMaxWidth().heightIn(min=64.dp).padding(start=if(secondary) 4.dp else 18.dp,end=6.dp),
        verticalAlignment=Alignment.CenterVertically) {
        if(secondary) IconButton(onClick={onTab(3)}) { Symbol(Mark.Back,"Volver") }
        if(tab==3) DriveWordmark(Modifier.weight(1f))
        else Text(label,Modifier.weight(1f),fontSize=23.sp,fontWeight=FontWeight.SemiBold,
            letterSpacing=(-.7).sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        if(tab!=1) IconButton(onClick={onTab(1)}) {
            BadgedBox(badge={if(waiting>0) Badge { Text(if(waiting>99) "99+" else waiting.toString()) }}) {
                Box(Modifier.size(34.dp),contentAlignment=Alignment.Center) {
                    Symbol(Mark.Transfer,"Transferencias",20,colors.onSurface)
                    if(busy) {
                        if(fraction==null) CircularProgressIndicator(Modifier.size(32.dp),strokeWidth=2.dp)
                        else CircularProgressIndicator(progress={fraction.coerceIn(0f,1f)},modifier=Modifier.size(32.dp),strokeWidth=2.dp)
                    }
                }
            }
        }
        if(secondary) IconButton(enabled=!busy,onClick=sync){Symbol(Mark.Sync,"Sincronizar")}
        if(tab!=2) IconButton(onClick={onTab(2)}) { Symbol(Mark.Settings,"Ajustes",23) }
    }
}

private val destinations=listOf(3 to Mark.Photos,4 to Mark.Albums,5 to Mark.Search,0 to Mark.Cloud)

@Composable
fun PhotoBar(tab:Int,labels:List<String>,change:(Int)->Unit) {
    val c=MaterialTheme.colorScheme
    HorizontalDivider(color=c.outlineVariant.copy(alpha=.48f),thickness=.5.dp)
    Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal=4.dp)) {
        for((i,mark) in destinations) {
            val active=tab==i
            val ink by animateColorAsState(if(active) c.primary else c.onSurfaceVariant,tween(160),label="Destino")
            val fill by animateFloatAsState(if(active) 1f else 0f,tween(180),label="Selección")
            Column(Modifier.weight(1f).selectable(active,role=Role.Tab,onClick={ if(!active) change(i) })
                .padding(vertical=9.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Box(Modifier.size(54.dp,30.dp).background(c.primary.copy(alpha=.12f*fill),CircleShape),contentAlignment=Alignment.Center) {
                    Symbol(mark,sizeDp=22,tint=ink,heavy=active)
                }
                Text(labels[i],color=ink,fontSize=12.sp,lineHeight=19.sp,maxLines=1,overflow=TextOverflow.Ellipsis,
                    fontWeight=if(active) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

@Composable
fun SectionTitle(title:String) {
    HorizontalDivider(Modifier.padding(top=6.dp),color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.55f))
    Text(title,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold,letterSpacing=(-.25).sp)
}

// Keep presentation steady across the short gaps between consecutive workers.
// Never delay the lock itself or use this grace period for worker scheduling.
@Composable
internal fun Vault.uiBusy():Boolean {
    val running by busy.collectAsState()
    val folderActive by remember(this) { kotlinx.coroutines.flow.combine(batch,busy) { b,active ->
        active || (b?.total ?: 0)>0
    } }.collectAsState(initial=busy.value || (batch.value?.total ?: 0)>0)
    val active=running || folderActive
    var held by remember(this) { mutableStateOf(active) }
    LaunchedEffect(active) {
        if(!active && held) kotlinx.coroutines.delay(450)
        held=active
    }
    return active || held
}

@Composable
internal fun TransferHeader(app:Drive,tab:Int,label:String,waiting:Int,busy:Boolean,onTab:(Int)->Unit) {
    val batch by app.vault.batch.collectAsState()
    val meter by app.vault.meter.collectAsState()
    val ratio=batch?.takeIf { it.total>0 }?.let { it.done.toFloat()/it.total }
        ?: meter?.takeIf { it.total>0 }?.let { it.done.toFloat()/it.total }
    PhotoHeader(tab,label,waiting,busy,onTab,{app.refresh()},ratio)
}
