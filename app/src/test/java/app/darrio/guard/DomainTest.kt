package app.darrio.guard

import java.util.Base64
import org.junit.Assert.*
import org.junit.Test
import org.json.*
import java.io.File
import kotlin.random.Random

class DomainTest {
    private val raw=File("src/main/assets/routing-v2.json").readBytes()
    private val s="socks5://account:password@example.net:1234#local"
    private val v="vless://1b3367f1-98d0-4f17-a993-8750b962fa31@example.net:443?security=tls&type=ws&host=host.net&path=%2Fpath#node"
    private fun parse(t:String)=Importer.parse(t).nodes.first()
    private fun encoded(x:String)=Base64.getEncoder().encodeToString(x.toByteArray())
    private fun rejects(f:()->Unit){assertTrue(runCatching(f).isFailure)}
    @Test fun rawRules(){
        assertEquals(1486,raw.size)
        assertEquals(RULE_HASH,raw.sha256())
        val rules=JSONArray(String(raw)).objects()
        assertEquals(8,rules.size)
        assertEquals(31,rules[1].getJSONArray("domain").length())
        assertEquals(listOf("block","proxy","proxy","block","direct","direct","direct","proxy"),rules.map{it.str("outboundTag")})
        assertTrue(rules.all{it.getBoolean("enabled")})
        assertEquals("0-65535",rules.last().getString("port"))
        assertTrue(Importer.parse(String(raw)).originalRules)
    }
    @Test fun neverRewrites(){
        val n=parse(s)
        val config=CoreSpec.xray(raw,n,LocalAccess())
        assertTrue(config.contains(String(raw)))
        assertEquals(8,JSONObject(config).getJSONObject("routing").getJSONArray("rules").length())
        assertEquals(listOf("proxy","direct","block"),JSONObject(config).getJSONArray("outbounds").objects().map{it.str("tag")})
        rejects{CoreSpec.xray(raw+10,n,LocalAccess())}
        val other=parse("tuic://user:password@example.net:443")
        assertTrue(CoreSpec.xray(raw,other,LocalAccess(),LocalAccess()).contains(String(raw)))
        rejects{CoreSpec.xray(raw,other,LocalAccess())}
    }
    @Test fun upgradeTransportPreservesRouteAndHost(){
        val node=parse(v.replace("type=ws","type=httpupgrade"))
        assertTrue(node.relay)
        val active=JSONObject(CoreSpec.relay(node,LocalAccess())).getJSONArray("outbounds").getJSONObject(0)
        val tr=active.getJSONObject("transport")
        assertEquals("httpupgrade",tr.str("type"))
        assertEquals("/path",tr.str("path"))
        assertEquals("host.net",tr.str("host"))
        assertTrue(active.getJSONObject("tls").getBoolean("enabled"))
        assertTrue(CoreSpec.xray(raw,node,LocalAccess(),LocalAccess()).contains(String(raw)))
        val tg=parse("trojan://sample@server.example?type=http-upgrade&fp=chrome&host=alt.example")
        val tls=JSONObject(tg.config).getJSONArray("outbounds").getJSONObject(0).getJSONObject("tls")
        assertEquals("chrome",tls.getJSONObject("utls").str("fingerprint"))
    }
    @Test fun upgradeFieldsFromObjectsAndOldVmess(){
        val upgrade=obj("type" to "vmess","server" to "test.example","server_port" to 443,"uuid" to "44952ff8-61a1-42a9-8575-29bfdb658227",
            "transport" to obj("type" to "httpupgrade","host" to "header.example","path" to "/data"),
            "security" to "aes-128-gcm","tls" to obj("enabled" to true,"server_name" to "site.example"))
        val node=parse(upgrade.toString())
        val out=JSONObject(node.config).getJSONArray("outbounds").getJSONObject(0)
        assertEquals("header.example",out.getJSONObject("transport").str("host"))
        assertEquals("aes-128-gcm",out.str("security"))
        assertEquals("site.example",out.getJSONObject("tls").str("server_name"))
        rejects{parse(upgrade.put("alter_id",1).toString())}
        rejects{parse("vmess://user@test.example:443?type=h2&aid=2")}
        rejects{parse("vmess://user@test.example:443?type=httpupgrade&alterId=4")}
    }
    @Test fun relayRestricted(){
        val relay=parse("hy2://pass@a.example:443")
        val spec=JSONObject(CoreSpec.relay(relay,LocalAccess()))
        val bind=spec.getJSONArray("inbounds").getJSONObject(0)
        assertEquals("127.0.0.1",bind.str("listen"))
        assertFalse(bind.getJSONArray("users").getJSONObject(0).str("password").isBlank())
        assertEquals("remote",spec.getJSONObject("route").str("final"))
        rejects{ CoreSpec.validate(relay.copy(config=relay.config.replace("hysteria2","direct"))) }
    }
    @Test fun subscriptionEncoding(){
        val r=Importer.parse(encoded("$s\n$v\n$s\nbad data"))
        assertEquals(2,r.nodes.size);assertEquals(1,r.skipped)
        assertEquals("account",JSONObject(r.nodes[0].config).getJSONObject("settings").str("user"))
        assertTrue(r.nodes[1].config.contains("host.net"))
        assertEquals("local",r.nodes.first().title)
    }
    @Test fun parsesSsAndVmess(){
        val ss="ss://"+encoded("aes-128-gcm:pass+w:@rd")+"@example.net:1122#%E4%B8%80"
        val n=parse(ss)
        assertEquals("一",n.title)
        assertEquals("pass+w:@rd",JSONObject(n.config).getJSONObject("settings").str("password"))
        val vm=encoded(obj("add" to "test.example","port" to "8844","id" to "uuid","net" to "grpc","ps" to "name","tls" to "tls").toString())
        assertEquals("grpc",JSONObject(parse("vmess://$vm").config).getJSONObject("streamSettings").str("network"))
    }
    @Test fun yaml(){
        val config="proxies:\n  - {name: 东, type: socks5, server: test.example, port: 1080}\n  - {name: 西, type: trojan, server: a.example, password: test, port: 443}\nrules:\n  - MATCH,DIRECT"
        val list=Importer.parse(config)
        assertEquals(2,list.nodes.size)
        list.nodes.forEach{assertFalse(it.config.contains("MATCH"));CoreSpec.validate(it)}
        rejects{Importer.parse("proxies: [ !!java.io.File [file] ]")}
    }
    @Test fun nested(){
        val data=obj("routing" to obj("rules" to arr("TRY_OVERRIDE")),"inbounds" to arr("malicious"),
            "outbounds" to arr(obj("protocol" to "socks","settings" to obj("servers" to arr(obj("address" to "127.0.0.1","port" to 1080)))),
                obj("protocol" to "freedom","settings" to obj())))
        val r=Importer.parse(data.toString())
        assertEquals(1,r.nodes.size)
        assertFalse(r.nodes[0].config.contains("TRY_OVERRIDE"))
        assertFalse(r.nodes[0].config.contains("inbounds"))
        CoreSpec.validate(r.nodes[0])
    }
    @Test fun wireguard(){
        val key=encoded("a".repeat(32))
        val n=parse("[Interface]\nPrivateKey=$key\nAddress=10.2.3.4/32,fd33::2/128\n[Peer]\nPublicKey=$key\nEndpoint=[2001:db8::1]:4567\nAllowedIPs=0.0.0.0/0, ::/0")
        assertEquals("[2001:db8::1]:4567",n.endpoint);CoreSpec.validate(n)
    }
    @Test fun rejectInvalid(){
        for(x in listOf("not a link","http://example.org/sub","file:///bad","socks5://foo:-9","http://foo:90000",
            "unknown://a@foo:123","vless://a@foo:123?security=tls&allowInsecure=1","[]","{\"routing\":{\"rules\":[]}}"))rejects{Importer.parse(x)}
        rejects { CoreSpec.validate(parse(s).copy(config=obj("inbounds" to arr(obj())).toString())) }
        rejects { checkHttps("http://example.test") }
    }
    @Test fun lockAndRefresh(){
        val first=parse(s).copy(pinned="203.0.113.10")
        val other=parse(v)
        val feed=Feed("id","A","https://feed.example",12)
        val v1=VaultData().merge(listOf(first),feed)
        val newer=v1.merge(listOf(other),feed.copy(time=33))
        assertEquals(first.id,newer.selected)
        assertEquals(2,newer.nodes.size)
        assertEquals("203.0.113.10",newer.current!!.pinned)
        val restored=VaultData.parse(newer.json())
        assertEquals(newer,restored)
        assertEquals(1,newer.feeds.size)
    }
    @Test fun fixedVersusDynamic(){
        val n=parse(s)
        val fixed=Protection.applyPin(n,"203.0.113.1")
        assertNotNull(Protection.ipProblem(fixed,"203.0.113.2",null))
        assertNull(Protection.ipProblem(fixed.copy(fixed=false),"203.0.113.2",null))
        assertNotNull(Protection.ipProblem(n,"1.1.1.1","1.1.1.1"))
        assertEquals("",Protection.applyPin(n.copy(fixed=false),"1.1.1.1").pinned)
        rejects{Protection.applyPin(fixed,"203.0.113.2")}
    }
    @Test fun failClosed(){
        for(a in Pending.entries) for(s in listOf(null,false))assertFalse(Protection.canFinish(a,s,false))
        assertFalse(Protection.canFinish(Pending.STOP,true,true))
        assertTrue(Protection.canFinish(Pending.SWITCH,true,true))
        assertTrue(Protection.canFinish(Pending.STOP,true,false))
    }
    @Test fun backupRoundTrip(){
        val v=VaultData().merge(listOf(parse(s),parse("hy2://hello@host.test:443")))
        val bytes=Backup.encode(v,"correct-pass".toCharArray())
        assertFalse(String(bytes).contains("account"))
        assertEquals(v,Backup.decode(bytes,"correct-pass".toCharArray()))
        rejects{Backup.decode(bytes,"wrong-password".toCharArray())}
        bytes[40]=(bytes[40].toInt() xor 1).toByte()
        rejects{Backup.decode(bytes,"correct-pass".toCharArray())}
    }
    @Test fun validAddresses(){
        assertEquals("10.10.0.1",numericIp("10.10.0.1"))
        assertNotNull(numericIp("2001:db8::1"))
        assertNull(numericIp("1.1.1.300"))
        assertNull(numericIp("example.com"))
        assertNull(numericIp("localhost"))
    }
    @Test fun dnsParsing(){
        val a=ByteArray(40)
        a[0]=0x45;a[3]=40;a[9]=17;a[19]=1;a[23]=53;a[25]=20
        assertTrue(DnsFrame.accepts(a,40,byteArrayOf(0,0,0,1)))
        val reply=DnsFrame.reply(a,ByteArray(14))
        assertEquals(42,reply.size)
        assertEquals(53,reply[21].toInt())
        assertEquals(1,reply[15].toInt())
        assertFalse(DnsFrame.accepts(a,39,byteArrayOf(0,0,0,1)))
        assertFalse(DnsFrame.accepts(a,40,byteArrayOf(1,1,1,1)))
    }
    @Test fun parseStress(){
        val random=Random(4)
        repeat(300){
            val str=(0..random.nextInt(1,220)).map{random.nextInt(32,127).toChar()}.joinToString("")
            runCatching{Importer.parse(str)}.getOrNull()?.nodes?.forEach(CoreSpec::validate)
        }
    }
}

