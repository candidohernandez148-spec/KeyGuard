package mx.nexa

import android.app.*
import android.appwidget.*
import android.content.*
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.widget.RemoteViews
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class MemoryWidget:AppWidgetProvider() {
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray) {
        val app=context.applicationContext as Drive
        val data=runCatching { app.secrets.read("widget-thumb")?.bytes() }.getOrNull()
        val view=RemoteViews(app.packageName,R.layout.memory_widget)
        view.setImageViewBitmap(R.id.widgetPhoto,data?.let {BitmapFactory.decodeByteArray(it,0,it.size)})
        view.setOnClickPendingIntent(R.id.widgetRoot,PendingIntent.getActivity(app,700,Intent(app,Main::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        manager.updateAppWidget(ids,view)
    }
    override fun onDisabled(context:Context) { (context.applicationContext as Drive).secrets.remove("widget-thumb") }
}
fun Drive.widget(data:String?) {
    if(data==null) secrets.remove("widget-thumb") else secrets.put("widget-thumb",data)
    val wm=AppWidgetManager.getInstance(this)
    MemoryWidget().onUpdate(this,wm,wm.getAppWidgetIds(ComponentName(this,MemoryWidget::class.java)))
}
class TransferControl:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val app=context.applicationContext as Drive
        if(app.vault.busy.value) app.vault.paused.value=intent.action=="pause"
    }
}
suspend fun Drive.monitor() {
    runCatching {
        val mgr=getSystemService(ShortcutManager::class.java)
        mgr.dynamicShortcuts=listOf(4 to "Colecciones",5 to "Buscar",0 to "Nube",1 to "Transferencias").take(mgr.maxShortcutCountPerActivity).map { (id,title)->
            ShortcutInfo.Builder(this,"tab-$id").setShortLabel(title).setIcon(Icon.createWithResource(this,R.drawable.nexa))
                .setIntent(Intent(this,Main::class.java).setAction(Intent.ACTION_VIEW).putExtra("tab",id)).build()
        }
    }
    val nm=getSystemService(NotificationManager::class.java)
    nm.createNotificationChannel(NotificationChannel("transfers","Transferencias",NotificationManager.IMPORTANCE_LOW))
    combine(vault.busy,vault.paused,vault.meter,vault.batch){ busy,paused,meter,batch->
        Triple(busy || (batch?.total ?: 0)>0,paused,if(batch!=null && batch.total>0) (100.0*batch.done/batch.total).toInt() else if(meter!=null && meter.total>0) (100.0*meter.done/meter.total).toInt().coerceIn(0,100) else -1)
    }.distinctUntilChanged().collectLatest { (busy,paused,percent)->
        if(!busy) delay(450)
        if(!busy || !nm.areNotificationsEnabled() || secrets.read("notify-work")!="yes") nm.cancel(701)
        else runCatching {
            val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val toggle=PendingIntent.getBroadcast(this,701,Intent(this,TransferControl::class.java).setAction(if(paused) "resume" else "pause"),flags)
            val open=PendingIntent.getActivity(this,701,Intent(this,Main::class.java).putExtra("tab",1).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),flags)
            nm.notify(701,Notification.Builder(this,"transfers").setContentTitle("NexaDrive")
                .setContentText(if(paused) "Pausa entre bloques" else "Operación en curso")
                .setGroup("nexa.transfers").setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true).setOnlyAlertOnce(true)
                .setProgress(100,percent.coerceAtLeast(0),percent<0).setContentIntent(open)
                .addAction(Notification.Action.Builder(null as Icon?,if(paused) "Reanudar" else "Pausar",toggle).build()).build())
        }
    }
}
