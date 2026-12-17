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

object SignedUpdate {
    private const val root="https://github.com/candidohernandez148-spec/NexaDrive/releases/download/"
    private fun stream(url:String,limit:Long,output:java.io.OutputStream,progress:(Long,Long)->Unit={_,_->}) {
        val c=URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout=15000
            c.readTimeout=30000
            check(c.responseCode==200 && c.url.protocol=="https")
            c.inputStream.use { input ->
                val buf=ByteArray(65536)
                var total=0L
                val expected=c.contentLengthLong
                check(expected<=limit)
                while(true) {
                    val n=input.read(buf)
                    if(n<0) break
                    total+=n
                    check(total<=limit)
                    output.write(buf,0,n)
                    progress(total,expected)
                }
            }
        } finally { c.disconnect() }
    }

    @Suppress("DEPRECATION")
    fun prepare(app:Drive,progress:(Long,Long)->Unit={_,_->}):android.content.Intent {
        val pm=app.packageManager
        val flags=android.content.pm.PackageManager.GET_SIGNATURES
        val installed=pm.getPackageInfo(app.packageName,flags)
        val raw=java.io.ByteArrayOutputStream()
        stream("https://api.github.com/repos/candidohernandez148-spec/NexaDrive/releases/latest",1048576,raw)
        val tag=JSONObject(raw.toString("UTF-8")).getString("tag_name")
        require(tag.matches(Regex("v[0-9]+[.][0-9]+[.][0-9]+")))
        check(ReleaseCheck.newer(installed.versionName.orEmpty(),tag))
        val url=root+tag+"/NexaDrive-arm64.apk"
        val sum=java.io.ByteArrayOutputStream()
        stream(url+".sha256",512,sum)
        val hash=sum.toString("UTF-8").trim().substringBefore(" ")
        require(hash.matches(Regex("[a-f0-9]{64}")))
        val dir=java.io.File(app.cacheDir,"updates").apply { mkdirs() }
        val apk=java.io.File(dir,"$hash.apk")
        val temp=java.io.File.createTempFile("download-",".apk",dir)
        try {
            val digest=java.security.MessageDigest.getInstance("SHA-256")
            java.security.DigestOutputStream(temp.outputStream(),digest).use { stream(url,160L*1048576,it,progress) }
            check(hash==digest.digest().joinToString("") { "%02x".format(it) })
            progress(-1,-1)
            val next=requireNotNull(pm.getPackageArchiveInfo(temp.path,flags))
            check(next.packageName==app.packageName && next.versionName==tag.drop(1) && next.versionCode>installed.versionCode)
            val signer=requireNotNull(installed.signatures?.singleOrNull())
            check(next.signatures?.singleOrNull()==signer)
            check(temp.renameTo(apk))
        } finally { temp.delete() }
        val uri=androidx.core.content.FileProvider.getUriForFile(app,app.packageName+".updates",apk)
        return android.content.Intent(android.content.Intent.ACTION_VIEW)
            .setDataAndType(uri,"application/vnd.android.package-archive")
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
