package app.darrio.guard

import android.content.ContentValues
import android.app.NotificationManager
import android.os.SystemClock
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MediaLab {
    private val app=InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun scanAndExport(){
        val data=app.assets.open("routing-v2.json").use {it.readBytes()}
        assertEquals(RULE_HASH,data.sha256())
        val m=QRCodeWriter().encode(String(data),BarcodeFormat.QR_CODE,1080,1080)
        val b=Bitmap.createBitmap(1080,1080,Bitmap.Config.ARGB_8888)
        for(y in 0 until 1080){
            val row=IntArray(1080){x->if(m[x,y])Color.BLACK else Color.WHITE}
            b.setPixels(row,0,1080,0,y,1080,1)
        }
        assertEquals(RULE_HASH,Qr.bitmap(b)!!.toByteArray().sha256())
        b.recycle()
        val img=Bitmap.createBitmap(256,200,Bitmap.Config.ARGB_8888)
        img.eraseColor(Color.BLUE)
        assertNull(Qr.bitmap(img));img.recycle()
    }
    @Test fun privateStorage(){
        runBlocking{Store.ready.await()}
        val test=Importer.link("socks://sample:private-value@10.0.2.2:18480#example")
        Store.change{VaultData().merge(listOf(test))}
        val saved=File(app.noBackupFilesDir,"vault.v1")
        assertFalse(saved.readBytes().toString(Charsets.ISO_8859_1).contains("private-value"))
        val encrypted=Backup.encode(Store.data.value,"abcd1234!_test".toCharArray())
        assertEquals(test.id,Backup.decode(encrypted,"abcd1234!_test".toCharArray()).current?.id)
        assertTrue(runCatching{Backup.decode(encrypted,"abcd1234?_test".toCharArray())}.isFailure)
        Store.change{VaultData()}
    }
    @Test fun notificationForNewImage(){
        require(BuildConfig.DEBUG && app.packageName.endsWith(".dev"))
        runBlocking{Store.ready.await()}
        val options=Store.options.value
        val manager=app.getSystemService(NotificationManager::class.java)
        assertTrue(Photos.location(app) && Photos.library(app) && Devices.notifications(app))
        val f=File(app.cacheDir,"notice-"+UUID.randomUUID()+".jpg")
        val bitmap=Bitmap.createBitmap(512,240,Bitmap.Config.ARGB_8888)
        f.outputStream().use{bitmap.compress(Bitmap.CompressFormat.JPEG,90,it)}
        bitmap.recycle()
        ExifInterface(f).apply{setLatLong(31.23,121.48);saveAttributes()}
        val resolver=app.contentResolver
        Store.save(options.copy(watchPhotos=true))
        Thread.sleep(750)
        val u=resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,ContentValues().apply{
            put(MediaStore.Images.Media.DISPLAY_NAME,f.name)
            put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg")
            if(Build.VERSION.SDK_INT>=29)put(MediaStore.Images.Media.IS_PENDING,1)
            else {
                @Suppress("DEPRECATION")
                val dir=android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES)
                dir.mkdirs()
                @Suppress("DEPRECATION")
                put(MediaStore.Images.Media.DATA,File(dir,f.name).absolutePath)
            }
        })!!
        val key=android.content.ContentUris.parseId(u).toInt()
        try{
            resolver.openOutputStream(u)!!.use{out->f.inputStream().use{it.copyTo(out)}}
            if(Build.VERSION.SDK_INT>=29)resolver.update(u,ContentValues().apply{put(MediaStore.Images.Media.IS_PENDING,0)},null,null)
            else resolver.notifyChange(u,null)
            val until=SystemClock.elapsedRealtime()+8500
            while(manager.activeNotifications.none{it.tag=="photo" && it.id==key} && SystemClock.elapsedRealtime()<until)Thread.sleep(150)
            val notification=manager.activeNotifications.firstOrNull{it.tag=="photo" && it.id==key}
            assertNotNull("missing notification",notification)
            assertTrue(notification!!.notification.extras.getCharSequence("android.text")!!.contains("中国大陆"))
            assertNotNull(notification.notification.contentIntent)
        }finally{
            Store.save(options)
            manager.cancel("photo",key)
            resolver.delete(u,null,null)
            f.delete()
        }
    }
    @Test fun sanitizePhoto(){
        require(BuildConfig.DEBUG)
        val image=Bitmap.createBitmap(620,305,Bitmap.Config.ARGB_8888)
        image.eraseColor(0xffcf6139.toInt())
        val dir=File(app.cacheDir,"fixtures").apply{mkdirs()}
        val f=File(dir,"lab-"+UUID.randomUUID()+".jpg")
        f.outputStream().use{image.compress(Bitmap.CompressFormat.JPEG,96,it)};image.recycle()
        ExifInterface(f).apply{
            setLatLong(31.2304,121.4737)
            setAttribute(ExifInterface.TAG_MODEL,"Darrio fixture")
            setAttribute(ExifInterface.TAG_MAKE,"Darrio")
            setAttribute(ExifInterface.TAG_USER_COMMENT,"not-for-sharing")
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL,"2025:11:13 18:33:40")
            setAttribute(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        val original=streamHash(f)
        val resolver=app.contentResolver
        val uri=if(Build.VERSION.SDK_INT<29)androidx.core.content.FileProvider.getUriForFile(app,"app.darrio.guard.dev.lab",f)
            else resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,ContentValues().apply{
            put(MediaStore.Images.Media.DISPLAY_NAME,f.name)
            put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg")
            if(Build.VERSION.SDK_INT>=29) put(MediaStore.Images.Media.IS_PENDING,1)
        })!!
        try{
            if(Build.VERSION.SDK_INT>=29)resolver.openOutputStream(uri)!!.use{out->f.inputStream().use{it.copyTo(out)}}
            val p=Photos.inspect(app,uri)
            assertTrue(p.gps);assertTrue(p.possibleMainland);assertTrue(p.equipment.contains("Darrio"))
            val copy=Photos.clean(app,p)
            val ex=ExifInterface(copy.clean!!)
            assertNull(ex.latLong)
            assertFalse(ex.hasAttribute(ExifInterface.TAG_MAKE))
            assertFalse(ex.hasAttribute(ExifInterface.TAG_MODEL))
            assertFalse(ex.hasAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
            assertFalse(ex.hasAttribute(ExifInterface.TAG_USER_COMMENT))
            val decoded=BitmapFactory.decodeFile(copy.clean!!.path)
            assertEquals(305,decoded.width);assertEquals(620,decoded.height)
            decoded.recycle()
            assertEquals(original,streamHash(f))
            assertEquals(original,resolver.openInputStream(uri)!!.use{it.readBytes().sha256()})
            copy.clean!!.delete()
        } finally{if(Build.VERSION.SDK_INT>=29)resolver.delete(uri,null,null);f.delete()}
    }
}

