package mx.nexa

import org.json.*

internal const val FAMILY_SNAPSHOT="NF1/catalog"

// Preserve the original signatures and ciphertext. Never snapshot device secrets.
internal object FamilySnapshots {
    fun encode(ledger:FamilyLedger,rows:List<Record>):ByteArray {
        require(ledger.owner && rows.isNotEmpty())
        val records=JSONArray()
        for(row in rows) {
            require(row.tag==EVENT || row.tag==ROSTER)
            records.put(json("id" to row.id,"tag" to row.tag,"bytes" to row.bytes.b64()))
        }
        return FamilyKeys.sign(ledger.identity,json("scope" to ledger.scope,"kind" to FAMILY_SNAPSHOT,
            "rows" to records)).toString().toByteArray()
    }
    fun decode(ledger:FamilyLedger,bytes:ByteArray,before:Long):List<Record> {
        require(bytes.size<=1800000)
        val body=FamilyKeys.verify(JSONObject(bytes.decodeToString()),ledger.root)
        require(body.getString("scope")==ledger.scope && body.getString("kind")==FAMILY_SNAPSHOT)
        return body.getJSONArray("rows").objects().map {
            val tag=it.getString("tag")
            val id=it.getLong("id")
            require((tag==ROSTER || tag==EVENT) && id in 1 until before)
            Record(id,tag,it.getString("bytes").bytes())
        }
    }
}
