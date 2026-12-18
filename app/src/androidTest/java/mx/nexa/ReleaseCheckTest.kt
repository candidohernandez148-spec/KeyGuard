package mx.nexa

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class ReleaseCheckTest {
    private fun publication(tag:String,preview:Boolean=false,draft:Boolean=false,checksum:Boolean=true):org.json.JSONObject {
        fun file(name:String)=json("name" to name,"state" to "uploaded","size" to 4096L)
        val files=JSONArray().put(file("NexaDrive-arm64.apk"))
        if(checksum) files.put(file("NexaDrive-arm64.apk.sha256"))
        return json("tag_name" to tag,"prerelease" to preview,"draft" to draft,"assets" to files)
    }
    @Test fun stableAndPreviewUseNumericVersionsIndependentOfOrder() {
        val rows=JSONArray().put(publication("v1.9.0")).put(publication("v1.10.0",preview=true))
            .put(publication("v1.2.0")).put(publication("v2.0.0",draft=true))
        assertEquals(ReleaseCheck.Update("v1.10.0",true),ReleaseCheck.select("1.1.0",rows,true))
        assertEquals(ReleaseCheck.Update("v1.9.0",false),ReleaseCheck.select("1.1.0",rows,false))
        assertNull(ReleaseCheck.select("1.10.0",rows,true))
        rows.put(publication("v1.11.0"))
        assertEquals(ReleaseCheck.Update("v1.11.0",false),ReleaseCheck.select("1.1.0",rows,true))
    }
    @Test fun skipInvalidAndIncompleteAssets() {
        val row=publication("v2.0.0")
        row.getJSONArray("assets").getJSONObject(0).put("state","starter")
        val rows=JSONArray().put(row).put(publication("v3.0.0",checksum=false))
            .put(publication("v4.0.0/../other")).put(publication("v1.1.0",preview=true))
        assertNull(ReleaseCheck.select("1.0.2",rows,false))
        assertEquals(ReleaseCheck.Update("v1.1.0",true),ReleaseCheck.select("1.0.2",rows,true))
        assertNull(ReleaseCheck.select("1.1.1",rows,true))
    }
}
