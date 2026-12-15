package mx.nexa

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build

// Only local diagnostic codes. Never save queries, titles, account or message data.
class ExitInfo(ctx:Context) {
    private val prefs=ctx.getSharedPreferences("channel_diagnostics",Context.MODE_PRIVATE)
    fun mark(step:String) { prefs.edit().putString("step",step).commit() }
    fun previous(ctx:Context):String? {
        val step=prefs.getString("step",null) ?: return null
        prefs.edit().clear().commit()
        if(Build.VERSION.SDK_INT<30) return "Operación interrumpida · $step"
        val exit=runCatching { ctx.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(null,0,1).firstOrNull() }.getOrNull()
        val reason=when(exit?.reason) {
            ApplicationExitInfo.REASON_CRASH -> "JAVA"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "NATIVO"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "MEMORIA"
            ApplicationExitInfo.REASON_ANR -> "ANR"
            else -> return null
        }
        return "Último cierre · $step-$reason"
    }
    fun clear() { prefs.edit().clear().commit() }
}
