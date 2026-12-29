package app.darrio.guard

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Cross-package user-interface verification. Only the separate test APK contains this class. */
@RunWith(AndroidJUnit4::class)
class ReleaseLab {
    private val inst=InstrumentationRegistry.getInstrumentation()
    private val device=UiDevice.getInstance(inst)
    private val production="app.darrio.guard"
    private fun find(label:String,timeout:Long=15000L):UiObject2{
        val q=By.text(label).pkg(production)
        val found=device.wait(Until.findObject(q),timeout)
        if(found!=null)return found
        throw AssertionError("release: missing $label in "+device.currentPackageName)
    }
    private fun tap(label:String){find(label).click();Thread.sleep(480)}
    private fun back(){device.pressBack();Thread.sleep(520)}
    private fun deliver(name:String) {
        device.executeShellCommand("am start --user 0 -f 0x18000000 -n app.darrio.fixture/.ProbeActivity --es test share-$name-release")
    }
    private fun launch(){
        device.executeShellCommand("am start --user 0 -W -n $production/.MainActivity")
        find("概览",24000)
    }
    private fun accept(name:String){
        find(name)
        val button=device.wait(Until.findObject(By.text("确认导入").pkg(production).clickable(true)),800)
        if(button!=null)button.click()
        else{
            if(device.findObjects(By.text("确认导入")).size<2)
                device.swipe(device.displayWidth/2,device.displayHeight*7/10,device.displayWidth/2,device.displayHeight/3,30)
            val options=device.findObjects(By.text("确认导入").pkg(production))
            assertTrue("import confirmation not visible",options.size>=2)
            options.last().click()
        }
        find("我的节点")
        Thread.sleep(450)
    }
    @Test fun signedReleaseImportAndRestart(){
        require(BuildConfig.DEBUG && inst.targetContext.packageName.endsWith(".dev"))
        require(device.executeShellCommand("getprop ro.kernel.qemu").trim()=="1" ||
            device.executeShellCommand("getprop ro.boot.qemu").trim()=="1")
        require(device.executeShellCommand("pm list packages --user 0 com.anthropic.claude").isBlank())
        launch()
        tap("节点")
        device.wait(Until.findObject(By.desc("添加节点").pkg(production)),5000)!!.click()
        tap("相机扫码")
        find("从相册选择照片或截图")
        back()
        val usePhoto=InstrumentationRegistry.getArguments().getString("useSourcePhoto")=="1"
        deliver(if(usePhoto)"photo-qr" else "original-qr")
        tap("识别节点二维码")
        find("原始分流规则")
        find("原文一致")
        back()
        for((mode,title) in listOf("yaml" to "YamlSample","json" to "JsonSample","qr" to "QRSample")){
            deliver(mode)
            tap(if(mode=="qr")"识别节点二维码" else "读取节点配置")
            accept(title)
        }
        tap("概览")
        find("YamlSample")
        find("设置使用空间")
        device.executeShellCommand("am force-stop --user 0 $production")
        launch()
        find("YamlSample")
        tap("节点")
        find("全部 3")
        find("JsonSample")
        tap("JsonSample")
        find("切换到「JsonSample」？")
        tap("选中节点")
        tap("概览")
        find("JsonSample")
        tap("设置使用空间")
        find("当前空间未安装或未启用 Claude")
        back()
        device.pressHome()
    }
}

