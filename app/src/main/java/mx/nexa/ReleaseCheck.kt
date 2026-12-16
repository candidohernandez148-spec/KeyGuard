package mx.nexa

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

object ReleaseCheck {
    const val page="https://github.com/candidohernandez148-spec/NexaDrive/releases"
    private const val latest="https://api.github.com/repos/candidohernandez148-spec/NexaDrive/releases/latest"

    fun newer(current:String,tag:String):Boolean {
        fun components(version:String)=version.removePrefix("v").split(".").map { it.toIntOrNull() ?: -1 }
        val a=components(current)
        val b=components(tag)
        if(a.size!=3 || b.size!=3 || (a+b).any {it<0}) return false
        for(i in 0..2) if(a[i]!=b[i]) return b[i]>a[i]
        return false
    }
    fun status(current:String):String {
        val connection=URL(latest).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout=10000
            connection.readTimeout=10000
            connection.setRequestProperty("Accept","application/vnd.github+json")
            connection.setRequestProperty("User-Agent","NexaDrive/$current")
            if(connection.responseCode==404) return "No hay una publicación estable disponible en GitHub."
            check(connection.responseCode==200) { "GitHub no está disponible. Inténtalo más tarde." }
            val release=JSONObject(connection.inputStream.bufferedReader().use {it.readText()})
            val version=release.getString("tag_name")
            val files=release.getJSONArray("assets")
            if(!newer(current,version)) return "No se encontró una versión estable más reciente."
            val hasApk=(0 until files.length()).any {
                val name=files.getJSONObject(it).getString("name")
                name.endsWith(".apk",true) && !name.contains("unsigned",true) && !name.contains("debug",true)
            }
            return if(hasApk) "Versión $version disponible. Revisa la publicación para instalarla."
                else "Versión $version publicada sin APK de distribución."
        } finally { connection.disconnect() }
    }
}
