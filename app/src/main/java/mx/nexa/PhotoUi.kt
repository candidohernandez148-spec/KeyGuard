package mx.nexa

import androidx.compose.foundation.*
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
    Back("M20 12H4 M11 5L4 12L11 19"),
    Play("M7 4L20 12L7 20Z"),
    Close("M5 5L19 19 M19 5L5 19"),
    Plus("M4 12H20 M12 4V20"),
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
fun PhotoHeader(tab:Int,label:String,waiting:Int,busy:Boolean,onTab:(Int)->Unit,sync:()->Unit,fraction:Float?=null) {
    val colors=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
        if(tab==1 || tab==2) IconButton(onClick={onTab(3)}) { Symbol(Mark.Back,"Volver") }
        Text(if(tab==3) "NexaDrive" else label,Modifier.weight(1f).padding(start=if(tab==1 || tab==2) 0.dp else 10.dp),
            color=colors.onSurface,fontSize=22.sp,fontWeight=FontWeight.Medium,letterSpacing=(-0.5).sp,
            maxLines=1,overflow=TextOverflow.Ellipsis)
        if(tab!=1) IconButton(onClick={onTab(1)}) {
            BadgedBox(badge={if(waiting>0) Badge { Text(waiting.toString()) }}) {
                if(busy) CircularProgressIndicator(Modifier.size(21.dp),strokeWidth=2.dp)
                else Symbol(Mark.Cloud,"Transferencias")
            }
        }
        if(tab==2 || tab==1) IconButton(enabled=!busy,onClick=sync){Symbol(Mark.Sync,"Sincronizar")}
        if(tab!=2) IconButton(onClick={onTab(2)},modifier=Modifier.semantics { contentDescription="Ajustes" }) {
            if(fraction!=null) CircularProgressIndicator(progress={fraction.coerceIn(0f,1f)},modifier=Modifier.size(43.dp),strokeWidth=3.dp)
            Box(Modifier.size(34.dp).background(Color(0xFF365EB0),CircleShape),contentAlignment=Alignment.Center) {
                Text("N",color=Color.White,fontSize=17.sp,fontWeight=FontWeight.Medium)
            }
        }
    }
}

@Composable
fun PhotoBar(tab:Int,labels:List<String>,change:(Int)->Unit) {
    val colors=MaterialTheme.colorScheme
    NavigationBar(containerColor=colors.surfaceContainer,tonalElevation=0.dp,windowInsets=WindowInsets(0,0,0,0)) {
        for((i,mark) in listOf(3 to Mark.Photos,4 to Mark.Albums,5 to Mark.Search,0 to Mark.Cloud)) {
            NavigationBarItem(selected=tab==i,onClick={change(i)},
                icon={Symbol(mark,heavy=tab==i)},label={Text(labels[i],fontSize=11.sp,maxLines=1,fontWeight=if(tab==i) FontWeight.SemiBold else FontWeight.Normal)},
                colors=NavigationBarItemDefaults.colors(indicatorColor=colors.primaryContainer,selectedIconColor=colors.onPrimaryContainer))
        }
    }
}
