package app.darrio.guard

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.UUID

data class Photo(
    val uri:Uri, val width:Int=0, val height:Int=0,
    val gps:Boolean=false, val possibleMainland:Boolean=false, val hidden:Boolean=false,
    val equipment:String="", val time:String="", val other:Boolean=false, val thumb:Bitmap?=null,
    val clean:File?=null, val scaled:Boolean=false, val failure:String=""
) {
    val label get()=when{
        clean!=null -> "副本复检通过"
        failure.isNotBlank() -> "处理失败"
        possibleMainland -> "含定位 · 可能位于中国大陆"
        gps -> "含地理位置"
        hidden -> "无法确认原图定位"
        else -> "未读到定位"
    }
    val mime get()=if(clean?.extension=="png") "image/png" else "image/jpeg"
}

object Photos {
    const val MAX_COUNT=20
    fun can(c:Context,permission:String)=ContextCompat.checkSelfPermission(c,permission)==PackageManager.PERMISSION_GRANTED
    fun location(c:Context)=Build.VERSION.SDK_INT<29 || can(c,Manifest.permission.ACCESS_MEDIA_LOCATION)
    fun library(c:Context)=if(Build.VERSION.SDK_INT>=33) can(c,Manifest.permission.READ_MEDIA_IMAGES) ||
        (Build.VERSION.SDK_INT>=34 && can(c,Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
        else can(c,Manifest.permission.READ_EXTERNAL_STORAGE)
    fun allowed(c:Context,uri:Uri):Boolean =
        uri.scheme=="content" && !uri.authority.isNullOrBlank() &&
            !uri.authority.orEmpty().substringAfterLast('@').equals(c.packageName+".clean",true)
    fun input(c:Context,uri:Uri):InputStream {
        demand(allowed(c,uri),"仅支持系统分享或选择的文件")
        return c.contentResolver.openInputStream(uri) ?: issue("文件已失效，请重新选择")
    }
    private fun info(c:Context,u:Uri):Pair<ExifInterface?,Boolean> {
        if(Build.VERSION.SDK_INT>=29 && location(c) && u.authority=="media"){
            runCatching{ input(c,MediaStore.setRequireOriginal(u)).use{ExifInterface(it)} }.getOrNull()?.let{return it to false}
        }
        val ex=runCatching{input(c,u).use{ExifInterface(it)}}.getOrNull()
        return ex to (Build.VERSION.SDK_INT>=29 || ex==null)
    }
    private fun size(c:Context,u:Uri):BitmapFactory.Options {
        val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        input(c,u).use {BitmapFactory.decodeStream(it,null,opts)}
        demand(opts.outWidth>0 && opts.outHeight>0,"不支持的图片格式")
        return opts
    }
    fun decode(c:Context,u:Uri,pixels:Int,ex:ExifInterface?=null):Bitmap {
        val opts=size(c,u)
        var scale=1
        while(opts.outWidth.toLong()*opts.outHeight/(scale.toLong()*scale)>pixels ||
            maxOf(opts.outWidth,opts.outHeight)/scale>12000)scale*=2
        val options=BitmapFactory.Options().apply{inSampleSize=scale;inPreferredConfig=Bitmap.Config.ARGB_8888}
        val bmp=input(c,u).use{BitmapFactory.decodeStream(it,null,options)} ?: issue("无法解码该图片")
        val m=Matrix()
        if(ex?.isFlipped==true)m.postScale(-1f,1f)
        m.postRotate((ex?.rotationDegrees ?: 0).toFloat())
        if(m.isIdentity)return bmp
        return Bitmap.createBitmap(bmp,0,0,bmp.width,bmp.height,m,true).also{if(it!==bmp)bmp.recycle()}
    }
    fun inspect(c:Context,u:Uri,preview:Boolean=true):Photo {
        val (ex,hidden)=info(c,u)
        val pos=ex?.latLong
        val coords=pos!=null || ex?.hasAttribute(ExifInterface.TAG_GPS_LATITUDE)==true || ex?.hasAttribute(ExifInterface.TAG_GPS_LONGITUDE)==true
        val maybe=pos!=null && pos[0] in 18.0..53.6 && pos[1] in 73.5..135.1
        val dims=size(c,u)
        val model=listOf(ExifInterface.TAG_MAKE,ExifInterface.TAG_MODEL).mapNotNull {ex?.getAttribute(it)?.cleanTitle()}.joinToString(" ")
        return Photo(u,dims.outWidth,dims.outHeight,coords,maybe,hidden&&!coords,model,
            (ex?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: ex?.getAttribute(ExifInterface.TAG_DATETIME)).orEmpty().take(28),
            ex?.hasAttribute(ExifInterface.TAG_XMP)==true || ex?.hasAttribute(ExifInterface.TAG_USER_COMMENT)==true,
            if(preview)decode(c,u,60_000,ex) else null)
    }
    fun clean(c:Context,item:Photo):Photo{
        val orig=info(c,item.uri).first
        val max=(Runtime.getRuntime().maxMemory()/20).coerceIn(2_000_000,20_000_000).toInt()
        val bmp=decode(c,item.uri,max,orig)
        val alpha=bmp.hasAlpha()
        val dir=File(c.cacheDir,"clean").apply {mkdirs()}
        val name="Darrio-"+UUID.randomUUID().toString().take(10)+(if(alpha)".png" else ".jpg")
        val f=File(dir,name)
        try {
            f.outputStream().use{ demand(bmp.compress(if(alpha)Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG,96,it),"生成图片失败") }
            val ex=ExifInterface(f)
            demand(ex.latLong==null && listOf(ExifInterface.TAG_XMP,ExifInterface.TAG_MODEL,ExifInterface.TAG_MAKE,
                ExifInterface.TAG_GPS_LATITUDE,ExifInterface.TAG_GPS_LONGITUDE,ExifInterface.TAG_DATETIME,
                ExifInterface.TAG_DATETIME_ORIGINAL,ExifInterface.TAG_USER_COMMENT,ExifInterface.TAG_MAKER_NOTE)
                .none {ex.hasAttribute(it)} && noMetadata(f,alpha),"副本未通过元数据复检，已拦截")
            return item.copy(clean=f,scaled=bmp.width.toLong()*bmp.height<item.width.toLong()*item.height,failure="")
        }catch(t:Throwable){f.delete();throw t}
        finally{bmp.recycle()}
    }
    private fun noMetadata(f:File,png:Boolean):Boolean=RandomAccessFile(f,"r").use{file->
        if(png){
            file.seek(8)
            while(file.filePointer<file.length()){
                val len=file.readInt()
                val name=ByteArray(4).also{file.readFully(it)}.toString(Charsets.US_ASCII)
                if(name in listOf("eXIf","tEXt","iTXt","zTXt","tIME"))return@use false
                if(name=="IEND")return@use true
                if(len<0 || file.filePointer+len+4>file.length())return@use false
                file.seek(file.filePointer+len+4)
            }
        }else{
            if(file.readUnsignedShort()!=0xffd8)return@use false
            while(file.filePointer<file.length()){
                val marker=file.readUnsignedShort()
                if(marker==0xffda)return@use true
                if(marker in setOf(0xffe1,0xffed,0xfffe))return@use false
                val len=file.readUnsignedShort()
                if(len<2)return@use false
                file.seek(file.filePointer+len-2)
            }
        }
        false
    }
    fun share(c:Context,photos:List<Photo>,direct:Boolean) {
        demand(photos.isNotEmpty() && photos.all{it.clean?.isFile==true},"仅允许分享已复检的副本")
        if(direct)demand(Store.state.value.protected,"请先完成网络验证")
        val uris=ArrayList(photos.map {FileProvider.getUriForFile(c,c.packageName+".clean",it.clean!!)})
        val i=Intent(if(uris.size==1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply{
            type=if(uris.size==1)photos.first().mime else "image/*"
            if(uris.size==1)putExtra(Intent.EXTRA_STREAM,uris.first()) else putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris)
            clipData=ClipData.newUri(c.contentResolver,"Darrio",uris.first()).apply{uris.drop(1).forEach{addItem(ClipData.Item(it))}}
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if(direct)setPackage(CLAUDE)
        }
        if(direct && i.resolveActivity(c.packageManager)==null)issue("Claude 未提供该分享入口，请保存副本后手动选择")
        c.startActivity(if(direct)i else Intent.createChooser(i,"分享清理后的副本"))
    }
    fun save(c:Context,p:Photo) {
        val f=p.clean ?: issue("请先清理照片")
        if(Build.VERSION.SDK_INT<29)issue("请用系统文件选择器保存")
        val resolver=c.contentResolver
        val values=ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME,f.name)
            put(MediaStore.Images.Media.MIME_TYPE,p.mime)
            put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/Darrio")
            put(MediaStore.Images.Media.IS_PENDING,1)
        }
        val at=resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values) ?:issue("保存失败")
        try {
            val stream=resolver.openOutputStream(at) ?: issue("存储空间不可用")
            stream.use{out->f.inputStream().use {it.copyTo(out)}}
            values.clear();values.put(MediaStore.Images.Media.IS_PENDING,0)
            demand(resolver.update(at,values,null,null)>0,"保存失败")
        }catch(t:Throwable){resolver.delete(at,null,null);throw t}
    }
}

class PhotoReviewActivity:android.app.Activity() {
    override fun onCreate(state:android.os.Bundle?){
        super.onCreate(state)
        val id=intent.getLongExtra("photo",-1L)
        if(id>0L && Store.options.value.watchPhotos && Photos.library(this)){
            PhotoWatch.review.value=ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,id)
        }
        startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}
object PhotoWatch {
    val review=kotlinx.coroutines.flow.MutableStateFlow<Uri?>(null)
    private val root=MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    @Volatile private var watching=false
    @Volatile private var generation=0L
    private val readLock=Any()
    private var scan:Job?=null
    private var newest=0L
    private val observer=object:ContentObserver(Handler(Looper.getMainLooper())){
        override fun onChange(selfChange:Boolean)=synchronized(this@PhotoWatch){
            if(!watching)return@synchronized
            val id=generation
            scan?.cancel()
            scan=Store.scope.launch{delay(950);runCatching{retrieve(false,id)}}
        }
    }
    @Synchronized fun sync(){
        val c=Store.app
        val enable=Store.options.value.watchPhotos && Photos.library(c) && Photos.location(c) && Devices.notifications(c)
        if(enable==watching)return
        val id=++generation
        if(enable){
            runCatching{
                c.contentResolver.registerContentObserver(root,true,observer)
                watching=true
                Store.scope.launch{runCatching{retrieve(true,id)}}
            }
        }else{
            runCatching{c.contentResolver.unregisterContentObserver(observer)}
            scan?.cancel();watching=false
            review.value=null
        }
    }
    // Metadata reads can involve remote document providers. Never hold the UI lifecycle lock here.
    private fun retrieve(init:Boolean,session:Long):Unit=synchronized(readLock) {
        val c=Store.app
        if(!watching || session!=generation)return@synchronized
        c.contentResolver.query(root,arrayOf("_id"),if(Build.VERSION.SDK_INT>=29)"is_pending=0" else null,null,"_id DESC")?.use {cursor->
            if(init)newest=0L
            var max=newest
            var left=24
            while(watching && session==generation && cursor.moveToNext() && left-->0){
                val id=cursor.getLong(0)
                if(id<=newest)break
                max=maxOf(max,id)
                if(init)break
                val uri=ContentUris.withAppendedId(root,id)
                val photo=runCatching{Photos.inspect(c,uri,false)}.getOrNull()?:continue
                if(photo.gps && watching && session==generation) {
                    val intent=Intent(c,PhotoReviewActivity::class.java).putExtra("photo",id)
                    val pending=PendingIntent.getActivity(c,id.toInt(),intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    val note=NotificationCompat.Builder(c,"alert").setSmallIcon(R.drawable.ic_status).setAutoCancel(true)
                        .setContentTitle("新照片包含位置").setContentText(if(photo.possibleMainland)"可能位于中国大陆，点此清理副本" else "点此检查并清理副本")
                        .setContentIntent(pending).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
                    c.getSystemService(NotificationManager::class.java).notify("photo",id.toInt(),note)
                }
            }
            if(watching && session==generation)newest=max
        }
        Unit
    }
}

