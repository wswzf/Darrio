package app.darrio.guard

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

const val CLAUDE = "com.anthropic.claude"
const val RULE_HASH = "be61afeabf0c952bd8b1b485fb782207c98cd09bd1d0ac6f999e128fcb9e7c57"
const val MAX_NODES = 512
const val MAX_IMPORT = 4 * 1024 * 1024
const val DEFAULT_CHECK = "https://api.ipify.org/"
const val DEFAULT_PING = "https://www.gstatic.com/generate_204"

fun obj(vararg pairs: Pair<String, Any?>) = JSONObject().apply {
    for ((k,v) in pairs) if (v != null) put(k,v)
}
fun arr(vararg values: Any) = JSONArray().apply { values.forEach { put(it) } }
fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
fun JSONObject.str(key: String, default: String = "") = if (isNull(key)) default else optString(key, default)
fun String.cleanTitle() = replace(Regex("[\\p{Cc}\\p{Cf}]"), "").trim().take(64)
fun ByteArray.sha256(): String = MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(Locale.ROOT,it) }
fun String.maskIp() = when {
    isEmpty() -> "待检测"
    contains(':') -> substringBefore(':') + ":••••:" + substringAfterLast(':')
    else -> substringBefore('.') + ".••.••." + substringAfterLast('.')
}

class UserIssue(val reason: String): Exception(reason)
fun demand(condition: Boolean, msg: String) { if (!condition) throw UserIssue(msg) }
fun issue(msg: String): Nothing = throw UserIssue(msg)

/** Only sanitized endpoint settings live here. No inbound, routing or management section is accepted. */
data class Node(
    val title: String, val kind: String, val host: String, val port: Int,
    val config: String, val relay: Boolean = false,
    val source: String = "", val fixed: Boolean = true, val pinned: String = "",
    val region: String = "", val favorite: Boolean = false
) {
    val id = ((if (relay) "relay/" else "xray/") + canonical(JSONObject(config))).toByteArray().sha256()
    val endpoint get() = if (host.contains(':')) "[$host]:$port" else "$host:$port"
    val label get() = when(kind) {
        "wireguard" -> "WireGuard"; "hysteria2" -> "Hysteria 2"; "hysteria" -> "Hysteria"
        "shadowsocks" -> "Shadowsocks"; "shadowtls" -> "ShadowTLS"; "anytls" -> "AnyTLS"
        "ssr" -> "ShadowsocksR"; "snell-compat" -> "Snell "+JSONObject(config).optInt("version")
        "mieru" -> "Mieru"; "trusttunnel" -> "TrustTunnel"; "sudoku" -> "Sudoku"
        "shadowquic" -> "ShadowQUIC"; "gost-relay" -> "GOST Relay"; "tuic4" -> "TUIC 4"
        "snell" -> "Snell"; "naive" -> "Naïve"; "openvpn" -> "OpenVPN"; "openconnect" -> "OpenConnect"
        "vmess" -> "VMess"; "trojan" -> "Trojan"; else -> kind.uppercase(Locale.ROOT)
    }
    fun json() = obj("name" to title,"kind" to kind,"server" to host,"port" to port,"config" to config,
        "relay" to relay,"source" to source,"fixed" to fixed,"pinned" to pinned,"region" to region,"star" to favorite)
    override fun toString() = "Node($kind)"
    companion object {
        private fun canonical(value: Any?): String = when(value) {
            is JSONObject -> value.keys().asSequence().sorted().joinToString(",", "{", "}") { JSONObject.quote(it) + ":" + canonical(value.get(it)) }
            is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonical(value.get(it)) }
            is String -> JSONObject.quote(value)
            else -> value.toString()
        }
        fun read(j: JSONObject) = Node(j.getString("name"),j.getString("kind"),j.getString("server"),j.getInt("port"),
            j.getString("config"), j.optBoolean("relay"),j.str("source"), j.optBoolean("fixed",true), j.str("pinned"),
            j.str("region"),j.optBoolean("star"))
    }
}
data class Feed(val id:String, val name:String, val url:String, val time:Long) {
    fun json() = obj("id" to id,"name" to name,"url" to url,"time" to time)
    override fun toString() = "Feed"
}
data class VaultData(val nodes:List<Node> = emptyList(), val selected:String = "", val feeds:List<Feed> = emptyList()) {
    val current get() = nodes.firstOrNull { it.id == selected }
    fun update(node:Node):VaultData = copy(nodes = nodes.map { if (it.id == node.id) node else it })
    fun merge(batch:List<Node>, feed: Feed? = null):VaultData {
        demand(batch.isNotEmpty(), "未找到可用节点，保留原有配置")
        val fresh = batch.distinctBy { it.id }
        val keep = if (feed == null) nodes else nodes.filter { old ->
            old.source != feed.id || old.id == selected || old.favorite || fresh.any { it.id == old.id }
        }.map { old ->
            if (old.source == feed.id && fresh.none { it.id == old.id }) old.copy(source="") else old
        }
        val added = fresh.filter { n -> keep.none { it.id == n.id } }.map { it.copy(source=feed?.id.orEmpty()) }
        demand(keep.size + added.size <= MAX_NODES, "本地最多保存 512 个节点，请先整理节点")
        val result = keep + added
        return VaultData(result,selected.ifEmpty { result.first().id },
            if(feed == null) feeds else feeds.filterNot { it.id==feed.id } + feed)
    }
    fun json() = obj("schema" to 1,"nodes" to JSONArray(nodes.map(Node::json)), "selected" to selected,
        "feeds" to JSONArray(feeds.map(Feed::json))).toString()
    companion object {
        fun parse(text:String): VaultData {
            val j = JSONObject(text)
            demand(j.optInt("schema")==1,"未知的备份版本")
            val nodes = j.getJSONArray("nodes").objects().map(Node::read)
            demand(nodes.size <= MAX_NODES && nodes.distinctBy { it.id }.size == nodes.size,"节点清单无效")
            val feeds = j.getJSONArray("feeds").objects().map { Feed(it.getString("id"),it.getString("name"),it.getString("url"),it.getLong("time")) }
            val id = j.str("selected")
            demand(id.isEmpty() || nodes.any {it.id==id}, "找不到选中的节点")
            return VaultData(nodes,id,feeds)
        }
    }
}

enum class Phase(val title:String) {
    OFF("未开启保护"), PREPARING("正在建立隧道"), VERIFYING("正在验证出口"), ONLINE("保护已开启"),
    BLOCKED("已阻断流量"), WAIT_STOP("等待强停"), LOST("保护已中断")
}
enum class Pending { NONE, SWITCH, STOP }
data class Connection(
    val phase:Phase=Phase.OFF, val note:String="", val started:Long=0, val ip:String="", val latency:Int=0,
    val lastIpTime:Long=0, val rx:Long=0, val tx:Long=0, val discarded:Long=0, val loss:Int=0,
    val pending:Pending=Pending.NONE, val target:String="", val lockdown:Boolean=false, val always:Boolean=false,
    val node:String="", val blockMicros:Long=0, val dns:String="", val underlay:String=""
){
    val active get() = phase != Phase.OFF && phase != Phase.LOST
    val protected get() = phase==Phase.ONLINE
    val blocked get() = phase==Phase.BLOCKED || phase==Phase.WAIT_STOP
}
data class Options(
    val interval:Int=5, val maxDelay:Int=3500, val lossLimit:Int=40,
    val ipInterval:Int=60, val endpoint:String=DEFAULT_CHECK, val ping:String=DEFAULT_PING,
    val compareDirect:Boolean=false, val watchPhotos:Boolean=false, val theme:Int=0,
    val dns:String="1.1.1.1", val dnsHttps:Boolean=true,
    val checkEnv:Boolean=true, val onboarded:Boolean=false, val mask:Boolean=true
)
/** Some x86 devices can install an ARM APK but cannot execute a Go native core. */
object NativeAbi {
    fun issueFor(preferred:String, machine:String, directory:String):String? {
        val installed=directory.trimEnd('/').substringAfterLast('/').lowercase(Locale.ROOT)
        val intel=listOf(preferred,machine).any {
            val cpu=it.lowercase(Locale.ROOT)
            cpu.startsWith("x86") || cpu in setOf("i386","i486","i586","i686","amd64")
        }
        if(intel && (installed=="arm" || installed.startsWith("arm64") || installed=="armeabi-v7a"))
            return "当前设备使用 x86 架构，请覆盖安装通用版后再连接"
        return null
    }
}

object Protection {
    fun ipProblem(node:Node, ip:String, direct:String?):String? = when {
        ip.isBlank() -> "出口验证没有返回有效地址"
        !direct.isNullOrBlank() && ip==direct -> "代理出口与本机直连地址相同"
        node.fixed && node.pinned.isNotBlank() && node.pinned!=ip -> "固定出口发生变化，原绑定已保留"
        else -> null
    }
    fun applyPin(node:Node, ip:String):Node {
        demand(ipProblem(node,ip,null)==null,"固定出口不匹配")
        return if (node.fixed && node.pinned.isBlank()) node.copy(pinned=ip) else node
    }
    fun canFinish(action: Pending, stopped:Boolean?, always:Boolean) =
        action!=Pending.NONE && stopped==true && (action!=Pending.STOP || !always)
}
class ProbeWindow {
    private val values=ArrayDeque<Boolean>()
    fun record(ok:Boolean): Int {
        if(values.size==10) values.removeFirst()
        values.addLast(ok)
        return 100 * values.count { !it } / values.size
    }
    val size get()=values.size
}

