package mx.nexa

import android.graphics.Bitmap
import android.net.Uri
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject

internal object FamilyInvite {
    fun format(url:String,code:String)=Uri.Builder().scheme("nexadrive").authority("join")
        .appendQueryParameter("channel",Invite.normalize(url)).appendQueryParameter("owner",code).build().toString()
    fun parse(raw:String):Pair<String,String> {
        require(raw.length<=8192)
        val text=raw.split(Regex("\\s+")).firstOrNull {it.startsWith("nexadrive://join?")} ?: raw.trim()
        if(!text.startsWith("nexadrive:")) return Invite.normalize(text) to ""
        val uri=Uri.parse(text)
        require(uri.host=="join" && uri.scheme=="nexadrive")
        val code=requireNotNull(uri.getQueryParameter("owner"))
        require(code.matches(Regex("[A-F0-9]{4}(-[A-F0-9]{4}){4}")))
        return Invite.normalize(requireNotNull(uri.getQueryParameter("channel"))) to code
    }
    fun qr(text:String):Bitmap {
        val bits=QRCodeWriter().encode(text,BarcodeFormat.QR_CODE,640,640)
        val pixels=IntArray(640*640){if(bits[it%640,it/640]) android.graphics.Color.BLACK else android.graphics.Color.WHITE}
        return Bitmap.createBitmap(pixels,640,640,Bitmap.Config.ARGB_8888)
    }
    fun decode(app:Drive,uri:Uri):String {
        val opts=android.graphics.BitmapFactory.Options().apply {inJustDecodeBounds=true}
        app.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it,null,opts) }
        require(opts.outWidth in 1..16000 && opts.outHeight in 1..16000)
        opts.inJustDecodeBounds=false
        opts.inSampleSize=maxOf(1,maxOf(opts.outWidth,opts.outHeight)/1280)
        val bmp=requireNotNull(app.contentResolver.openInputStream(uri)?.use {android.graphics.BitmapFactory.decodeStream(it,null,opts)})
        val pixels=IntArray(bmp.width*bmp.height)
        bmp.getPixels(pixels,0,bmp.width,0,0,bmp.width,bmp.height)
        return MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bmp.width,bmp.height,pixels)))).text
    }
}

internal fun FamilyLibrary.exportIdentity(uri:Uri,code:String) {
    val v=view.value
    require(v.owner && v.account==account && v.ready)
    val c=JSONObject(requireNotNull(store.read("family-v1-$account")))
    val data=json("chat" to v.chat,"identity" to c.getJSONObject("identity"),"root" to c.getString("root"),"version" to c.getLong("version"))
    val bytes=FamilyKeys.cipher(code.bytes(),data.toString().toByteArray(),"NF1/recovery/$account")
    requireNotNull(app.contentResolver.openOutputStream(uri,"wt")).use {it.write(bytes)}
}
internal suspend fun FamilyLibrary.importIdentity(uri:Uri,code:String) {
    require(!exists())
    val user=account
    val buffer=ByteArray(65536)
    var count=0
    requireNotNull(app.contentResolver.openInputStream(uri)).use {
        while(count<buffer.size) {
            val n=it.read(buffer,count,buffer.size-count)
            if(n<0) break
            count+=n
        }
    }
    require(count in 29 until buffer.size)
    val c=JSONObject(FamilyKeys.cipher(code.trim().bytes(),buffer.copyOf(count),"NF1/recovery/$user",true).decodeToString())
    val identity=c.getJSONObject("identity")
    require(identity.device().user()==user && identity.device().signer()==c.getString("root"))
    require(FamilyChannel(app,user,c.getLong("chat")).rights().first)
    store.put("family-v1-$user",c.toString())
    try {sync(true)} catch(e:Exception) {store.remove("family-v1-$user");clear();throw e}
}
