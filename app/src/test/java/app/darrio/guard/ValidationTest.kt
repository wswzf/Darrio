package app.darrio.guard

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ValidationTest {
    @Test fun translatedArmOnIntelIsRejectedBeforeLoadingCore(){
        assertNotNull(NativeAbi.issueFor("x86_64","aarch64","/data/app/example/lib/arm64"))
        assertNotNull(NativeAbi.issueFor("arm64-v8a","i686","/app/lib/arm/"))
        assertNull(NativeAbi.issueFor("arm64-v8a","aarch64","/app/lib/arm64"))
        assertNull(NativeAbi.issueFor("arm64-v8a","armv8l","/app/lib/arm"))
        assertNull(NativeAbi.issueFor("x86_64","x86_64","/app/lib/x86_64"))
        assertNull(NativeAbi.issueFor("x86_64","i686","/app/lib/x86"))
    }
    private fun reject(f:()->Unit){assertTrue(runCatching(f).isFailure)}
    private val n=Importer.link("http://u:pw@node.test:8080#saved")
    @Test fun fieldsAreScoped(){
        val j=JSONObject(n.config)
        val invalid=listOf("route","routing","inbounds","api","outbounds","custom","streamsettings","proxySettings")
        invalid.forEach{field->reject {CoreSpec.validate(n.copy(config=j.put(field,"other").toString()))}; j.remove(field)}
        j.getJSONObject("streamSettings").put("tlsSettings",obj("allowInsecure" to true))
        reject{CoreSpec.validate(n.copy(config=j.toString()))}
        reject{CoreSpec.validate(n.copy(kind="https"))}
        reject{CoreSpec.validate(n.copy(host="changed.test"))}
        reject{CoreSpec.validate(n.copy(title="Invalid\nname"))}
        reject{CoreSpec.validate(n.copy(pinned="invalid"))}
        CoreSpec.validate(n)
    }
    @Test fun doNotAllowHandlers(){
        val actual=Importer.link("hy2://password@node.example:443")
        val normal=JSONObject(actual.config)
        val server=normal.getJSONArray("outbounds").getJSONObject(0)
        for(k in listOf("dialer","detour","private_key_path","control","route","external_controller")){
            server.put(k,"other")
            reject{CoreSpec.validate(actual.copy(config=normal.toString()))}
            server.remove(k)
        }
        server.getJSONObject("tls").put("insecure",true)
        reject{CoreSpec.validate(actual.copy(config=normal.toString()))}
    }
    @Test fun socksAndPasswords(){
        val n=Importer.link("socks5://user:p%2Fass%40word%3A%2B@[2001:db8::1]:1080")
        CoreSpec.validate(n)
        assertEquals("p/ass@word:+",JSONObject(n.config).getJSONObject("settings").str("pass"))
        reject{Importer.link("socks5://[000:::2]:1080")}
        reject{Importer.link("socks5://a:0")}
    }
    @Test fun otherFormats(){
        val input=listOf(
            "naive+https://user:pass@host.example:8443",
            "naive+quic://user:key@host.example",
            "snell://userpass@host.example:8443?version=4",
            "snell://0123456789ab@host.example:8443?version=6",
            "openconnect://user:pass@host.example:443",
            "vless://test@host.example:8080?headerType=http&host=host.example",
            "ss://aes-128-gcm:password@host.example:1234?plugin=obfs-local%3Bobfs%3Dhttp"
        )
        val r=Importer.parse(input.joinToString("\n"))
        assertEquals(input.size,r.nodes.size)
        r.nodes.forEach(CoreSpec::validate)
        reject{Importer.link("snell://short@node.example:258?version=6")}
        reject{Importer.link("ssh://user:pass@node.example:22")}
        reject{Importer.link("ss://aes-128-gcm:pass@node.example:243?plugin=external")}
        reject{Importer.link("naive://x@node.example:443?insecure=true")}
    }
    @Test fun naiveModesAndPersistedConfig(){
        val access=LocalAccess()
        val n=Importer.link("naive+quic://user:key@host.example:8443?sni=site.example")
        val before=n.config
        val stored=JSONObject(before).getJSONArray("outbounds").getJSONObject(0)
        assertTrue(stored.getBoolean("quic"))
        val current=JSONObject(CoreSpec.relay(n,access)).getJSONObject("node")
        assertEquals(setOf("type","server","port","username","password","sni","quic"),current.keys().asSequence().toSet())
        assertTrue(current.getBoolean("quic"))
        assertEquals("site.example",current.getString("sni"))
        assertEquals("user",current.getString("username"))
        assertEquals("key",current.getString("password"))
        assertEquals(8443,current.getInt("port"))
        assertEquals(before,n.config)
        val fromYaml=Importer.parse("proxies:\n  - { name: demo, type: naive, server: host.example, port: 8443, username: user, password: key, protocol: quic, sni: site.example }").nodes.single()
        assertEquals(n.id,fromYaml.id)
        val https=Importer.link("naive+https://user:key@host.example")
        assertFalse(JSONObject(CoreSpec.relay(https,access)).getJSONObject("node").getBoolean("quic"))
        reject{Importer.link("naive+quic://user:key@host.example?protocol=https")}
        reject{Importer.link("naive://user:key@host.example?protocol=http")}
        reject{Importer.link("naive+https://user:key@host.example?quic=1")}
    }
    @Test fun naiveRejectsImportedTrustOverrides(){
        val n=Importer.link("naive+https://user:key@127.0.0.1:443")
        fun altered(edit:(JSONObject)->Unit):Node{
            val copy=JSONObject(n.config)
            edit(copy.getJSONArray("outbounds").getJSONObject(0))
            return n.copy(config=copy.toString())
        }
        reject {CoreSpec.relay(altered{it.put("trustAnchor","bad")},LocalAccess())}
        reject {CoreSpec.relay(altered{it.getJSONObject("tls").put("certificate",arr("bad"))},LocalAccess())}
        reject {CoreSpec.relay(altered{it.put("quic","false")},LocalAccess())}
        reject {CoreSpec.relay(altered{it.put("password","")},LocalAccess())}
    }
    @Test fun safeOvpn(){
        val profile="client\nproto udp\nremote vpn.example 1194\nauth-user-pass\n<ca>\n-----BEGIN CERTIFICATE-----\nfixture\n-----END CERTIFICATE-----\n</ca>"
        assertTrue(Tunnels.needsLogin(profile))
        val n=Tunnels.openVpn(profile+"\nroute 10.0.0.0 255.0.0.0\ndhcp-option DNS 9.9.9.9","test","secret")
        CoreSpec.validate(n)
        val cfg=CoreSpec.relay(n,LocalAccess())
        assertFalse(cfg.contains("9.9.9.9"))
        assertFalse(cfg.contains("10.0.0.0"))
        assertFalse(JSONObject(cfg).getJSONArray("endpoints").getJSONObject(0).getBoolean("system"))
        reject {Tunnels.openVpn(profile,"","")}
        for(invalid in listOf("up command","plugin custom","remote other.test 8888","tls-verify file","key file","remote-cert-tls client"))
            reject {Tunnels.openVpn(profile+"\n"+invalid,"a","b")}
    }
    @Test fun wireguardKeyAndRoutes(){
        val key="/".repeat(42)+"8="
        val node=Importer.link("wg://$key@vpn.test:546?publickey=$key&address=10.6.2.9/32&reserved=0,1,255")
        CoreSpec.validate(node)
        val cfg=JSONObject(CoreSpec.relay(node,LocalAccess()))
        val ep=cfg.getJSONArray("endpoints").getJSONObject(0)
        assertEquals(key,ep.getString("private_key"))
        val peer=ep.getJSONArray("peers").getJSONObject(0)
        assertEquals(2,peer.getJSONArray("allowed_ips").length())
        assertEquals(255,peer.getJSONArray("reserved").getInt(2))
        assertEquals(node.id,Importer.parse(cfg.toString()).nodes.single().id)
        reject{Importer.link("wg://$key@vpn.test:546?publickey=$key&address=10.1.0.1/32&reserved=200,1,400")}
    }
    @Test fun detectRate(){
        val window=ProbeWindow()
        assertEquals(0,window.record(true))
        assertEquals(50,window.record(false))
        assertEquals(33,window.record(true))
        repeat(7){window.record(true)}
        assertEquals(10,window.record(true))
        assertEquals(0,window.record(true))
        assertEquals(10,window.size)
    }
}
