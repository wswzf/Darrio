package app.darrio.guard

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Convert selected sharing formats to the closed, single-node transport schema. */
object ExtraProtocols {
    val types=setOf("ssr","mieru","tuic4","trusttunnel","shadowquic","sudoku","gost-relay","snell-compat")
    private val textKeys=setOf("type","server","username","password","cipher","protocol","protocolParam",
        "obfs","obfsParam","sni","transport","multiplexing","handshakeMode","congestion","udpMode",
        "method","table","serverKey","path")
    private val boolKeys=setOf("tls","ws","quic","mux")
    private val tlsTypes=setOf("tuic4","trusttunnel","shadowquic")
    fun check(n:Node, config:JSONObject) {
        demand(n.relay && n.kind in types && config.str("type")==n.kind,"不支持的协议")
        demand(n.host==config.str("server") && n.port==config.optInt("port"),"节点地址不一致")
        demand(n.config.toByteArray().size<=65536,"节点参数过长")
        for(k in config.keys()) {
            val v=config.get(k)
            val accepted=when(k){
                in textKeys -> v is String && v.length<=8192 && v.none {it.code<32 || it.code==127}
                in boolKeys -> v is Boolean
                "port","version" -> v is Int
                "alpn" -> v is JSONArray && v.length() in 1..16 && (0 until v.length()).all{
                    val part=v.get(it)
                    part is String && part.length in 1..255 && part.all{ch->ch.code in 33..126}
                }
                else->false
            }
            demand(accepted,"协议参数无效或包含外部配置")
        }
        if(n.kind!="gost-relay")demand(config.str("password").isNotBlank(),"缺少节点凭据")
        if(n.kind in tlsTypes)demand(config.str("sni").isNotBlank(),"缺少服务器名称")
        when(n.kind){
            "snell-compat" -> demand(config.optInt("version") in listOf(1,2,3,5) &&
                config.str("obfs") in setOf("","none","http","tls"),"该 Snell 配置暂不支持")
            "ssr" -> demand(listOf("protocol","obfs","cipher").all{config.str(it).isNotBlank()},"ShadowsocksR 参数不完整")
            "mieru" -> demand(config.str("transport") in setOf("TCP","UDP") && config.str("username").isNotBlank(),
                "Mieru 需要用户名和 TCP 或 UDP 传输设置")
            "trusttunnel","shadowquic" -> demand(config.str("username").isNotBlank(),"需要节点用户名")
            "sudoku" -> demand(config.str("method").lowercase() !in setOf("none","plain"),"请使用加密配置")
        }
    }
    fun ssr(raw:String,label:String):Node{
        val data=decode64(unescape(raw))
        val base=data.substringBefore('?').trimEnd('/')
        val parts=base.split(':')
        demand(parts.size>=6,"请检查 ShadowsocksR 链接")
        val host=parts.dropLast(5).joinToString(":").removeSurrounding("[","]")
        val (port,protocol,method,obfs,encoded)=parts.takeLast(5)
        val parameters=data.substringAfter('?',"").split("&").filter{it.contains('=')}.associate{
            it.substringBefore('=') to unescape(it.substringAfter('='))
        }
        fun field(k:String)=parameters[k]?.let(::decode64).orEmpty()
        val q=mapOf("protocol" to protocol,"cipher" to method,"obfs" to obfs,
            "protocol-param" to field("protoparam"), "obfs-param" to field("obfsparam"))
        return create("ssr",label.ifBlank{field("remarks")},host,port.toInt(),decode64(encoded),q)
    }
    fun create(kind:String,label:String,host:String,port:Int,auth:String,q:Map<String,String>):Node {
        checkHost(host,port)
        fun value(vararg keys:String)=keys.firstNotNullOfOrNull{q[it]?.takeIf(String::isNotBlank)}.orEmpty()
        fun yes(key:String)=value(key).lowercase() in listOf("true","1","yes")
        val user=auth.substringBefore(':',"")
        val pass=auth.substringAfter(':',"")
        val cfg=obj("type" to kind,"server" to host,"port" to port)
        if(kind in tlsTypes || kind=="gost-relay") {
            cfg.put("sni",value("sni","serverName","peer").ifBlank{host})
            val alpn=value("alpn").split(',').map(String::trim).filter(String::isNotEmpty)
            if(alpn.isNotEmpty())cfg.put("alpn",JSONArray(alpn))
        }
        if(kind in setOf("mieru","trusttunnel","shadowquic","gost-relay"))
            cfg.put("username",user).put("password",pass)
        else cfg.put("password",auth)
        when(kind) {
            "ssr" -> cfg.put("cipher",value("cipher","method")).put("protocol",value("protocol").ifBlank{"origin"})
                .put("obfs",value("obfs").ifBlank{"plain"})
                .put("protocolParam",value("protocol-param","protoparam","protocol_param"))
                .put("obfsParam",value("obfs-param","obfsparam","obfs_param"))
            "mieru" -> {
                demand(value("traffic-pattern").isEmpty(),"该 Mieru 配置包含尚未支持的流量参数")
                cfg.put("transport",value("transport","protocol").ifBlank{"TCP"}.uppercase(Locale.ROOT))
                    .put("multiplexing",value("multiplexing")).put("handshakeMode",value("handshake-mode","handshake_mode"))
            }
            "tuic4","shadowquic" -> cfg.put("congestion",value("congestion-controller","congestion_control","congestion"))
                .put("udpMode",value("udp-relay-mode","udp_relay_mode"))
            "trusttunnel" -> cfg.put("quic",yes("quic"))
            "gost-relay" -> cfg.put("tls",yes("tls") || value("security")=="tls")
                .put("ws",yes("ws") || value("type")=="ws").put("path",value("path")).put("mux",yes("mux"))
            "snell-compat" -> cfg.put("version",value("version").toInt())
                .put("obfs",value("obfs_mode","obfs")).put("obfsParam",value("obfs_host","obfs-host"))
            "sudoku" -> {
                demand(listOf("custom-table","custom-tables","httpmask","http-mask-mode","padding-rate","path-root")
                    .none{value(it).isNotBlank()},"请使用基础 Sudoku 配置")
                cfg.put("method",value("aead-method","aead_method")).put("table",value("table-type","table_type"))
                    .put("serverKey",value("server-key","server_key"))
            }
        }
        val title=label.cleanTitle().ifBlank{value("profile").cleanTitle()}.ifBlank{host.take(64)}
        return Node(title,kind,host,port,cfg.toString(),true).also{check(it,cfg)}
    }
}

