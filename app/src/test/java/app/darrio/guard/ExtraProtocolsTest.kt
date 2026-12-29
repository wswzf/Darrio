package app.darrio.guard

import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ExtraProtocolsTest {
    private fun b64(s:String)=Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray())
    private fun reject(f:()->Unit){assertTrue(runCatching(f).isFailure)}
    @Test fun ssrEncoding(){
        val n=Importer.link("ssr://"+b64("node.example:8388:origin:aes-256-cfb:plain:"+b64("p:+/字")+
            "/?obfsparam="+b64("obfs.example")+"&protoparam="+b64("test")+"&remarks="+b64("备用网络")))
        CoreSpec.validate(n)
        assertEquals("ssr",n.kind)
        assertEquals("备用网络",n.title)
        assertEquals("p:+/字",JSONObject(n.config).getString("password"))
        assertEquals("test",JSONObject(n.config).getString("protocolParam"))
        assertFalse(n.toString().contains("p:+"))
    }
    @Test fun extraUri(){
        val examples=listOf("tuic://abcdef@node.example:4048?sni=node.test&alpn=h3" to "tuic4",
            "mierus://sample:pass@node.example?port=1190&protocol=UDP&profile=test" to "mieru",
            "trusttunnel://sample:pass@node.example:443?quic=true" to "trusttunnel",
            "sq://sample:pass@node.example:441" to "shadowquic",
            "sudoku://key@node.example:2233" to "sudoku",
            "gost-relay://sample:pass@node.example:9443?tls=true" to "gost-relay",
            "snell://pass@node.example:443?version=3" to "snell-compat")
        for((url,type) in examples){
            val n=Importer.link(url)
            CoreSpec.validate(n)
            assertEquals(type,n.kind)
            assertTrue(n.relay)
            val wrapped=JSONObject(CoreSpec.relay(n,LocalAccess()))
            assertEquals(type,wrapped.getJSONObject("node").str("type"))
            assertEquals(n.id,Node.read(n.json()).id)
        }
    }
    @Test fun providerYamlSeparateFromRules(){
        val list=Importer.parse("""
            proxies:
              - { name: 第一, type: mieru, transport: TCP, port: 1234, server: m.test, username: sample, password: pass }
              - { name: 第二, type: tuic, port: 443, server: t.test, token: demo, sni: t.test, alpn: [h3] }
              - { name: 第三, type: ssr, port: 8080, server: a.test, cipher: aes-256-cfb, password: secret, protocol: origin, obfs: plain }
              - { name: 第四, type: snell, server: b.test, port: 2443, psk: secret, version: 3, obfs-opts: { mode: tls, host: t.test } }
            rules:
              - MATCH,DIRECT
        """.trimIndent())
        assertEquals(0,list.skipped)
        assertEquals(listOf("mieru","tuic4","ssr","snell-compat"),list.nodes.map{it.kind})
        list.nodes.forEach{
            assertFalse(it.config.contains("DIRECT"))
            CoreSpec.validate(it)
        }
    }
    @Test fun fixedSchema(){
        val n=Importer.link("mierus://u:pw@host.example?protocol=TCP&port=8443")
        for(k in listOf("inbounds","proxy","dialer","skip-cert-verify","controller","interface","file","Port","listen")){
            reject{CoreSpec.validate(n.copy(config=JSONObject(n.config).put(k,"x").toString()))}
        }
        reject{CoreSpec.validate(n.copy(host="other.example"))}
        reject{CoreSpec.validate(n.copy(kind="direct"))}
        reject{Importer.link("mierus://u:pw@host.example?port=1234&port=2345&protocol=UDP")}
        reject{Importer.link("trusttunnel://user:pass@node.example?insecure=true")}
        reject{Importer.link("ssr://invalid")}
    }
    @Test fun orderingAndBackup(){
        val urls=listOf("snell://pw@host.example:2433?version=1","tuic4://token@node.example:443",
            "snell://pw@host.example:2433?version=2","snell://pw@host.example:2433?version=5")
        val vault=VaultData().merge(urls.map(Importer::link))
        assertEquals(4,vault.nodes.size)
        val bytes=Backup.encode(vault,"sample-password".toCharArray())
        assertEquals(vault,Backup.decode(bytes,"sample-password".toCharArray()))
    }
}

