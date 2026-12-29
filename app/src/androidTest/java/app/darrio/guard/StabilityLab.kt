package app.darrio.guard

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Additional checks against the local test TLS server. No credentials or real relay are used. */
@RunWith(AndroidJUnit4::class)
class StabilityLab {
    @Test fun repeatedTlsChecks() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(inst)
        val ctx = inst.targetContext
        require(BuildConfig.DEBUG && ctx.packageName.endsWith(".dev"))
        require(device.executeShellCommand("getprop ro.kernel.qemu").trim()=="1" ||
            device.executeShellCommand("getprop ro.boot.qemu").trim()=="1")
        val failed = mutableListOf<String>()
        for (host in listOf("10.0.2.2", "127.0.0.1")) {
            var passed = 0
            Engine(ctx, Importer.link("socks5://$host:18480#Local")).use { client ->
                client.start(null)
                repeat(50) { index ->
                    try {
                        val ip = client.ip("https://health.darrio.test/ip")
                        if (ip == "203.0.113.19") passed++ else failed += "$host/$index response"
                    } catch (e:Exception) {
                        failed += "$host/$index " + e.javaClass.simpleName
                    }
                }
            }
            Log.i("DarrioLab", "TLS repeated $host $passed/50")
        }
        assertEquals(failed.take(10).joinToString(), 0, failed.size)
    }
}
