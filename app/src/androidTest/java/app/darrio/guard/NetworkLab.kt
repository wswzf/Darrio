package app.darrio.guard

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.net.Socket
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class NetworkLab {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val ctx=inst.targetContext
    private val device=UiDevice.getInstance(inst)
    private fun log(msg:String){Log.i("DarrioLab",msg)}
    private fun control(n:Int){
        Socket("10.0.2.2",18483).use{s->
            s.soTimeout=3000
            s.getOutputStream().write(48+n)
            assertEquals(79,s.getInputStream().read())
        }
    }
    private fun setup(){
        require(BuildConfig.DEBUG && ctx.packageName.endsWith(".dev"))
        runBlocking{Store.ready.await()}
        Store.prefs.edit().putBoolean("test_target",true).commit()
        control(0)
        Store.save(Options(interval=1,ipInterval=2,maxDelay=7000,endpoint="https://health.darrio.test/ip",
            ping="https://pulse.darrio.test/p",onboarded=true,checkEnv=false))
    }
    private fun node(url:String)=Importer.link(url)
    @Test fun protocols(){
        setup()
        val kinds=listOf("socks5","http","socks4a")
        kinds.forEach {kind->
            val n=node("$kind://10.0.2.2:18480#Lab")
            Engine(ctx,n).use { e->
                e.start(null)
                val ip=e.ip(Store.options.value.endpoint)
                log("probe $kind $ip")
                assertEquals("203.0.113.19",ip)
            }
        }
    }
    @Test fun configs(){
        setup()
        val uuid="44952ff8-61a1-42a9-8575-29bfdb658227"
        val keys="AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE="
        val items=listOf(
            "ssr://sample@127.0.0.1:18481?cipher=aes-256-cfb&protocol=origin&obfs=plain",
            "mierus://test:password@127.0.0.1?protocol=TCP&port=18481",
            "tuic://sample-token@127.0.0.1:18481?sni=node.test",
            "trusttunnel://test:password@127.0.0.1:18481?sni=node.test",
            "shadowquic://test:password@127.0.0.1:18481?sni=node.test",
            "sudoku://test-password@127.0.0.1:18481",
            "gost-relay://test:password@127.0.0.1:18481?tls=true&sni=node.test",
            "snell://test-password@127.0.0.1:18481?version=1",
            "snell://test-password@127.0.0.1:18481?version=2",
            "snell://test-password@127.0.0.1:18481?version=3",
            "snell://test-password@127.0.0.1:18481?version=5",
            "socks5://10.0.2.2:18480","http://10.0.2.2:18480","https://demo:pass@10.0.2.2:18480",
            "vmess://$uuid@10.0.2.2:18480?type=ws&security=tls&sni=node.test",
            "vless://$uuid@10.0.2.2:18480?type=xhttp&security=tls&sni=node.test",
            "vless://$uuid@10.0.2.2:18480?type=tcp&security=reality&pbk="+keys.trimEnd('=')+"&sni=node.test&sid=32&fp=chrome",
            "trojan://one@10.0.2.2:18480?type=grpc&serviceName=lab",
            "ss://aes-256-gcm:password@10.0.2.2:18480",
            "ss://2022-blake3-aes-256-gcm:$keys@10.0.2.2:18480",
            "wireguard://$keys@10.0.2.2:18480?address=10.20.30.8/32&publickey=$keys",
            "masque://test:code@10.0.2.2:18480?sni=node.test",
            "hysteria://key@10.0.2.2:18480?sni=node.test",
            "hy2://key@10.0.2.2:18480?sni=node.test",
            "tuic://$uuid:password@10.0.2.2:18480?sni=node.test",
            "anytls://password@10.0.2.2:18480?sni=node.test",
            "shadowtls://abc@10.0.2.2:18480?method=aes-256-gcm&password=secret&sni=node.test",
            "socks4://10.0.2.2:18480","socks4a://10.0.2.2:18480",
            "ssh://sample:password@10.0.2.2:18480?host_key=ssh-ed25519%20AAAAC3NzaC1lZDI1NTE5AAAAIBQaniM8EVnsispi/F12WaJbN+NAkTlpZPyOy5vzC6Cz",
            "openconnect://sample:password@10.0.2.2:18480?sni=node.test",
            "naive+https://demo:pass@10.0.2.2:18480?sni=node.test",
            "naive+quic://demo:pass@10.0.2.2:18480?sni=node.test",
            "snell://test-password@10.0.2.2:18480?version=4",
            "snell://test-password@10.0.2.2:18480?version=6",
            "vmess://$uuid@10.0.2.2:18480?type=quic&security=tls&sni=node.test",
            "vless://$uuid@10.0.2.2:18480?type=httpupgrade&security=tls&sni=node.test"
        )
        val ca=ctx.resources.openRawResource(R.raw.darrio_test).bufferedReader().use{it.readText()}
        val failed=mutableListOf<String>()
        try{
            // Startup alone cannot prove that an older Android build can actually send UDP.
            DatagramSocket(0,InetAddress.getByName("127.0.0.1")).use{receiver->
                receiver.soTimeout=8500
                val ovpn=Tunnels.openVpn("client\ndev tun\nremote 127.0.0.1 "+receiver.localPort+
                    "\nproto udp\nauth-user-pass\n<ca>\n$ca\n</ca>","sample","password")
                Engine(ctx,ovpn).use{engine->
                    engine.start(null)
                    val first=DatagramPacket(ByteArray(2048),2048)
                    receiver.receive(first)
                    assertTrue(first.address.isLoopbackAddress && first.length>=10)
                    Thread.sleep(270)
                    assertTrue("OpenVPN stopped after first datagram",engine.alive)
                    log("OpenVPN first datagram="+first.length)
                }
            }
            log("config OK vpn openvpn")
        }catch(t:Throwable){failed+="openvpn";Log.e("DarrioLab","config failed openvpn",t)}
        items.forEachIndexed {i,url->
            val type=url.substringBefore("://")
            try {
                val n=node(url)
                Engine(ctx,n).use{it.start(null);assertTrue(it.alive)}
                log("config OK $i $type")
            }catch(t:Throwable){failed+="$i-$type"; Log.e("DarrioLab","config failed $i $type",t)}
        }
        assertTrue("fail $failed",failed.isEmpty())
    }
    private fun waitFor(phase:Phase,timeout:Int=15){
        val start=SystemClock.elapsedRealtime()
        while(SystemClock.elapsedRealtime()-start<timeout*1000) {
            Thread.sleep(75)
            val s=Store.state.value
            if(s.phase==phase){log("phase $phase "+s.note+" gate="+s.blockMicros+"us");return}
        }
        error("expected $phase but got "+Store.state.value)
    }
    private fun cmd(what:String,id:String="") {GuardService.command(ctx,what,id)}
    private fun probe(tag:String,blocked:Boolean=false){
        device.executeShellCommand("am force-stop --user 0 app.darrio.fixture")
        device.executeShellCommand("am start --user 0 -W -n app.darrio.fixture/.ProbeActivity --es test $tag")
        val labels=listOf("private","fallback","v4","domain","v6","udp443","udp","dnswire") +
            (if(blocked)emptyList() else listOf("dns"))
        val until=SystemClock.elapsedRealtime()+16000
        var report=""
        do{
            Thread.sleep(750)
            report=device.executeShellCommand("logcat -d -s DarrioProbe:I *:S").lines().filter {it.contains("$tag ")}.joinToString("\n")
        }while(SystemClock.elapsedRealtime()<until && labels.any{"$tag $it " !in report})
        log("result $report")
        assertTrue("missing probe results $report",labels.all{"$tag $it " in report})
        if(blocked){
            assertTrue(report,report.contains("private ") && report.contains("fallback ") && report.contains("domain "))
            assertFalse("leak $report",report.contains("fixture-"))
            assertTrue("blocked DNS was answered $report",report.contains("dnswire SocketTimeoutException"))
            return
        }
        assertTrue(report,report.contains("udp fixture-proxy"))
        assertTrue(report,report.contains("private fixture-direct"))
        assertTrue(report,report.contains("fallback fixture-proxy"))
        assertTrue(report,report.contains("domain fixture-proxy verified=13"))
        assertTrue(report,report.contains("v4 fixture-proxy"))
        assertTrue(report,report.contains("dns 192.0.2.42"))
        assertTrue(report,report.contains("dnswire 192.0.2.42"))
        assertFalse(report,report.contains("udp443 fixture-"))
        assertFalse(report,report.contains("v6 fixture-"))
    }
    @Test fun pausedRestartAndUnrelatedApp(){
        setup()
        val n=node("socks5://127.0.0.1:18480#暂停状态恢复")
        Store.change{VaultData(listOf(n),n.id)}
        device.executeShellCommand("am force-stop --user 0 app.darrio.fixture")
        Store.prefs.edit().putBoolean("paused",true).commit()
        try{
            // Drive the Android always-on entry point. No packet may be released on an automatic resume.
            cmd("android.net.VpnService")
            waitFor(Phase.BLOCKED)
            assertTrue(Store.state.value.active)
            assertTrue(Store.state.value.note.contains("恢复暂停"))
            assertTrue(Store.data.value.current!!.pinned.isEmpty())
            // The test process has its own UID, outside the VPN allow-list.
            Socket("10.0.2.2",18481).use{sock->
                sock.soTimeout=3500
                sock.getOutputStream().write("GET / HTTP/1.1\r\nHost: 10.0.2.2\r\nConnection: close\r\n\r\n".toByteArray())
                assertTrue(sock.getInputStream().bufferedReader().readText().endsWith("fixture-direct"))
            }
            cmd(GuardService.RESUME);waitFor(Phase.ONLINE)
            assertEquals("203.0.113.19",Store.data.value.current!!.pinned)
            assertFalse(Store.prefs.getBoolean("paused",true))
        }finally{
            if(Store.state.value.active) {
                cmd(GuardService.STOP);waitFor(Phase.WAIT_STOP)
                cmd(GuardService.CHECK);waitFor(Phase.OFF);Thread.sleep(350)
            }
        }
    }
    @Test fun workerLossIsBlockedAndRequiresReverification(){
        setup()
        val n=node("socks5://10.0.2.2:18480#内核退出测试")
        Store.change{VaultData(listOf(n),n.id)}
        device.executeShellCommand("am force-stop --user 0 app.darrio.fixture")
        fun child():Int {
            val info=ctx.getSystemService(android.app.ActivityManager::class.java)
                .runningAppProcesses.single{it.processName==ctx.packageName+":engine" && it.uid==android.os.Process.myUid()}
            require(info.pid>1 && info.pid!=android.os.Process.myPid())
            return info.pid
        }
        try{
            cmd(GuardService.CONNECT)
            waitFor(Phase.ONLINE,25)
            val before=child()
            val tag="worker"+SystemClock.elapsedRealtime()
            val begin=SystemClock.elapsedRealtime()
            // Only the instrumentation APK may simulate loss of its own debug worker.
            android.os.Process.killProcess(before)
            waitFor(Phase.BLOCKED)
            assertTrue(Store.state.value.note,Store.state.value.note.contains("网络内核异常退出"))
            val elapsed=SystemClock.elapsedRealtime()-begin
            assertTrue(Store.state.value.active && !Store.state.value.protected)
            probe(tag+"fail",true)
            assertTrue(Store.prefs.getBoolean("paused",false))
            assertEquals(Phase.BLOCKED,Store.state.value.phase)
            assertEquals(n.id,Store.data.value.selected)
            assertEquals("203.0.113.19",Store.data.value.current?.pinned)
            cmd(GuardService.RESUME)
            waitFor(Phase.ONLINE,25)
            assertNotEquals(before,child())
            assertFalse(Store.prefs.getBoolean("paused",true))
            probe(tag+"recovery")
            assertEquals(Phase.ONLINE,Store.state.value.phase)
            log("worker recovery OK blockedAfterMs=$elapsed")
        }finally{
            device.executeShellCommand("am force-stop --user 0 app.darrio.fixture")
            if(Store.state.value.active){
                cmd(GuardService.STOP);waitFor(Phase.WAIT_STOP)
                cmd(GuardService.CHECK);waitFor(Phase.OFF);Thread.sleep(350)
            }
        }
    }
    @Test fun systemRevocationStopsProtection(){
        setup()
        val n=node("socks5://10.0.2.2:18480#撤销测试")
        Store.change{VaultData(listOf(n),n.id)}
        device.executeShellCommand("am force-stop --user 0 app.darrio.fixture")
        val enable="appops set --user 0 app.darrio.fixture ACTIVATE_VPN "
        try{
            device.executeShellCommand(enable+"allow")
            assertNull(VpnService.prepare(ctx))
            cmd(GuardService.CONNECT)
            waitFor(Phase.ONLINE)
            device.executeShellCommand("am start --user 0 -n app.darrio.fixture/.ProbeActivity --es test take-consent")
            waitFor(Phase.LOST)
            Thread.sleep(850)
            assertFalse(Store.state.value.active)
            assertFalse(Store.state.value.protected)
            assertFalse(Store.prefs.getBoolean("wasActive",true))
            assertTrue(Store.prefs.getBoolean("paused",false))
            assertTrue(Store.state.value.note.contains("系统"))
        }finally{
            device.executeShellCommand("am force-stop --user 0 app.darrio.fixture")
            device.executeShellCommand(enable+"default")
            device.executeShellCommand("appops set --user 0 app.darrio.guard.dev ACTIVATE_VPN allow")
            VpnService.prepare(ctx)
            if(Store.state.value.active){
                cmd(GuardService.STOP);Thread.sleep(700)
                cmd(GuardService.CHECK);Thread.sleep(700)
            }
        }
    }
    @Test fun failedChangeKeepsSelection(){
        setup()
        val a=node("socks5://10.0.2.2:18480#已验证")
        val b=node("socks5://127.0.0.1:1#不可用")
        Store.change{VaultData(listOf(a,b),a.id)}
        device.executeShellCommand("am force-stop --user 0 app.darrio.fixture")
        try{
            cmd(GuardService.CONNECT);waitFor(Phase.ONLINE)
            cmd(GuardService.SWITCH,b.id);waitFor(Phase.WAIT_STOP)
            cmd(GuardService.CHECK);waitFor(Phase.BLOCKED)
            assertEquals(a.id,Store.data.value.selected)
            assertTrue(Store.state.value.active)
            cmd(GuardService.RESUME);waitFor(Phase.ONLINE)
            assertEquals(a.id,Store.state.value.node)
            cmd(GuardService.STOP);waitFor(Phase.WAIT_STOP)
            cmd(GuardService.CANCEL);waitFor(Phase.BLOCKED)
            assertFalse(Store.state.value.protected)
        }finally{
            cmd(GuardService.STOP);waitFor(Phase.WAIT_STOP);cmd(GuardService.CHECK);waitFor(Phase.OFF)
            Thread.sleep(350)
        }
    }
    @Test fun transfer(){
        setup()
        val n=node("socks5://127.0.0.1:18480#测试")
        Store.change{VaultData(listOf(n),n.id)}
        assertNull(VpnService.prepare(ctx))
        try{
            cmd(GuardService.CONNECT)
            waitFor(Phase.ONLINE)
            val tag="trial"+SystemClock.elapsedRealtime()+"bulk"
            device.executeShellCommand("am force-stop --user 0 app.darrio.fixture")
            device.executeShellCommand("am start --user 0 -W -n app.darrio.fixture/.ProbeActivity --es test $tag")
            val until=SystemClock.elapsedRealtime()+135000
            var text=""
            while(SystemClock.elapsedRealtime()<until){
                Thread.sleep(550)
                text=device.executeShellCommand("logcat -d -s DarrioProbe:I *:S").lines().filter{it.contains(tag)}.joinToString()
                if("bulk=" in text)break
            }
            log("Large transfer $text")
            assertTrue(text,"bulk=20/20" in text)
            assertTrue(Store.state.value.protected)
        }finally{
            device.executeShellCommand("am force-stop --user 0 app.darrio.fixture")
            cmd(GuardService.STOP);waitFor(Phase.WAIT_STOP);cmd(GuardService.CHECK);waitFor(Phase.OFF)
            Thread.sleep(300)
        }
    }
    @Test fun tunnel(){
        setup()
        val a=node("socks5://10.0.2.2:18480#固定出口")
        val b=node("http://10.0.2.2:18480#动态出口").copy(fixed=false)
        Store.change{VaultData(listOf(a,b),a.id)}
        assertTrue(Devices.installed(ctx))
        assertNull("VPN consent required",VpnService.prepare(ctx))
        val tag="trial"+SystemClock.elapsedRealtime()
        try {
            cmd(GuardService.CONNECT)
            waitFor(Phase.ONLINE)
            assertEquals("203.0.113.19",Store.data.value.current?.pinned)
            probe(tag+"up")
            control(1)
            waitFor(Phase.BLOCKED)
            assertTrue(Store.state.value.note,Store.state.value.note.contains("固定出口"))
            assertEquals("203.0.113.19",Store.data.value.current?.pinned)
            probe(tag+"hold",true)
            cmd(GuardService.SWITCH,b.id)
            waitFor(Phase.WAIT_STOP)
            cmd(GuardService.CHECK)
            Thread.sleep(550)
            assertEquals(Phase.WAIT_STOP,Store.state.value.phase)
            assertEquals(a.id,Store.data.value.selected)
            device.executeShellCommand("am force-stop --user 0 app.darrio.fixture")
            Thread.sleep(700)
            assertTrue(Devices.stopped(ctx)==true)
            cmd(GuardService.CHECK)
            waitFor(Phase.ONLINE)
            assertEquals(b.id,Store.data.value.selected)
            control(0);Thread.sleep(3700)
            assertEquals(Phase.ONLINE,Store.state.value.phase)
            assertEquals("203.0.113.19",Store.state.value.ip)
            control(2)
            waitFor(Phase.BLOCKED)
            control(0);cmd(GuardService.RESUME)
            waitFor(Phase.ONLINE)
            cmd(GuardService.HOLD)
            waitFor(Phase.BLOCKED)
            cmd(GuardService.STOP)
            waitFor(Phase.WAIT_STOP)
            cmd(GuardService.CHECK)
            waitFor(Phase.OFF)
            Thread.sleep(350)
        }finally{
            control(0)
            device.executeShellCommand("am force-stop --user 0 app.darrio.fixture")
            if(Store.state.value.active) {
                cmd(GuardService.STOP)
                Thread.sleep(600)
                cmd(GuardService.CHECK)
                Thread.sleep(600)
            }
        }
    }
}

