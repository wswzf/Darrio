package app.darrio.guard

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

/** Offline, signed test vectors. They have their own unrelated certificate, no signing secrets. */
class UpdatesTest {
    private val vectors = JSONObject(javaClass.getResourceAsStream("/signed-samples.json")!!.bufferedReader().use{it.readText()})
    private val certificate = Base64.getDecoder().decode(vectors.getString("cert"))
    private val directory = "https://download.example.test:8443/android/files/"
    private fun check(key:String="ok", location:String=directory+"release.json", abis:List<String> = listOf("arm64-v8a","armeabi-v7a")) =
        Updates.parse(vectors.getJSONObject(key).toString().toByteArray(),certificate,location,abis)
    @Test fun prefersMatchingArchitecture(){
        val version=check()
        assertEquals(20001,version.code)
        assertEquals("2.0.1",version.name)
        assertEquals("arm64-v8a",version.abi)
        assertEquals(43001122L,version.size)
        assertEquals(directory+"Darrio-2.0.1-arm64-v8a.apk",version.url)
        assertEquals("a".repeat(64),version.hash)
    }
    @Test fun usesUniversalAsLastChoice(){
        assertEquals("universal",check(abis=listOf("x86_64","x86")).abi)
        assertThrows(UserIssue::class.java){check("unavailable",abis=listOf("x86"))}
    }
    @Test fun refusesTamperedContent(){
        val item=vectors.getJSONObject("ok")
        item.put("payload",vectors.getJSONObject("wrong").getString("payload"))
        val err=assertThrows(UserIssue::class.java){check()}
        assertTrue(err.reason.contains("签名"))
    }
    @Test fun refusesTamperedSignature(){
        vectors.getJSONObject("ok").put("signature",vectors.getJSONObject("wrong").getString("signature"))
        assertThrows(UserIssue::class.java){check()}
    }
    @Test fun rejectsUnsafeOriginsAndPaths(){
        for(url in listOf("http://example.org/release.json",directory+"other.json",directory+"release.json?key=abc",
            directory+"release.json#path","https://user:pass@host.test/release.json")){
            assertThrows(UserIssue::class.java){check(location=url)}
        }
    }
    @Test fun rejectsInvalidSignedReleases(){
        for(key in listOf("duplicate","wrong","escape","broken","badcode")){
            assertThrows(key,UserIssue::class.java){check(key)}
        }
    }
}

