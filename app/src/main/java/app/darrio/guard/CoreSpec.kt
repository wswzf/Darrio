package app.darrio.guard

import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID

/** The port and password never leave this process or its private child. */
class LocalAccess(val port:Int=ServerSocket(0,1,InetAddress.getByName("127.0.0.1")).use{it.localPort},
                  val user:String=UUID.randomUUID().toString(), val secret:String=UUID.randomUUID().toString())

object CoreSpec {
    fun verified(raw:ByteArray):String {
        demand(raw.sha256()==RULE_HASH,"内置规则校验失败，拒绝启动")
        return raw.toString(Charsets.UTF_8)
    }
    fun validate(node: Node) = NodeSchema.check(node)
    fun singleAdapter(node: Node) = node.kind in ExtraProtocols.types || node.kind=="naive"
    fun relay(node:Node, access: LocalAccess):String {
        validate(node)
        if(singleAdapter(node)){
            // Retain the saved node schema. Only the following fields can reach the optional client.
            val value=JSONObject(node.config)
            val endpoint=if(node.kind!="naive") value else {
                val remote=value.getJSONArray("outbounds").getJSONObject(0)
                obj("type" to "naive","server" to node.host,"port" to node.port,
                    "username" to remote.getString("username"),"password" to remote.getString("password"),
                    "sni" to remote.getJSONObject("tls").getString("server_name"),
                    "quic" to remote.optBoolean("quic",false))
            }
            return obj("port" to access.port,"user" to access.user,"secret" to access.secret,
                "node" to endpoint).toString()
        }
        val inbound=obj("type" to "socks","tag" to "loop","listen" to "127.0.0.1","listen_port" to access.port,
            "users" to arr(obj("username" to access.user,"password" to access.secret)))
        return obj("log" to obj("disabled" to true),"inbounds" to arr(inbound),
            (if(node.kind in Tunnels.types)"endpoints" else "outbounds") to
                JSONObject(node.config).getJSONArray(if(node.kind in Tunnels.types)"endpoints" else "outbounds"),
            "route" to obj("final" to "remote","default_domain_resolver" to "local"),
            "dns" to obj("servers" to arr(obj("type" to "local","tag" to "local")))).toString()
    }
    fun xray(raw:ByteArray,node:Node,probe:LocalAccess,relay:LocalAccess?=null,tun:Boolean=true):String {
        val exact=verified(raw)
        validate(node)
        demand(node.relay==(relay!=null),"缺少配套协议内核")
        val proxy=if(relay==null) JSONObject(node.config) else obj("tag" to "proxy","protocol" to "socks",
            "settings" to obj("address" to "127.0.0.1","port" to relay.port,"user" to relay.user,"pass" to relay.secret))
        val local=obj("tag" to "probe","listen" to "127.0.0.1","port" to probe.port,"protocol" to "http",
            "settings" to obj("accounts" to arr(obj("user" to probe.user,"pass" to probe.secret))))
        val ins=if(tun)JSONArray() else arr(local)
        if(tun) ins.put(obj("protocol" to "tun","tag" to "android","settings" to obj("name" to "darrio0","MTU" to 1500),
            "sniffing" to obj("enabled" to true,"destOverride" to arr("http","tls","quic"),"routeOnly" to true)))
        // Probes use a separate loopback-only controller with exactly one outbound and no direct fallback.
        if(!tun)return obj("log" to obj("loglevel" to "none"),"inbounds" to ins,"outbounds" to arr(proxy)).toString()
        val outs=arr(proxy,obj("protocol" to "freedom","tag" to "direct"),obj("protocol" to "blackhole","tag" to "block"))
        val root=obj("log" to obj("loglevel" to "none"),"inbounds" to ins,"outbounds" to outs,
            "stats" to obj(),"policy" to obj("system" to obj("statsOutboundUplink" to true,"statsOutboundDownlink" to true)))
        // Insert the verified bytes verbatim. JSON reserialization can reorder fields or escape slashes.
        return root.toString().dropLast(1)+",\"routing\":{\"domainStrategy\":\"AsIs\",\"rules\":"+exact+"}}"
    }
}

