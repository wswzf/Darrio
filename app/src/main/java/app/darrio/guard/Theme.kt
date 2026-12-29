@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package app.darrio.guard

import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalFocusManager

val Paper=Color(0xFFFBF8F2)
val Ink=Color(0xFF26231F)
val Terra=Color(0xFFB64725)
val Orange=Color(0xFFD66C48)
val Peach=Color(0xFFFBE8DB)
val Green=Color(0xFF23715F)
val LightColors=lightColorScheme(
    primary=Terra,onPrimary=Color.White,primaryContainer=Peach,onPrimaryContainer=Color(0xFF90371F),
    secondary=Green,onSecondary=Color.White,secondaryContainer=Color(0xFFDFF2E8),onSecondaryContainer=Color(0xFF155544),
    surface=Color(0xFFFFFEFC),surfaceContainer=Color(0xFFF1EDE7),surfaceContainerLow=Paper,surfaceContainerHigh=Color(0xFFF4F0E9),
    surfaceContainerHighest=Color(0xFFEFE9DF),onSurface=Ink,onSurfaceVariant=Color(0xFF736B62),background=Paper,onBackground=Ink,
    outlineVariant=Color(0xFFE8E1D7),outline=Color(0xFF9B9085),error=Color(0xFFAC332C),errorContainer=Color(0xFFFFE6E3))
val DarkColors=darkColorScheme(
    primary=Color(0xFFFFAA86),onPrimary=Color(0xFF441400),primaryContainer=Color(0xFF593422),onPrimaryContainer=Color(0xFFFFC7A9),
    secondary=Color(0xFF86D8BD),secondaryContainer=Color(0xFF173D35),onSecondaryContainer=Color(0xFFB8EEDD),
    background=Color(0xFF191816),onBackground=Color(0xFFF4EDE4),surface=Color(0xFF24221F),onSurface=Color(0xFFF4EDE4),
    surfaceContainer=Color(0xFF36322E),surfaceContainerLow=Color(0xFF1F1D1B),surfaceContainerHigh=Color(0xFF2D2B27),
    surfaceContainerHighest=Color(0xFF413B36),onSurfaceVariant=Color(0xFFC1B7AD),outlineVariant=Color(0xFF413C37),
    outline=Color(0xFF897D72),error=Color(0xFFFFB1A7),errorContainer=Color(0xFF50231E))
val colors:ColorScheme @Composable get()=MaterialTheme.colorScheme
val glyph get()=Icons.Outlined
val round=RoundedCornerShape(21.dp)
val mini=RoundedCornerShape(14.dp)

@Composable fun DarrioTheme(host:MainActivity,mode:Int,content:@Composable ()->Unit){
    val dark=mode==2 || mode==0 && isSystemInDarkTheme()
    DisposableEffect(dark){
        val system=if(dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT,android.graphics.Color.TRANSPARENT)
        host.enableEdgeToEdge(system,system)
        onDispose{}
    }
    MaterialTheme(colorScheme=if(dark)DarkColors else LightColors,content=content)
}
@Composable fun Glyph(image:ImageVector,desc:String?=null,color:Color=LocalContentColor.current,size:Int=22) {
    Icon(image,desc,Modifier.size(size.dp),tint=color)
}
@Composable fun TextLine(text:String,size:Int=15,bold:Boolean=false,tint:Color=colors.onSurface,modifier:Modifier=Modifier,limit:Int=Int.MAX_VALUE,align:TextAlign?=null){
    Text(text,modifier,color=tint,fontSize=size.sp,lineHeight=(size*1.42f).sp,fontWeight=if(bold)FontWeight.SemiBold else FontWeight.Normal,
        maxLines=limit,overflow=TextOverflow.Ellipsis,textAlign=align)
}
@Composable fun Muted(text:String,modifier:Modifier=Modifier,limit:Int=Int.MAX_VALUE)=TextLine(text,13,false,colors.onSurfaceVariant,modifier,limit)
@Composable fun Gap(h:Int=12)=Spacer(Modifier.height(h.dp))
@Composable fun Space(w:Int=10)=Spacer(Modifier.width(w.dp))
@Composable fun GroupTitle(title:String,extra:String="",onExtra:(()->Unit)?=null){
    Row(Modifier.fillMaxWidth().padding(start=3.dp,top=18.dp,bottom=9.dp),verticalAlignment=Alignment.CenterVertically) {
        TextLine(title,15,true,modifier=Modifier.weight(1f))
        if(extra.isNotEmpty()) TextLine(extra,13,onExtra!=null,if(onExtra!=null)colors.primary else colors.onSurfaceVariant,
            if(onExtra!=null)Modifier.clip(mini).clickable(onClick=onExtra).padding(6.dp) else Modifier)
    }
}
@Composable fun Panel(modifier:Modifier=Modifier,accent:Color=colors.surface,pad:Int=16,click:(()->Unit)?=null,content:@Composable ColumnScope.()->Unit){
    val mod=modifier.fillMaxWidth().clip(round).background(accent).border(1.dp,colors.outlineVariant.copy(alpha=.8f),round)
    Column((if(click==null)mod else mod.clickable(onClick=click)).padding(pad.dp),content=content)
}
@Composable fun Line(indent:Int=0){HorizontalDivider(Modifier.padding(start=indent.dp),.8.dp,color=colors.outlineVariant)}
@Composable fun Tag(text:String,tone:Color=colors.primary,fill:Color=tone.copy(.10f)) {
    Box(Modifier.clip(RoundedCornerShape(9.dp)).background(fill).padding(horizontal=9.dp,vertical=4.dp)){
        TextLine(text,12,true,tone,limit=1)
    }
}
@Composable fun Badge(icon:ImageVector,color:Color=colors.primary,background:Color=color.copy(alpha=.11f),size:Int=40){
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size*.33f).dp)).background(background),contentAlignment=Alignment.Center){
        Glyph(icon,color=color,size=(size*.54f).toInt())
    }
}
@Composable fun RowItem(icon:ImageVector,title:String,hint:String="",tint:Color=colors.primary,tail:(@Composable ()->Unit)?=null,click:(()->Unit)?=null){
    Row(Modifier.fillMaxWidth().then(if(click!=null)Modifier.clickable(onClick=click) else Modifier)
        .defaultMinSize(minHeight=62.dp).padding(horizontal=15.dp,vertical=13.dp),verticalAlignment=Alignment.CenterVertically){
        Badge(icon,tint,size=37)
        Space(13)
        Column(Modifier.weight(1f)){
            TextLine(title,15,true)
            if(hint.isNotBlank()){Gap(2);Muted(hint)}
        }
        if(tail!=null || click!=null)Space(7)
        if(tail!=null)tail() else if(click!=null)Glyph(glyph.ChevronRight,color=colors.outline,size=19)
    }
}
@Composable fun SwitchItem(icon:ImageVector,name:String,hint:String,value:Boolean,onChange:(Boolean)->Unit){
    RowItem(icon,name,hint,tail={Switch(checked=value,onCheckedChange=onChange)}){onChange(!value)}
}
@Composable fun Action(label:String,icon:ImageVector?=null,modifier:Modifier=Modifier,enabled:Boolean=true,secondary:Boolean=false,danger:Boolean=false,onClick:()->Unit){
    val tone=if(danger)colors.error else colors.primary
    Button(onClick=onClick,modifier=modifier.defaultMinSize(minHeight=50.dp),enabled=enabled,shape=RoundedCornerShape(16.dp),
        contentPadding=PaddingValues(horizontal=14.dp,vertical=11.dp),
        colors=ButtonDefaults.buttonColors(containerColor=if(secondary)tone.copy(.1f) else tone,
            contentColor=if(secondary)tone else if(danger)colors.onError else colors.onPrimary)){
        if(icon!=null){Glyph(icon,size=19);Space(7)}
        Text(label,fontSize=15.sp,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)
    }
}
@Composable fun Hint(text:String,warn:Boolean=false,icon:ImageVector=glyph.Info){
    val tone=if(warn)colors.primary else colors.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(vertical=9.dp,horizontal=2.dp),verticalAlignment=Alignment.Top) {
        Box(Modifier.padding(top=1.dp)){Glyph(icon,color=tone,size=17)}
        Space(7);TextLine(text,13,false,tone,Modifier.weight(1f))
    }
}
@Composable fun FormField(value:String,onChange:(String)->Unit,label:String,secret:Boolean=false,lines:Int=1,
                          type:KeyboardType=KeyboardType.Text,hint:String="",modifier:Modifier=Modifier) {
    var reveal by remember{mutableStateOf(false)}
    OutlinedTextField(value,onChange,label={Text(label)},shape=mini,singleLine=lines==1,minLines=lines,maxLines=if(lines>1)8 else 1,
        modifier=modifier.fillMaxWidth().padding(vertical=4.dp),
        keyboardOptions=KeyboardOptions(keyboardType=if(secret) KeyboardType.Password else type, autoCorrectEnabled=false),
        placeholder=if(hint.isNotBlank()) {{Text(hint,fontSize=13.sp)}} else null,
        visualTransformation=if(secret && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon=if(secret){{ IconButton(onClick={reveal=!reveal}){Glyph(if(reveal)glyph.VisibilityOff else glyph.Visibility,"切换显示")} }} else null)
}
@Composable fun Choice(options:List<String>,index:Int,select:(Int)->Unit) {
    Row(Modifier.fillMaxWidth().clip(mini).background(colors.surfaceContainer).padding(4.dp),horizontalArrangement=Arrangement.spacedBy(3.dp)){
        options.forEachIndexed{i,text->
            val on=i==index
            Box(Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if(on)colors.surface else Color.Transparent)
                .clickable{select(i)}.defaultMinSize(minHeight=41.dp).padding(horizontal=4.dp,vertical=7.dp),contentAlignment=Alignment.Center){
                TextLine(text,14,on,if(on)colors.primary else colors.onSurfaceVariant,align=TextAlign.Center)
            }
        }
    }
}
// Keep transient progress in the current window. A separate one-frame Dialog can
// stall RenderThread during dismiss on Android 15 when shares arrive in sequence.
internal val LocalSheetProgress = compositionLocalOf { "" }

@Composable fun Sheet(title:String,close:()->Unit,content:@Composable ColumnScope.()->Unit) {
    val message=LocalSheetProgress.current
    val busy=message.isNotEmpty()
    val saving by rememberUpdatedState(busy)
    val state=rememberModalBottomSheetState(skipPartiallyExpanded=true,
        confirmValueChange={it!=SheetValue.Hidden || !saving})
    ModalBottomSheet(onDismissRequest={if(!saving)close()},sheetState=state,
        containerColor=colors.surface,contentWindowInsets={WindowInsets.navigationBars},dragHandle=null) {
        Box(Modifier.fillMaxWidth().imePadding().heightIn(max=770.dp)) {
            val mask=if(busy)Modifier.clearAndSetSemantics{} else Modifier
            Column(mask.fillMaxWidth().padding(horizontal=21.dp)){
                Row(Modifier.fillMaxWidth().padding(top=12.dp,bottom=6.dp),verticalAlignment=Alignment.CenterVertically){
                    TextLine(title,21,true,modifier=Modifier.weight(1f))
                    IconButton(enabled=!busy,onClick=close){Glyph(glyph.Close,"关闭")}
                }
                Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=22.dp),content=content)
            }
            if(busy){
                val focus=LocalFocusManager.current
                var visible by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    focus.clearFocus(force=true)
                    kotlinx.coroutines.delay(180)
                    visible=true
                }
                // Block touches immediately, without flashing the progress indicator for fast jobs.
                Box(Modifier.matchParentSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while(true) awaitPointerEvent().changes.forEach{it.consume()}
                    }
                }.background(if(visible) colors.surface.copy(alpha=.89f) else Color.Transparent),
                    contentAlignment=Alignment.Center) {
                    if(visible) Row(Modifier.padding(18.dp).semantics{liveRegion=LiveRegionMode.Polite},
                        verticalAlignment=Alignment.CenterVertically){
                        CircularProgressIndicator(Modifier.size(22.dp),strokeWidth=2.dp)
                        Space(16);TextLine(message)
                    }
                }
            }
        }
    }
}
@Composable fun Confirm(title:String,text:String,ok:String="确认",cancel:()->Unit,approve:()->Unit){
    val progress=LocalSheetProgress.current
    val ready=progress.isEmpty()
    AlertDialog(onDismissRequest={if(ready)cancel()},containerColor=colors.surface,title={TextLine(title,20,true)},
        text={Column(Modifier.verticalScroll(rememberScrollState())){TextLine(text,15,tint=colors.onSurfaceVariant)}},
        dismissButton={TextButton(enabled=ready,onClick=cancel){Text("取消")}},confirmButton={TextButton(enabled=ready,onClick=approve){Text(if(ready)ok else progress)}})
}
@Composable fun Empty(icon:ImageVector,title:String,desc:String){
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=25.dp),horizontalAlignment=Alignment.CenterHorizontally){
        Badge(icon,size=56); Gap(14)
        TextLine(title,18,true,align=TextAlign.Center)
        Gap(5)
        TextLine(desc,14,tint=colors.onSurfaceVariant,align=TextAlign.Center)
    }
}

