package app.darrio.guard

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

@Composable fun Gallery(ui:Hub){
    val host=ui.host
    val items=ui.collection
    val selected=items.filter {it.clean!=null}
    val ready=items.filter{it.clean==null && it.width>0}
    val watch by Store.options.collectAsState()
    var save by remember{mutableStateOf<Photo?>(null)}
    val oldSave=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/*")){uri->
        if(uri!=null)save?.clean?.let{f->
            ui.job("正在保存图片",{
                val output=host.contentResolver.openOutputStream(uri)?:issue("无法写入所选位置")
                output.use{o->f.inputStream().use{it.copyTo(o)}}
            }){ui.say("副本已保存")}
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(Photos.MAX_COUNT)){if(it.isNotEmpty())ui.inspect(it)}
    val file=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){if(it.isNotEmpty())ui.inspect(it)}
    val location=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){ok->
        if(ok && items.isNotEmpty())ui.inspect(items.map{it.uri}) else if(!ok)ui.say("原图定位可能被隐藏，仍可生成清理副本")
    }
    val send:(Boolean)->Unit={direct->
        runCatching{Photos.share(host,selected,direct)}.onFailure{ui.say((it as? UserIssue)?.reason ?: "没有可用的分享应用")}
    }
    if(items.isEmpty()){
        Panel{
            Empty(glyph.AddPhotoAlternate,"分享前，先检查照片","查看位置、设备和拍摄时间。仅在手机中处理，原图保持不变。")
            Action("从相册选择",glyph.PhotoLibrary,Modifier.fillMaxWidth()){
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            Gap(9)
            Action("从文件选择",glyph.FolderOpen,Modifier.fillMaxWidth(),secondary=true){file.launch(arrayOf("image/*"))}
        }
        GroupTitle("隐私选项")
        Panel(pad=0){
            RowItem(glyph.NotificationsNone,"新照片定位提醒",if(watch.watchPhotos && Photos.library(host) && Photos.location(host))"已选择 · 运行期间检查新增照片" else "默认关闭 · 需要相册与定位元数据权限",colors.secondary){ui.show(Window.WATCH)}
            Line(63)
            RowItem(glyph.Share,"从其他应用分享","在相册中选择照片，分享给 Darrio"){ui.show(Window.ALBUM)}
        }
        Hint("只处理主动选择或分享的图片。直接在 Claude 中添加的照片不会经过这里。")
    }else{
        Row(verticalAlignment=Alignment.CenterVertically){
            TextLine("已选择 "+items.size+" 张",17,true,modifier=Modifier.weight(1f))
            TextButton(onClick={ui.collection=emptyList()}){Text("清空列表")}
        }
        if(items.any {it.hidden} && !Photos.location(host) && selected.isEmpty()){
            Panel{
                Muted("系统可能隐藏定位信息。即使不授权，也可以生成去除元数据的副本。")
                TextButton(onClick={location.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)}){Text("允许读取原图位置")}
            }
            Gap(9)
        }
        items.forEachIndexed{index,p->
            Panel {
                Row(verticalAlignment=Alignment.CenterVertically){
                    if(p.thumb!=null)Image(p.thumb.asImageBitmap(),"图片 "+(index+1),Modifier.size(73.dp).clip(mini),contentScale=ContentScale.Crop)
                    else Badge(glyph.BrokenImage)
                    Space(12)
                    Column(Modifier.weight(1f)){
                        TextLine(p.label,15,true,if(p.clean!=null)colors.secondary else if(p.gps||p.failure.isNotBlank())colors.error else colors.onSurface)
                        if(p.width>0)Muted(p.width.toString()+" × "+p.height)
                        if(p.equipment.isNotEmpty())Muted("原图设备  "+p.equipment,limit=2)
                        if(p.time.isNotEmpty())Muted("原图时间  "+p.time)
                        if(p.other)Muted("原图含附加说明")
                        if(p.scaled)Muted("高分辨率图片已等比缩小")
                        if(p.failure.isNotBlank())Hint(p.failure,true)
                    }
                    IconButton(onClick={ui.collection=items-p}){Glyph(glyph.Close,"移除此照片",colors.outline,18)}
                }
                if(p.clean!=null && Build.VERSION.SDK_INT<29){
                    TextButton(onClick={save=p;oldSave.launch(p.clean.name)}){Text("另存此副本")}
                }
            }
            Gap(8)
        }
        if(ready.isNotEmpty()){
            Action("清理并复检 "+ready.size+" 张照片",glyph.AutoAwesome,Modifier.fillMaxWidth()){
                ui.job("正在生成副本并复检",{
                    items.map{p->if(p !in ready)p else try {Photos.clean(host,p)}
                    catch(e:Exception){p.copy(failure=(e as? UserIssue)?.reason ?: "清理失败，请重新选择原图")}}
                }){ui.collection=it}
            }
        }
        if(selected.isNotEmpty()){
            Gap(6)
            TextLine("已复检 "+selected.size+" 张副本",15,true)
            Gap(9)
            Action("将副本发给 Claude",glyph.Send,Modifier.fillMaxWidth()){send(true)}
            Gap(8)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                if(Build.VERSION.SDK_INT>=29)Action("保存到相册",glyph.Download,Modifier.weight(1f),secondary=true){
                    ui.job("正在保存副本",{
                        selected.count{runCatching{Photos.save(host,it)}.isSuccess}
                    }){ui.say("已保存 $it / "+selected.size+" 张至相册 Darrio")}
                }
                Action("系统分享",glyph.Share,Modifier.weight(1f),secondary=true){send(false)}
            }
        }
        Hint("不含原图元数据的静态副本可能有轻微画质变化。画面里可见的文字、人物和地标不会被遮挡。")
    }
}
@Composable fun PhotoDialogs(ui:Hub){
    val host=ui.host
    val o by Store.options.collectAsState()
    val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val allowed=Photos.library(host) && Photos.location(host) && Devices.notifications(host)
        Store.save(o.copy(watchPhotos=allowed))
        ui.say(if(allowed)"已启用可访问照片的定位提醒" else "权限不足，仍可手动分享图片进行检查")
        ui.close()
    }
    when(ui.dialog) {
        Window.PHOTO_IN -> Sheet("收到 "+ui.incoming.size+" 张图片",ui::close) {
            RowItem(glyph.ImageSearch,"检查照片隐私","检查位置和拍摄信息，生成副本"){ui.inspect(ui.incoming)}
            RowItem(glyph.QrCodeScanner,"识别节点二维码","识别第一张图片中的二维码",colors.secondary){ui.qr(ui.incoming.first())}
        }
        Window.WATCH ->Sheet("新照片定位提醒",ui::close){
            TextLine("开启后，仅在 Darrio 进程运行期间，读取系统允许访问的新照片元数据。发现位置时通过本机通知提醒你。")
            Hint("部分相册访问权限只能检查获准的照片。系统休眠、权限撤销或隐藏定位信息都可能导致漏报。")
            Action(if(o.watchPhotos)"关闭提醒" else "授权并开启",glyph.NotificationsNone,Modifier.fillMaxWidth()){
                if(o.watchPhotos){Store.save(o.copy(watchPhotos=false));ui.close()}
                else {
                    val list=mutableListOf<String>()
                    if(Build.VERSION.SDK_INT>=33)list.addAll(listOf(Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.POST_NOTIFICATIONS))
                    else list.add(Manifest.permission.READ_EXTERNAL_STORAGE)
                    if(Build.VERSION.SDK_INT>=34)list.add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                    if(Build.VERSION.SDK_INT>=29)list.add(Manifest.permission.ACCESS_MEDIA_LOCATION)
                    ask.launch(list.toTypedArray())
                }
            }
            TextButton(onClick={Devices.launch(host,Devices.ownDetails(host))}){Text("查看应用权限")}
        }
        Window.ALBUM ->Sheet("照片处理说明",ui::close){
            TextLine("在系统相册中点分享，选择 Darrio，然后选择「检查照片隐私」。也可以直接从本页选择照片。")
            Gap()
            Muted("位置判断使用文档指定的经纬度矩形，只代表可能范围，不能准确判断国界。未读取到位置时仍可清理。")
            Gap()
            Muted("应用先按方向还原像素，再重新编码为静态 JPEG 或 PNG，并检查生成文件中的常见元数据。动图只保留静态帧。过大的照片会等比缩小。")
            Gap()
            Muted("分享使用临时副本。超过一天的缓存会在下次启动时清理。工作资料间能否分享由系统策略决定。")
        }
        else->Unit
    }
}

