package app.darrio.guard

import org.json.JSONArray
import org.json.JSONObject

/** Userspace endpoints only. Routing, commands, file paths and secondary remotes are never inherited. */
object Tunnels {
    val types=setOf("openvpn","openconnect","wireguard")
    private val space=Regex("\\s+")
    private val ca=Regex("(?im)^\\s*<ca>\\s*$")
    private val marker=Regex("(?im)^\\s*(?:client|tls-client|remote\\s+[^\\s]+.*)\\s*$")
    private val userLine=Regex("(?im)^\\s*auth-user-pass(?:[ \\t]+[^\\r\\n]*)?\\s*$")
    fun looksLike(text:String)=marker.containsMatchIn(text)
    fun needsLogin(text:String)=looksLike(text) && userLine.containsMatchIn(text) && !text.contains("<auth-user-pass>",true)
    private fun endpoint(title:String,kind:String,host:String,port:Int,body:JSONObject):Node {
        checkHost(host,port)
        val label=title.cleanTitle().ifBlank{host.take(64)}
        return Node(label,kind,host,port,obj("endpoints" to arr(body.put("tag","remote").put("system",false))).toString(),true)
    }
    fun openConnect(title:String,host:String,port:Int,user:String,pass:String,flavor:String,group:String,sni:String):Node {
        demand(user.isNotBlank() && pass.isNotEmpty(),"OpenConnect 需要用户名和密码")
        demand(flavor in setOf("anyconnect","gp","fortinet","f5","pulse","nc"),"未知的 OpenConnect 类型")
        val addr=if(host.contains(":")) "[$host]:$port" else "$host:$port"
        val data=obj("type" to "openconnect","server" to "https://$addr","flavor" to flavor,
            "username" to user,"password" to pass,"auth_group" to group,"external_auth_disabled" to true,
            "tls" to obj("server_name" to sni))
        return endpoint(title,"openconnect",host,port,data)
    }
    fun openVpn(input:String,username:String="",password:String=""):Node {
        demand(input.length<=512*1024,"OpenVPN 配置超过 512 KB")
        demand(ca.containsMatchIn(input),"请提供含内嵌 CA 证书的单服务器 OpenVPN 配置")
        val fields=mutableMapOf<String,List<String>>()
        val inline=mutableMapOf<String,String>()
        val lines=input.lineSequence().map(String::trim).iterator()
        while(lines.hasNext()){
            val line=lines.next()
            if(line.isBlank() || line.startsWith("#") || line.startsWith(";"))continue
            if(line.startsWith('<')){
                val key=line.removeSurrounding("<",">").lowercase()
                demand(key in setOf("ca","cert","key","tls-auth","tls-crypt","tls-crypt-v2","auth-user-pass") &&
                    key !in inline,"OpenVPN 内嵌块不受支持或重复")
                val body=StringBuilder()
                var ended=false
                while(lines.hasNext()){
                    val s=lines.next()
                    if(s.equals("</$key>",true)){ended=true;break}
                    body.appendLine(s)
                }
                demand(ended && body.isNotBlank(),"OpenVPN 内嵌配置不完整")
                inline[key]=body.toString()
                continue
            }
            val values=line.substringBefore('#').substringBefore(';').trim().split(space)
            val key=values.first().lowercase()
            demand(key !in setOf("ca","cert","key","secret","tls-auth","tls-crypt","tls-crypt-v2","pkcs12","config",
                "script-security","up","down","route-up","plugin","http-proxy","socks-proxy","remote-random",
                "tls-verify","auth-user-pass-verify","askpass","crl-verify","ignore-unknown-option","connection",
                "verify-hash","peer-fingerprint","tls-server","server","comp-lzo","compress","setenv","management"),
                "OpenVPN 含外部文件、未支持的安全参数或执行指令")
            if(key=="remote")demand(key !in fields,"请将多个 OpenVPN 服务器分别导入")
            fields[key]=values.drop(1)
        }
        fun field(key:String)=fields[key]?.firstOrNull().orEmpty().trim('"')
        val remote=fields["remote"] ?: issue("OpenVPN 缺少服务器")
        val host=remote.firstOrNull()?.removeSurrounding("[","]") ?: issue("OpenVPN 缺少主机地址")
        val port=(remote.getOrNull(1) ?: field("port").ifEmpty{"1194"}).toIntOrNull() ?: issue("OpenVPN 端口无效")
        val proto=(remote.getOrNull(2) ?: field("proto").ifEmpty{"udp"}).removeSuffix("-client")
        demand(proto in setOf("udp","udp4","udp6","tcp","tcp4","tcp6"),"不支持这种 OpenVPN 传输")
        demand(field("dev").ifBlank{"tun"}.startsWith("tun"),"只支持 OpenVPN TUN 模式")
        demand(field("remote-cert-tls").ifBlank{"server"}=="server","必须校验服务器证书用途")
        demand(fields["verify-x509-name"]?.getOrNull(1).let{it==null || it=="name"},"仅支持按证书名称完整匹配")
        val name=field("verify-x509-name").ifBlank{host}
        val tls=obj("server_name" to name,"server_name_type" to "name","remote_certificate_tls" to "server",
            "version_min" to if(field("tls-version-min")=="1.3")"1.3" else "1.2")
        val cert=inline["ca"] ?:issue("未找到 CA 证书")
        demand(cert.contains("BEGIN CERTIFICATE"),"CA 证书格式不正确")
        tls.put("certificate",arr(cert))
        demand(("key" in inline)==("cert" in inline),"客户端证书与私钥必须成对提供")
        inline["cert"]?.let{tls.put("client_certificate",arr(it))}
        inline["key"]?.let{
            demand(!it.contains("ENCRYPTED"),"暂不支持交互式私钥密码")
            tls.put("client_key",arr(it))
        }
        val keys=inline.keys.filter{it.startsWith("tls-")}
        demand(keys.size<=1,"控制通道配置冲突")
        keys.firstOrNull()?.let{key->
            val wrap=obj("type" to key.replace('-','_'),"key" to arr(inline.getValue(key)))
            if(key=="tls-auth" && field("key-direction").isNotBlank()){
                val direction=when(field("key-direction")){"1"->"client";"0"->"server";else->issue("密钥方向无效")}
                wrap.put("direction",direction)
            }
            tls.put("control_wrap",wrap)
        }
        val login=inline["auth-user-pass"]?.lines()
        val user=login?.getOrNull(0) ?: username
        val secret=login?.getOrNull(1) ?: password
        if("auth-user-pass" in fields || login!=null)demand(user.isNotBlank() && secret.isNotBlank(),"需提供 OpenVPN 用户名和密码")
        demand(inline.containsKey("cert") || user.isNotBlank(),"OpenVPN 需要内嵌客户端证书或账号")
        val body=obj("type" to "openvpn-client","mode" to "tls","server" to host,"server_port" to port,
            "network" to proto,"tls" to tls,"username" to user,"password" to secret,"allow_compression" to "no")
        field("auth").takeIf{it.isNotBlank()}?.let{body.put("auth",it)}
        val suites=field("data-ciphers").ifBlank{field("ncp-ciphers")}.ifBlank{field("cipher")}
        if(suites.isNotBlank()){
            val choices=suites.split(':').map{it.removePrefix("?").uppercase()}
                .filter{it in setOf("AES-128-GCM","AES-192-GCM","AES-256-GCM","CHACHA20-POLY1305","AES-128-CBC","AES-256-CBC")}
            demand(choices.isNotEmpty(),"未找到可用的加密套件")
            body.put("data_ciphers",JSONArray(choices))
        }
        return endpoint(host,"openvpn",host,port,body)
    }
}
