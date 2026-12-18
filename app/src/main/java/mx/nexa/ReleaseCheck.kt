package mx.nexa

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

object ReleaseCheck {
    const val page="https://github.com/candidohernandez148-spec/NexaDrive/releases"
    private const val releases="https://api.github.com/repos/candidohernandez148-spec/NexaDrive/releases"
    private val tagFormat=Regex("v[0-9]+[.][0-9]+[.][0-9]+")
    const val asset="NexaDrive-arm64.apk"

    data class Update(val tag:String,val preview:Boolean) {
        var notes:String=""
            private set
        fun withNotes(body:String)=apply {
            notes=body.substringBefore("### Instalación").lineSequence()
                .map { it.trim().trimStart('#','-','*',' ').take(160) }
                .filter { it.isNotBlank() && !it.startsWith("http") }.take(5).joinToString("\n")
        }
        val description get()=if(preview) "Versión preliminar $tag disponible" else "Versión estable $tag disponible"
    }

    fun newer(current:String,tag:String):Boolean {
        fun components(version:String)=version.removePrefix("v").split(".").map { it.toIntOrNull() ?: -1 }
        val a=components(current)
        val b=components(tag)
        if(a.size!=3 || b.size!=3 || (a+b).any {it<0}) return false
        for(i in 0..2) if(a[i]!=b[i]) return b[i]>a[i]
        return false
    }
    private fun eligible(release:JSONObject,current:String,previews:Boolean):Update? {
        val tag=release.optString("tag_name")
        val preview=release.optBoolean("prerelease")
        if(release.optBoolean("draft",true) || (preview && !previews) ||
            !tagFormat.matches(tag) || !newer(current,tag)) return null
        val files=release.optJSONArray("assets") ?: return null
        val ready=(0 until files.length()).mapNotNull { i->
            files.optJSONObject(i)?.takeIf { it.optString("state")=="uploaded" && it.optLong("size")>0 }?.optString("name")
        }
        return if(asset in ready && "$asset.sha256" in ready) Update(tag,preview).withNotes(release.optString("body")) else null
    }

    fun select(current:String,rows:JSONArray,previews:Boolean):Update? {
        var best:Update?=null
        for(i in 0 until rows.length()) {
            val candidate=eligible(rows.optJSONObject(i) ?: continue,current,previews) ?: continue
            if(best==null || newer(best.tag,candidate.tag)) best=candidate
        }
        return best
    }

    private fun request(path:String):String {
        val connection=URL(releases+path).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout=10000
            connection.readTimeout=15000
            connection.setRequestProperty("Accept","application/vnd.github+json")
            connection.setRequestProperty("User-Agent","NexaDrive/"+BuildConfig.VERSION_NAME)
            check(connection.responseCode==200 && connection.url.protocol=="https") { "No se pudo consultar GitHub" }
            return connection.inputStream.bufferedReader().use {it.readText()}
        } finally { connection.disconnect() }
    }

    fun find(previews:Boolean):Update? {
        var pageNumber=1
        var best:Update?=null
        while(true) {
            val rows=JSONArray(request("?per_page=100&page=$pageNumber"))
            val candidate=select(BuildConfig.VERSION_NAME,rows,previews)
            if(candidate!=null && (best==null || newer(best.tag,candidate.tag))) best=candidate
            if(rows.length()<100) return best
            pageNumber++
        }
    }

    fun confirm(update:Update,current:String,previews:Boolean) {
        require(tagFormat.matches(update.tag))
        val published=JSONObject(request("/tags/"+update.tag))
        check(eligible(published,current,previews)==update) { "La publicación cambió. Vuelve a buscar." }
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
    fun prepare(app:Drive,update:ReleaseCheck.Update,progress:(Long,Long)->Unit={_,_->}):android.content.Intent {
        check(android.os.Build.SUPPORTED_ABIS.contains("arm64-v8a")) { "Esta actualización requiere ARM64." }
        val pm=app.packageManager
        val flags=android.content.pm.PackageManager.GET_SIGNATURES
        val installed=pm.getPackageInfo(app.packageName,flags)
        ReleaseCheck.confirm(update,installed.versionName.orEmpty(),app.secrets.read("preview-updates")!="no")
        val tag=update.tag
        val url=root+tag+"/"+ReleaseCheck.asset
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
            check(next.applicationInfo?.minSdkVersion?.let { it<=android.os.Build.VERSION.SDK_INT }==true)
            java.util.zip.ZipFile(temp).use { zip->
                check(listOf("libnexa.so","libtdjsonjava.so").all {zip.getEntry("lib/arm64-v8a/"+it)!=null})
            }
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
