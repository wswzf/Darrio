package app.darrio.guard

import org.json.JSONArray
import org.json.JSONObject

/** A second allow-list for restored backups. Never hand arbitrary JSON to either network engine. */
object NodeSchema {
    private val root=setOf("vless","vmess","trojan","shadowsocks","socks5","http","https","masque")
    private val extra=setOf("tuic","hysteria","hysteria2","anytls","shadowtls","shadowsocks","socks4","socks4a","vmess","vless","trojan","ssh","naive","snell")
    private val xray=mapOf(
        "" to "protocol tag settings streamSettings",
        "settings" to "address port user pass id security flow encryption password method",
        "streamSettings" to "network security tlsSettings realitySettings rawSettings wsSettings grpcSettings httpupgradeSettings kcpSettings xhttpSettings masqueSettings",
        "streamSettings.tlsSettings" to "serverName fingerprint alpn",
        "streamSettings.realitySettings" to "serverName fingerprint password shortId spiderX mldsa65Verify",
        "streamSettings.rawSettings" to "header",
        "streamSettings.rawSettings.header" to "type request",
        "streamSettings.rawSettings.header.request" to "path headers",
        "streamSettings.rawSettings.header.request.headers" to "Host",
        "streamSettings.wsSettings" to "path host",
        "streamSettings.httpupgradeSettings" to "path host",
        "streamSettings.grpcSettings" to "serviceName authority multiMode",
        "streamSettings.kcpSettings" to "seed",
        "streamSettings.xhttpSettings" to "path host mode",
        "streamSettings.masqueSettings" to "path host user pass"
    ).mapValues{it.value.split(" ").toSet()}
    private val relay=mapOf(
        "" to "outbounds endpoints",
        "outbounds" to "type server server_port tag version username password tls obfs up_mbps down_mbps auth_str uuid congestion_control udp_relay_mode method detour plugin plugin_opts user host_key security transport psk reuse userkey obfs_mode obfs_host mode quic",
        "outbounds.tls" to "enabled server_name alpn utls",
        "outbounds.tls.utls" to "enabled fingerprint",
        "outbounds.obfs" to "type password",
        "outbounds.transport" to "type host path",
        "endpoints" to "type server server_port tag system mtu address private_key peers flavor auth_group username password external_auth_disabled mode network tls allow_compression data_ciphers auth",
        "endpoints.peers" to "public_key address port pre_shared_key persistent_keepalive_interval allowed_ips reserved",
        "endpoints.tls" to "server_name server_name_type remote_certificate_tls version_min certificate client_certificate client_key control_wrap",
        "endpoints.tls.control_wrap" to "type key direction"
    ).mapValues{it.value.split(" ").toSet()}
    private fun allowed(value:Any,path:String,fields:Map<String,Set<String>>,depth:Int=0){
        demand(depth<=12,"节点配置层次过多")
        when(value){
            is JSONArray->{
                demand(value.length()<=128,"节点配置超出范围")
                for(i in 0 until value.length())allowed(value.get(i),path,fields,depth+1)
            }
            is JSONObject->{
                val keys=fields[path] ?: issue("节点包含外部配置")
                for(k in value.keys()){
                    demand(k in keys,"节点字段不在允许列表")
                    allowed(value.get(k),if(path=="")k else "$path.$k",fields,depth+1)
                }
            }
            is String->demand(value.length<=524288 && !value.contains('\u0000'),"节点值无效")
            is Boolean,is Int,is Long->Unit
            else->issue("节点值类型无效")
        }
    }
    fun check(n:Node){
        checkHost(n.host,n.port)
        demand(n.title.isNotBlank() && n.title==n.title.cleanTitle() && n.config.length<=1024*1024,"节点信息不完整")
        demand(n.pinned.isBlank() || (n.fixed && numericIp(n.pinned)!=null),"绑定地址无效")
        val cfg=JSONObject(n.config)
        if(!n.relay) {
            allowed(cfg,"",xray)
            val proto=when(n.kind){"socks5"->"socks";"https"->"http";else->n.kind}
            demand(n.kind in root && cfg.str("protocol")==proto && cfg.str("tag")=="proxy","不允许覆盖代理出口")
            val s=cfg.getJSONObject("settings")
            val stream=cfg.getJSONObject("streamSettings")
            if(n.kind=="https" || n.kind=="masque")demand(stream.str("security")=="tls","缺少传输加密")
            demand(s.str("address")==n.host && s.optInt("port")==n.port,"节点地址不一致")
            return
        }
        if(n.kind in ExtraProtocols.types){ExtraProtocols.check(n,cfg);return}
        allowed(cfg,"",relay)
        demand(cfg.length()==1,"仅允许一个出口组")
        if(n.kind in Tunnels.types){
            val endpoints=cfg.getJSONArray("endpoints").objects()
            demand(endpoints.size==1,"仅支持单个隧道")
            val e=endpoints.single()
            demand(!e.optBoolean("system",true) && e.str("tag")=="remote","不允许系统级接口")
            if(n.kind=="wireguard"){
                val peer=e.getJSONArray("peers").objects().single()
                demand(e.str("type")=="wireguard" && peer.str("address")==n.host && peer.optInt("port")==n.port &&
                    peer.str("public_key").isNotBlank() && e.str("private_key").isNotBlank(),"WireGuard 对端配置无效")
                return
            }
            val tls=e.getJSONObject("tls")
            demand(tls.str("server_name").isNotBlank(),"缺少服务器名称")
            if(n.kind=="openconnect"){
                demand(e.str("type")=="openconnect" && e.str("server")=="https://"+n.endpoint && e.optBoolean("external_auth_disabled"),"OpenConnect 参数无效")
            }else{
                demand(e.str("type")=="openvpn-client" && e.str("mode")=="tls" && e.str("server")==n.host &&
                    e.optInt("server_port")==n.port && tls.str("server_name_type")=="name" &&
                    tls.str("remote_certificate_tls")=="server" && tls.getJSONArray("certificate").length()>0,"OpenVPN 参数无效")
            }
            return
        }
        val routes=cfg.getJSONArray("outbounds").objects()
        demand(n.kind in extra && routes.size in 1..2 && routes[0].str("tag")=="remote","不允许的节点类型")
        val first=routes[0]
        val host=routes.last()
        demand(host.str("server")==n.host && host.optInt("server_port")==n.port,"节点地址不一致")
        val kind=when(n.kind){"socks4","socks4a"->"socks";else->n.kind}
        demand(host.str("type")==kind && !host.has("detour"),"出口类型不匹配")
        if(n.kind=="shadowtls"){
            demand(routes.size==2 && first.str("type")=="shadowsocks" && first.str("detour")=="outer" &&
                !first.has("server") && host.str("tag")=="outer","组合节点无效")
        }else demand(routes.size==1,"不允许额外代理")
        if(kind=="ssh")demand(host.getJSONArray("host_key").optString(0).isNotBlank(),"未提供主机公钥")
        if(kind in setOf("tuic","hysteria","hysteria2","anytls","shadowtls","naive"))
            demand(host.getJSONObject("tls").optBoolean("enabled"),"缺少传输加密")
        if(kind=="naive"){
            demand(host.str("username").isNotBlank() && host.str("password").isNotEmpty() &&
                host.getJSONObject("tls").str("server_name").isNotBlank(),"Naïve 凭据或服务器名称无效")
            demand(!host.has("quic") || host.opt("quic") is Boolean,"Naïve 传输标记不正确")
        }
        for(item in routes)if(item.has("plugin")){
            demand(item.str("type")=="shadowsocks" && item.str("plugin") in setOf("obfs-local","v2ray-plugin"),"不允许的插件")
            val opts=item.str("plugin_opts").lowercase()
            demand(!Regex("(^|;)(insecure|skip-cert-verify|cert|key|allowinsecure|server|muxfile)(=|;|$)").containsMatchIn(opts),"不允许的插件参数")
        }
    }
}
