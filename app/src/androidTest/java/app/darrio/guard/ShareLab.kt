package app.darrio.guard

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShareLab {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(inst)
    private fun tap(label:String){
        val element=device.wait(Until.findObject(By.text(label)),10000)
        assertNotNull("missing $label",element)
        element!!.click()
    }
    private fun send(what:String){
        device.executeShellCommand("am start --user 0 -W -f 0x18000000 -n app.darrio.fixture/.ProbeActivity --es test share-$what")
    }
    private fun confirm(label:String) {
        assertTrue(device.wait(Until.hasObject(By.text(label)),10000))
        val button=device.wait(Until.findObject(By.text("确认导入").clickable(true)),1400)
        if(button!=null)button.click() else {
            val options=device.findObjects(By.text("确认导入"))
            if(options.size<2)device.swipe(device.displayWidth/2,device.displayHeight*7/10,device.displayWidth/2,device.displayHeight/3,30)
            val visible=device.findObjects(By.text("确认导入"))
            assertTrue("confirmation button missing",visible.size>=1)
            visible.last().click()
        }
        assertTrue("no node list",device.wait(Until.hasObject(By.text("我的节点")),8000))
    }
    @Test fun coldShareAfterLostConnection(){
        require(BuildConfig.DEBUG && inst.targetContext.packageName.endsWith(".dev"))
        runBlocking{Store.ready.await()}
        val initial=Store.state.value
        require(!initial.active)
        try{
            Store.state.value=Connection(Phase.LOST,"模拟上次连接中断")
            device.pressHome()
            send("qr")
            assertTrue("cold share dismissed",device.wait(Until.hasObject(By.text("识别节点二维码")),7000))
            tap("识别节点二维码")
            assertTrue(device.wait(Until.hasObject(By.text("QRSample")),7000))
            device.pressBack()
        } finally {
            Store.state.value=initial
            device.pressHome()
        }
    }
    @Test fun refusesUngrantableContent(){
        require(BuildConfig.DEBUG && inst.targetContext.packageName.endsWith(".dev"))
        runBlocking{Store.ready.await()}
        val prev=Store.data.value
        send("denied")
        assertTrue(device.wait(Until.hasObject(By.pkg(inst.targetContext.packageName)),9000))
        Thread.sleep(1100)
        assertFalse(device.hasObject(By.text("读取节点配置")))
        assertEquals(prev,Store.data.value)
    }
    @Test fun imageAndFile(){
        require(BuildConfig.DEBUG && inst.targetContext.packageName.endsWith(".dev"))
        runBlocking{Store.ready.await()}
        Store.change {VaultData()}
        send("qr")
        tap("识别节点二维码")
        confirm("QRSample")
        assertEquals(1,Store.data.value.nodes.size)
        send("file")
        tap("读取节点配置")
        confirm("FileSample")
        assertEquals(2,Store.data.value.nodes.size)
        assertEquals("QRSample",Store.data.value.current!!.title)
        Store.change {VaultData()}
    }
}
