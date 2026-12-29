package app.darrio.guard

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object Qr {
    private fun read(src:LuminanceSource,deep:Boolean):String?{
        val hints=mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8")
        val reader=QRCodeReader()
        fun once(source:LuminanceSource,global:Boolean=false):String? = try {
            reader.decode(BinaryBitmap(if(global)GlobalHistogramBinarizer(source) else HybridBinarizer(source)),hints).text?.trim()
        } catch(_:Exception){null} finally {reader.reset()}
        return once(src) ?: if(!deep)null else once(src,true) ?: once(src.invert())
    }
    fun bitmap(bmp:Bitmap):String? {
        val w=bmp.width;val h=bmp.height
        val data=IntArray(w*h)
        bmp.getPixels(data,0,w,0,0,w,h)
        val src=RGBLuminanceSource(w,h,data)
        read(src,true)?.let{return it}
        val m=minOf(w,h)
        for(side in listOf(m,m*3/4,m/2)) {
            for(top in listOf(0,(h-side)/2,h-side)) {
                val crop=src.crop((w-side)/2,top,side,side)
                read(crop,true)?.let{return it}
            }
        }
        return null
    }
    fun decodeImage(c:Context,u:Uri):String {
        val bmp=Photos.decode(c,u,5_000_000)
        return try { bitmap(bmp) ?: issue("未识别到二维码，请选择更清晰的原图或粘贴链接") }
        finally {bmp.recycle()}
    }
    fun frame(image:ImageProxy):String? {
        val p=image.planes.first()
        val bytes=ByteArray(p.buffer.remaining()).also{p.buffer.get(it)}
        if(p.pixelStride!=1 || bytes.size<(image.height-1)*p.rowStride+image.width)return null
        return read(PlanarYUVLuminanceSource(bytes,p.rowStride,image.height,0,0,image.width,image.height,false),false)
    }
}

@Composable fun CameraPanel(ui:Hub,pick:()->Unit) {
    val host=ui.host
    var allowed by remember{mutableStateOf(Photos.can(host,Manifest.permission.CAMERA))}
    var requested by remember{mutableStateOf(false)}
    var err by remember{mutableStateOf(false)}
    val auth=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){allowed=it;requested=true}
    LaunchedEffect(host.tick.value){allowed=Photos.can(host,Manifest.permission.CAMERA)}
    if(!allowed || err){
        Empty(glyph.QrCodeScanner,if(err)"暂时无法使用相机" else "相机仅用于识别节点",
            "图像在本机处理。也可以直接选取截图，无需相机权限。")
        if(!err) Action(if(requested)"前往系统授权" else "允许使用相机",glyph.CameraAlt,Modifier.fillMaxWidth()){
            if(requested)Devices.launch(host,Devices.ownDetails(host)) else auth.launch(Manifest.permission.CAMERA)
        }
    }else {
        val worker=remember{Executors.newSingleThreadExecutor()}
        val found=remember{AtomicBoolean(false)}
        val active=remember{AtomicBoolean(true)}
        val view=remember{PreviewView(host).apply{implementationMode=PreviewView.ImplementationMode.COMPATIBLE}}
        DisposableEffect(Unit){
            val future=ProcessCameraProvider.getInstance(host)
            val main=ContextCompat.getMainExecutor(host)
            var provider:ProcessCameraProvider?=null
            future.addListener({
                if(active.get())runCatching {
                    val p=future.get()
                    provider=p
                    val preview=Preview.Builder().build().apply{setSurfaceProvider(view.surfaceProvider)}
                    @Suppress("DEPRECATION")
                    val analyzer=ImageAnalysis.Builder().setTargetResolution(Size(1600,1200))
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                    analyzer.setAnalyzer(worker){frame->
                        try{
                            if(!found.get() && active.get()){
                                val content=runCatching{Qr.frame(frame)}.getOrNull()
                                if(!content.isNullOrBlank() && found.compareAndSet(false,true))main.execute {
                                    if(active.get()){ui.close();ui.importText(content)}
                                }
                            }
                        }finally{frame.close()}
                    }
                    val lens=if(p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                    p.bindToLifecycle(host,lens,preview,analyzer)
                }.onFailure{err=true}
            },main)
            onDispose{ active.set(false);provider?.unbindAll();worker.shutdown() }
        }
        AndroidView({view},Modifier.fillMaxWidth().aspectRatio(1f).clip(round).background(Color.Black))
        Hint("将二维码完整放入取景框。识别后会先显示预览。")
    }
    Gap(9)
    Action("从相册选择照片或截图",glyph.PhotoLibrary,Modifier.fillMaxWidth(),secondary=true,onClick=pick)
}

