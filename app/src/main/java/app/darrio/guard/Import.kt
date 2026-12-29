package app.darrio.guard

import java.net.URLDecoder
import java.util.Base64
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor

data class ImportResult(val nodes:List<Node>, val skipped:Int=0, val reason:String="", val originalRules:Boolean=false)
internal fun unescape(v:String)=URLDecoder.decode(v.replace("+","%2B"),"UTF-8")
internal fun decode64(v:String):String {
    val raw=v.filterNot {it.isWhitespace()}.replace('-','+').replace('_','/')
    return String(Base64.getDecoder().decode(raw), Charsets.UTF_8)
}
private fun String.getFirst(vararg keys:String):String = keys.firstOrNull {it.isNotBlank()} ?: this
private fun JSONObject.port(name:String="port"):Int=optInt(name,0)
internal fun JSONObject.pick(vararg keys:String)=obj().also { dest-> for(k in keys) if(!isNull(k)) dest.put(k,get(k)) }
internal fun checkHost(host:String,port:Int) {
    demand(host.isNotBlank() && host.length<=253 && host.none { it.isWhitespace() || it in "#/@?\\%[]" || it.code<33 },
        "节点地址无效")
    demand(port in 1..65535,"端口应为 1 到 65535")
    if (host.contains(':')) demand(numericIp(host)!=null,"IPv6 地址格式不正确")
}
private fun splitHostPort(value:String,def:Int=0):Pair<String,Int> {
    val clean = value.trim().trimEnd('/')
    val cut=clean.lastIndexOf(':')
    val hasPort=cut>clean.lastIndexOf(']') && cut>=0
    val host=(if(hasPort) clean.take(cut) else clean).removeSurrounding("[","]")
    val port=if(hasPort) clean.substring(cut+1).toIntOrNull() ?: 0 else def
    checkHost(host,port)
    return host to port
}

object Importer {
    fun parse(input:String):ImportResult {
        demand(input.length<=MAX_IMPORT,"导入文件超过 4 MB")
        val text=input.trim().trimStart('\uFEFF').trim()
        demand(text.isNotBlank(),"请粘贴节点链接或选择配置文件")
        if (text.toByteArray().sha256()==RULE_HASH) return ImportResult(emptyList(), originalRules=true)
        val rows=mutableListOf<Node>()
        var bad=0
        var why=""
        fun attempt(f:()->Node) {
            demand(rows.size+bad<2048,"单次最多解析 2048 条记录")
            try { rows.add(f()) } catch (e:Exception) {
                bad++
                if (why.isEmpty()) why=(e as? UserIssue)?.reason ?: "部分节点的格式不完整"
            }
        }
        try {
            when {
                text.startsWith("[Interface]",true) -> attempt { wireguardIni(text) }
                Tunnels.looksLike(text) -> attempt { Tunnels.openVpn(text) }
                text.startsWith('{') || text.startsWith('[') -> {
                    val list=if(text.startsWith('[')) JSONArray(text) else arr(JSONObject(text))
                    for (i in 0 until list.length()) {
                        val item=list.optJSONObject(i)
                        if(item==null) { attempt { link(list.getString(i)) }; continue }
                        if(item.has("outboundTag") || item.has("routing") && !item.has("outbounds"))
                            issue("分流规则已随应用内置，请导入代理节点")
                        val nested=item.optJSONArray("outbounds") ?: item.optJSONArray("proxies")
                        item.optJSONArray("endpoints")?.let{eps->
                            for(k in 0 until eps.length()) attempt{ fromJson(eps.getJSONObject(k)) }
                            if(nested==null)continue
                        }
                        if(nested==null) attempt{ fromJson(item) }
                        else for(j in 0 until nested.length()) attempt{ fromJson(nested.getJSONObject(j)) }
                    }
                }
                Regex("(?m)^\\s*['\"]?proxies['\"]?\\s*:").containsMatchIn(text) -> {
                    val opt=LoaderOptions().apply {
                        isAllowDuplicateKeys=false; maxAliasesForCollections=0; nestingDepthLimit=24
                        codePointLimit=MAX_IMPORT; allowRecursiveKeys=false
                    }
                    val root=Yaml(SafeConstructor(opt)).load<Any>(text) as? Map<*,*> ?: issue("配置文件不是节点列表")
                    val list=root["proxies"] as? List<*> ?: issue("没有找到代理节点")
                    list.forEach { entry->attempt { fromJson(JSONObject(entry as Map<*,*>)) } }
                }
                else -> {
                    val clear=if(!text.contains("://") && !text.contains(':')) decode64(text).trim() else text
                    demand(clear.length<=MAX_IMPORT,"解码后文件过大")
                    clear.lineSequence().map(String::trim).filter { it.isNotEmpty() && !it.startsWith('#') }.forEach {
                        line -> attempt {link(line)}
                    }
                }
            }
        } catch(e:UserIssue){ throw e }
        catch(_:StackOverflowError){issue("配置嵌套层数过多")}
        catch(_:Exception){issue("无法解析配置，请检查链接、文件格式或订阅内容")}
        if(rows.isEmpty()) issue(why.ifBlank { "未识别到支持的节点" })
        return ImportResult(rows.distinctBy { it.id },bad,why)
    }

    fun link(input:String):Node {
        demand(input.length<=65536, "单条节点过长")
        demand(input.contains("://"),"请提供包含协议名的链接")
        val kind=input.substringBefore("://").lowercase(Locale.ROOT)
        var rest=input.substringAfter("://")
        val label=unescape(rest.substringAfter('#',"")).cleanTitle()
        rest=rest.substringBefore('#')
        if(kind=="ssr" && !rest.contains('@')) return ExtraProtocols.ssr(rest,label)
        if(kind=="vmess" && !rest.contains('@')) {
            val data=JSONObject(decode64(rest.substringBefore('?')))
            val net=data.str("net","tcp")
            val q=mapOf("security" to data.str("tls","none"),"sni" to data.str("sni"),"type" to net,
                "host" to data.str("host"),"path" to data.str("path"),"alpn" to data.str("alpn"),
                "serviceName" to data.str("path"),"fp" to data.str("fp"),"scy" to data.str("scy","auto"),
                "headerType" to data.str("type"),"aid" to data.str("aid"))
            return make(kind,label.ifBlank { data.str("ps") },data.str("add"),data.port(),data.str("id"),q)
        }
        val pairs=rest.substringAfter('?',"").split('&').filter {it.contains('=')}
        if(kind in setOf("mierus","mieru")) demand(pairs.count{it.startsWith("port=")}<=1 && pairs.count{it.startsWith("protocol=")}<=1,
            "Mieru 请使用单端口配置，多个端口可分别导入")
        val q=pairs.associate {
            unescape(it.substringBefore('=')) to unescape(it.substringAfter('='))
        }
        var body=rest.substringBefore('?').trimEnd('/')
        if (kind in listOf("ss","socks","socks5","socks4","socks4a","http","https") && !body.contains('@') && !body.contains(':'))
            body=decode64(unescape(rest.substringBefore('?'))).trimEnd('/')
        val authRaw=body.substringBeforeLast('@',"")
        var auth=unescape(authRaw)
        if ((kind=="ss" || kind.startsWith("socks")) && auth.isNotBlank() && !auth.contains(':')) {
            auth=runCatching {decode64(auth)}.getOrNull()?.takeIf{it.contains(':')} ?: auth
        }
        val server=body.substringAfterLast('@')
        if(kind in setOf("https","http") && (server.contains('/') || server.substringAfter(']',server).indexOf(':')<0 && auth.isBlank()))
            issue("这是网址，请从「添加订阅」导入。代理节点需指定端口")
        val (host,port)=splitHostPort(server.substringBefore('/'),when(kind) {
            "trojan","hy","hysteria","hy2","hysteria2","anytls","tuic","https","masque","naive","naive+https","naive+quic","openconnect","shadowquic","trusttunnel","tuic4","sq" ->443
            "mierus","mieru" -> q["port"]?.toIntOrNull() ?: 0
            "ssh" ->22
            "http" ->80
            "socks","socks5","socks4","socks4a" ->1080
            else ->0
        })
        return make(kind,label,host,port,auth,q)
    }

    fun manual(kind:String,label:String,host:String,port:Int,user:String,secret:String,tls:Boolean,sni:String):Node {
        val auth=when(kind) {
            "trojan","anytls","hysteria","hysteria2","snell","tuic4","sudoku" -> secret
            "vmess","vless" -> user
            else -> if(user.isNotEmpty() || secret.isNotEmpty()) "$user:$secret" else ""
        }
        return make(kind,label,host,port,auth,mapOf("security" to if(tls)"tls" else "none","sni" to sni))
    }

    private fun wireguardIni(text:String):Node {
        demand(Regex("(?i)\\[peer]").findAll(text).count()==1,"每个文件需包含一个 WireGuard 对端")
        val q=text.lines().filter{it.contains('=')}.associate {
            it.substringBefore('=').trim().lowercase() to it.substringAfter('=').substringBefore('#').trim()
        }
        val (server,port)=splitHostPort(q["endpoint"] ?: issue("缺少对端地址"))
        return make("wireguard","",server,port,q["privatekey"].orEmpty(),q+mapOf(
            "publickey" to q["publickey"].orEmpty(),"preSharedKey" to q["presharedkey"].orEmpty()))
    }

    private fun fromJson(j:JSONObject):Node {
        if(j.has("protocol") && j.has("settings")) return xrayObject(j)
        val kind=j.str("type").lowercase()
        if(kind=="wireguard" && j.has("peers")){
            val peer=j.getJSONArray("peers").objects().single()
            fun listValue(o:JSONObject,field:String):String=o.optJSONArray(field)?.let{a->(0 until a.length()).joinToString(","){a.get(it).toString()}} ?: o.str(field)
            val fields=mapOf("address" to listValue(j,"address"),"mtu" to j.str("mtu"),
                "publickey" to peer.str("public_key"),"preSharedKey" to peer.str("pre_shared_key"),
                "allowedips" to listValue(peer,"allowed_ips"),"reserved" to listValue(peer,"reserved"),
                "persistentkeepalive" to peer.str("persistent_keepalive_interval"))
            return make(kind,j.str("tag"),peer.str("address"),peer.port(),j.str("private_key"),fields)
        }
        val host=j.str("server")
        val port=j.optInt("port",j.optInt("server_port"))
        val title=j.str("name",j.str("tag"))
        val tls=j.optJSONObject("tls")
        val reality=j.optJSONObject("reality-opts") ?: tls?.optJSONObject("reality")
        val net=j.str("network",j.optJSONObject("transport")?.str("type") ?: if(j.optBoolean("ws"))"ws" else "tcp")
        val transport=j.optJSONObject("$net-opts") ?: j.optJSONObject("transport")
        val fields=j.keys().asSequence().associateWith {j.str(it)}.toMutableMap()
        fields["type"]=net
        if(kind=="vmess")fields["scy"]="".getFirst(j.str("security"),j.str("cipher"),j.str("scy"))
        fields["security"]=when{
            reality!=null -> "reality"
            tls?.optBoolean("enabled")==true || j.optBoolean("tls") || kind=="https" -> "tls"
            j.has("tls") -> "none"
            kind=="trojan" -> "tls"
            else -> "none"
        }
        fields["sni"]="".getFirst(j.str("servername"),j.str("sni"),tls?.str("server_name").orEmpty())
        fields["fp"]="".getFirst(j.str("client-fingerprint"),tls?.optJSONObject("utls")?.str("fingerprint").orEmpty())
        fields["pbk"]=reality?.str("public-key",reality.str("public_key")).orEmpty()
        fields["sid"]=reality?.str("short-id",reality.str("short_id")).orEmpty()
        val transportHost=when(val h=transport?.opt("host")){
            is String->h
            is JSONArray->h.optString(0)
            else->""
        }
        fields["host"]="".getFirst(transport?.optJSONObject("headers")?.str("Host").orEmpty(),transportHost,j.str("host"))
        fields["path"]=transport?.str("path") ?: j.str("path")
        fields["serviceName"]=transport?.str("grpc-service-name",transport.str("service_name")).orEmpty()
        fields["alpn"]=(j.optJSONArray("alpn") ?: tls?.optJSONArray("alpn"))?.let { a->(0 until a.length()).joinToString(","){a.getString(it)} }.orEmpty()
        j.optJSONObject("obfs-opts")?.let{fields["obfs_mode"]=it.str("mode");fields["obfs_host"]=it.str("host")}
        if(kind=="ssh")j.optJSONArray("host_key")?.let{fields["host_key"]=it.optString(0)}
        if(tls?.optBoolean("insecure")==true || j.optBoolean("skip-cert-verify")) issue("节点要求跳过证书验证，请改用受信任的证书")
        val obfs=j.optJSONObject("obfs")
        if(obfs!=null){ fields["obfs"]=obfs.str("type"); fields["obfs-password"]=obfs.str("password") }
        val auth=when(kind){
            "vmess","vless" -> j.str("uuid")
            "tuic" -> j.str("token").ifEmpty {j.str("uuid")+":"+j.str("password")}
            "tuic4" -> j.str("token",j.str("password"))
            "sudoku" -> j.str("key",j.str("password"))
            "ss","shadowsocks" -> j.str("cipher",j.str("method"))+":"+j.str("password")
            "snell" -> j.str("psk")
            "ssh" -> j.str("user",j.str("username"))+":"+j.str("password")
            "socks","socks5","http","https","socks4","socks4a","masque","naive","naive+https","naive+quic","openconnect","mieru","trusttunnel","shadowquic","gost-relay" -> if(j.has("username")) j.str("username")+":"+j.str("password") else ""
            "wireguard" -> {
                fields["address"]=listOfNotNull(j.str("ip").takeIf{it.isNotBlank()}?.substringBefore('/')?.plus("/32"),
                    j.str("ipv6").takeIf{it.isNotBlank()}?.substringBefore('/')?.plus("/128")).joinToString(",")
                fields["publickey"]=j.str("public-key")
                fields["preSharedKey"]=j.str("pre-shared-key",j.str("preshared-key"))
                j.optJSONArray("reserved")?.let{a->fields["reserved"]=(0 until a.length()).joinToString(","){a.getInt(it).toString()}}
                j.str("private-key")
            }
            else -> j.str("password",j.str("auth-str"))
        }
        if(kind=="socks" && j.str("version") in listOf("4","4a")) return make("socks"+j.str("version"),title,host,port,auth,fields)
        return make(kind,title,host,port,auth,fields)
    }

    private fun xrayObject(j:JSONObject):Node {
        val proto=j.str("protocol")
        val s=j.getJSONObject("settings")
        val peer=(s.optJSONArray("vnext") ?: s.optJSONArray("servers"))?.optJSONObject(0) ?: s
        val account=peer.optJSONArray("users")?.optJSONObject(0) ?: peer
        val stream=j.optJSONObject("streamSettings") ?: obj()
        val tls=stream.optJSONObject("tlsSettings") ?: stream.optJSONObject("realitySettings") ?: obj()
        val t=stream.str("network",stream.str("method","tcp"))
        val transport=stream.optJSONObject(t+"Settings") ?: obj()
        val q=mutableMapOf("type" to t,"security" to stream.str("security","none"),"sni" to tls.str("serverName"),
            "fp" to tls.str("fingerprint"),"path" to transport.str("path"),"host" to transport.str("host",transport.optJSONObject("headers")?.str("Host").orEmpty()),
            "mode" to transport.str("mode"),"serviceName" to transport.str("serviceName"),"flow" to account.str("flow"),
            "pbk" to tls.str("password",tls.str("publicKey")),"sid" to tls.str("shortId"),"spx" to tls.str("spiderX"),
            "encryption" to account.str("encryption"),"scy" to account.str("security"),"allowInsecure" to tls.str("allowInsecure"),
            "aid" to account.str("alterId",account.str("aid")))
        tls.optJSONArray("alpn")?.let { a->q["alpn"]=(0 until a.length()).joinToString(","){a.getString(it)} }
        if(proto=="wireguard"){
            demand(s.getJSONArray("peers").length()==1,"每个 WireGuard 节点需包含一个对端")
            val wg=s.getJSONArray("peers").getJSONObject(0)
            val (h,p)=splitHostPort(wg.getString("endpoint"))
            val local=s.getJSONArray("address")
            q["address"]=(0 until local.length()).joinToString(","){local.getString(it)}
            q["publickey"]=wg.getString("publicKey")
            q["preSharedKey"]=wg.str("preSharedKey")
            q["persistentkeepalive"]=wg.str("keepAlive")
            q["mtu"]=s.str("mtu")
            wg.optJSONArray("allowedIPs")?.let{a->q["allowedips"]=(0 until a.length()).joinToString(","){a.getString(it)}}
            s.optJSONArray("reserved")?.let{a->q["reserved"]=(0 until a.length()).joinToString(","){a.getInt(it).toString()}}
            return make(proto,j.str("tag"),h,p,s.getString("secretKey"),q)
        }
        val auth=when(proto){
            "vmess","vless" -> account.str("id")
            "shadowsocks" -> peer.str("method")+":"+peer.str("password")
            "trojan" -> peer.str("password")
            "http","socks" -> if(account.has("user")) account.str("user")+":"+account.str("pass") else ""
            "masque" -> transport.str("user")+":"+transport.str("pass")
            "hysteria" -> transport.str("auth")
            else -> issue("仅导入代理出口，其他配置已忽略")
        }
        return make(if(proto=="hysteria") "hysteria2" else proto,j.str("remarks",j.str("tag")),peer.str("address"),peer.port(),auth,q)
    }

    private fun make(kind:String,label:String,addr:String,port:Int,auth:String,q:Map<String,String>):Node {
        val host=addr.trim().removeSurrounding("[","]")
        checkHost(host,port)
        val k=when(kind.lowercase()) {
            "ss" -> "shadowsocks"; "wg" -> "wireguard"; "socks","socks5h" -> "socks5"
            "mierus" -> "mieru"; "sq" -> "shadowquic"; "shadowsocksr" -> "ssr"
            "tuic" -> if(auth.isNotBlank() && !auth.contains(':'))"tuic4" else "tuic"
            "snell" -> if(q["version"] in setOf("1","2","3","5"))"snell-compat" else "snell"
            "hy2" -> "hysteria2"; "hy" -> "hysteria"; "shadow-tls"->"shadowtls"; "naive+quic","naive+https"->"naive"; else->kind.lowercase()
        }
        val title=label.cleanTitle().ifBlank {host.take(64)}
        fun option(key:String, def:String="")=q[key]?.takeIf{it.isNotBlank()} ?: def
        fun yes(key:String)=option(key).lowercase() in listOf("true","1","yes")
        demand(!listOf("insecure","allowInsecure","skip-cert-verify","allow_insecure").any(::yes),
            "该节点要求跳过证书验证，请更换安全配置")
        if(k in ExtraProtocols.types)return ExtraProtocols.create(k,label,host,port,auth,q)
        val pair=auth.split(":",limit=2)
        val user=pair.first()
        val pass=pair.getOrNull(1).orEmpty()
        val sni=option("sni",option("peer",option("serverName",host)))
        val alpn=option("alpn").split(',').map {it.trim()}.filter {it.isNotEmpty()}
        val security=if(k=="https" || k=="masque") "tls" else option("security",if(k=="trojan")"tls" else "none").lowercase()
        val transport=option("type","tcp").lowercase().let {if(it=="http-upgrade")"httpupgrade" else it}
        if(k=="vmess") {
            val identifiers=listOf("aid","alter_id","alterId","alter-id","alterid").mapNotNull(q::get).filter{it.isNotBlank()}
            demand(identifiers.all{it.toIntOrNull()==0},"已停用旧版 VMess 非零额外标识")
        }
        val extras=option("plugin")
        if(k !in listOf("socks4","socks4a","socks5","http","https","hysteria","hysteria2"))
            demand(auth.isNotBlank(),"节点缺少必要的认证信息")
        if(k=="openconnect")return Tunnels.openConnect(title,host,port,user,pass,option("flavor","anyconnect"),option("auth_group"),sni)
        // Standard HTTPUpgrade and WebSocket use distinct handshake formats. The bundled
        // Xray WS-style key is rejected by strict HTTPUpgrade servers. Keep Xray for its own
        // specialised VLESS and REALITY fields and route normal upgrades via the local adapter.
        val upgrade=transport=="httpupgrade" && security!="reality" &&
            (k!="vless" || (option("flow").isEmpty() && option("encryption","none")=="none"))
        val relay=k in setOf("snell","naive","hysteria2","hysteria","tuic","anytls","socks4","socks4a","shadowtls","ssh") ||
            (k=="shadowsocks" && extras.isNotEmpty()) || (k in setOf("vmess","vless","trojan") && (upgrade || transport in setOf("quic","http","h2")))
        if(relay) {
            val tls=obj("enabled" to true,"server_name" to sni)
            if(alpn.isNotEmpty()) tls.put("alpn",JSONArray(alpn))
            val base=obj("type" to k,"server" to host,"server_port" to port,"tag" to "remote")
            val bundle=arr(base)
            when(k) {
                "socks4","socks4a" -> {
                    base.put("type","socks").put("version",k.removePrefix("socks"))
                    if(user.isNotEmpty()) base.put("username",user)
                }
                "hysteria2" -> {
                    base.put("password",auth.ifEmpty {option("auth")}).put("tls",tls)
                    val obfs=option("obfs")
                    if(obfs.isNotEmpty()) base.put("obfs",obj("type" to obfs,"password" to option("obfs-password",option("obfsPassword"))))
                    option("upmbps",option("up")).toIntOrNull()?.let{ base.put("up_mbps",it) }
                    option("downmbps",option("down")).toIntOrNull()?.let{ base.put("down_mbps",it) }
                }
                "hysteria" -> {
                    base.put("auth_str",option("auth",auth)).put("tls",tls)
                    base.put("up_mbps",option("upmbps",option("up")).toIntOrNull() ?: 10)
                    base.put("down_mbps",option("downmbps",option("down")).toIntOrNull() ?: 50)
                    if(option("obfs").isNotEmpty()) base.put("obfs",option("obfs"))
                }
                "tuic" -> {
                    demand(pass.isNotBlank(),"TUIC 节点缺少密码")
                    base.put("uuid",user).put("password",pass).put("tls",tls)
                    base.put("congestion_control",option("congestion_control",option("congestion-controller","cubic")))
                    base.put("udp_relay_mode",option("udp_relay_mode","native"))
                }
                "anytls" -> base.put("password",auth).put("tls",tls)
                "naive" -> {
                    demand(user.isNotBlank() && pass.isNotEmpty(),"Naïve 需要用户名和密码")
                    val modes=buildSet {
                        if(kind.lowercase().startsWith("naive+"))add(kind.substringAfter('+').lowercase())
                        option("protocol").takeIf(String::isNotBlank)?.let{add(it.lowercase())}
                        if(option("quic").isNotEmpty()){
                            demand(option("quic").lowercase() in setOf("true","1","yes","false","0","no"),"Naïve 的 QUIC 设置无效")
                            add(if(yes("quic"))"quic" else "https")
                        }
                    }
                    demand(modes.size<=1 && modes.all { it=="https" || it=="quic" },"Naïve 仅支持 HTTPS 或 QUIC，请核对传输选项")
                    tls.remove("alpn")
                    base.put("username",user).put("password",pass).put("tls",tls)
                        .put("quic","quic" in modes)
                }
                "snell" -> {
                    val version=option("version","4").toIntOrNull()
                    demand(version==4 || version==6,"支持 Snell 4 或 6")
                    base.put("psk",auth).put("version",version).put("reuse",yes("reuse"))
                    if(option("userkey").isNotBlank())base.put("userkey",option("userkey"))
                    if(version==4) {
                        val method=option("obfs_mode",option("obfs","none"))
                        demand(method=="none" || method=="http","Snell 4 只支持 HTTP 或无混淆")
                        base.put("obfs_mode",method)
                        if(option("obfs_host").isNotBlank())base.put("obfs_host",option("obfs_host"))
                    }else {
                        demand(auth.toByteArray().size in 12..255,"Snell 6 密钥应为 12 至 255 字节")
                        base.put("mode",option("mode","default"))
                    }
                }
                "shadowtls" -> {
                    demand(option("method").isNotEmpty() && option("password").isNotEmpty(),"ShadowTLS 需同时提供内层加密方法和密码")
                    base.put("type","shadowsocks").remove("server")
                    base.remove("server_port")
                    base.put("method",option("method")).put("password",option("password")).put("detour","outer")
                    bundle.put(obj("tag" to "outer","type" to "shadowtls","server" to host,"server_port" to port,
                        "version" to (option("version").toIntOrNull() ?: 3),"password" to auth, "tls" to tls))
                }
                "shadowsocks" -> {
                    val plugin=extras.substringBefore(';')
                    demand(plugin in listOf("obfs-local","v2ray-plugin"),"不支持该外部插件")
                    base.put("method",user).put("password",pass).put("plugin",plugin).put("plugin_opts",extras.substringAfter(';',""))
                }
                "ssh" -> {
                    demand(user.isNotBlank() && pass.isNotEmpty(),"SSH 需要用户名和密码")
                    demand(option("host_key").isNotBlank(),"需要指定服务器主机公钥")
                    base.put("user",user).put("password",pass).put("host_key",arr(option("host_key")))
                }
                 
                else -> {
                    demand(security in setOf("none","tls"),"当前传输与安全设置不能组合使用")
                    if(k=="trojan") base.put("password",auth) else base.put("uuid",auth)
                    if(k=="vmess") base.put("security",option("scy","auto"))
                    if(security=="tls") {
                        if(upgrade && option("fp").isNotEmpty()) tls.put("utls",obj("enabled" to true,"fingerprint" to option("fp")))
                        base.put("tls",tls)
                    }
                    base.put("transport",when(transport) {
                        "quic"->obj("type" to "quic")
                        "httpupgrade"->obj("type" to "httpupgrade","host" to option("host",sni),"path" to option("path","/"))
                        else->obj("type" to "http","host" to arr(option("host",sni)),"path" to option("path","/"))
                    })
                }
            }
            return Node(title,k,host,port,obj("outbounds" to bundle).toString(),true)
        }
        val proto=when(k) { "socks5"->"socks"; "https"->"http"; else->k }
        val settings=obj("address" to host,"port" to port)
        val stream=obj()
        val outbound=obj("protocol" to proto,"tag" to "proxy","settings" to settings,"streamSettings" to stream)
        when(proto){
            "vmess" -> {
                settings.put("id",auth).put("security",option("scy","auto"))
            }
            "vless" -> settings.put("id",auth).put("flow",option("flow")).put("encryption",option("encryption","none"))
            "trojan" -> settings.put("password",auth)
            "shadowsocks" -> {
                demand(user.isNotBlank() && pass.isNotBlank(),"请检查加密方法和密码")
                settings.put("method",user).put("password",pass)
            }
            "http","socks"-> if(user.isNotBlank()) settings.put("user",user).put("pass",pass)
            "wireguard" -> {
                val key=option("publickey",option("publicKey",option("peerPublicKey",option("public-key"))))
                val local=option("address",option("ip")).split(',').map(String::trim)
                demand(key.isNotBlank() && local.first().isNotBlank(),"缺少 WireGuard 对端公钥或隧道地址")
                val peer=obj("public_key" to key,"address" to host,"port" to port,
                    "pre_shared_key" to option("preSharedKey",option("presharedkey")),
                    "persistent_keepalive_interval" to (option("persistentkeepalive").toIntOrNull() ?: 0),
                    "allowed_ips" to JSONArray(option("allowedips","0.0.0.0/0,::/0").split(',').map(String::trim)))
                if(option("reserved").isNotEmpty()){
                    val bytes=option("reserved").split(',').map{it.trim().toInt()}
                    demand(bytes.size==3 && bytes.all{it in 0..255},"WireGuard 保留值需要 3 个字节")
                    peer.put("reserved",JSONArray(bytes))
                }
                val wg=obj("type" to "wireguard","tag" to "remote","system" to false,"private_key" to auth,
                    "address" to JSONArray(local),"peers" to arr(peer),"mtu" to (option("mtu").toIntOrNull() ?: 1380).coerceIn(1280,1500))
                return Node(title,k,host,port,obj("endpoints" to arr(wg)).toString(),true)
            }
            "masque" -> {
                stream.put("network","masque").put("masqueSettings",obj("host" to option("host",sni),
                    "path" to option("path","/.well-known/masque/ip/{target}/{ipproto}/"),"user" to user,"pass" to pass))
            }
            else ->issue("有未支持的协议，已跳过")
        }
        demand(security in setOf("none","tls","reality"),"暂不支持这种传输安全设置")
        if(security=="tls"){
            val tls=obj("serverName" to sni)
            if(option("fp").isNotEmpty()) tls.put("fingerprint",option("fp"))
            if(alpn.isNotEmpty()) tls.put("alpn",JSONArray(alpn))
            stream.put("security","tls").put("tlsSettings",tls)
        }else if(security=="reality"){
            demand(option("pbk").isNotBlank(),"缺少 REALITY 公钥")
            stream.put("security","reality").put("realitySettings",obj("serverName" to sni,"fingerprint" to option("fp","chrome"),
                "password" to option("pbk"),"shortId" to option("sid"),"spiderX" to option("spx","/"),"mldsa65Verify" to option("pqv")))
        }
        if(proto in setOf("vmess","vless","trojan","shadowsocks")) {
            val path=option("path","/")
            val header=option("host")
            when(transport) {
                "tcp","raw" -> {
                    stream.put("network","raw")
                    if(option("headerType")=="http") stream.put("rawSettings",obj("header" to obj("type" to "http",
                        "request" to obj("path" to arr(path),"headers" to obj("Host" to arr(header.ifBlank {sni}))))))
                }
                "ws","websocket" -> stream.put("network","ws").put("wsSettings",obj("path" to path,"host" to header))
                "httpupgrade" -> stream.put("network","httpupgrade").put("httpupgradeSettings",obj("path" to path,"host" to header))
                "grpc" -> stream.put("network","grpc").put("grpcSettings",obj("serviceName" to option("serviceName",option("path")),
                    "authority" to option("authority",header),"multiMode" to (option("mode")=="multi")))
                "kcp","mkcp"->stream.put("network","kcp").put("kcpSettings",obj("seed" to option("seed")))
                "xhttp","splithttp"-> stream.put("network","xhttp").put("xhttpSettings",obj("path" to path,"host" to header,"mode" to option("mode","auto")))
                else->issue("未支持的传输方式")
            }
        }
        return Node(title,k,host,port,outbound.toString())
    }
}

