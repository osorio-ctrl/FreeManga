package com.osorio.freemanga

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class SearchEntry(val query:String,val count:Int,val last:Long)
internal class SearchHistory(context:Context){
    private val prefs=context.getSharedPreferences("confirmed-searches",0)
    var entries by mutableStateOf(read())
        private set
    private fun read():List<SearchEntry> = runCatching{
        val a=JSONArray(prefs.getString("entries","[]"))
        (0 until a.length()).map{val x=a.getJSONObject(it);SearchEntry(x.getString("q"),x.getInt("count"),x.getLong("last"))}
    }.getOrDefault(emptyList())
    fun record(raw:String){
        val q=raw.trim().take(180)
        if(q.length<2)return
        val key=CatalogPolicy.titleKey(q)
        if(key.isBlank())return
        val old=entries.firstOrNull{CatalogPolicy.titleKey(it.query)==key}
        entries=(entries.filterNot{CatalogPolicy.titleKey(it.query)==key}+SearchEntry(q,(old?.count?:0)+1,System.currentTimeMillis()))
            .sortedWith(compareByDescending<SearchEntry>{it.count}.thenByDescending{it.last}).take(40)
        val a=JSONArray();entries.forEach{a.put(JSONObject().put("q",it.query).put("count",it.count).put("last",it.last))}
        prefs.edit().putString("entries",a.toString()).apply()
    }
    fun clear(){entries=emptyList();prefs.edit().remove("entries").apply()}
}

@Composable internal fun BottomSearchBar(backdrop:GraphicsLayer,modifier:Modifier=Modifier,placeholder:String="Buscar por título",onOpen:()->Unit){
    val theme=LocalReaderTheme.current
    val shape=RoundedCornerShape(28.dp)
    Box(modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=7.dp).height(54.dp)
        .clip(shape).clickable(onClick=onOpen)){
        // Draw the actual feed underneath, not a solid colored bar or a border.
        // RenderEffect blur is supported on Android 12+; older devices retain translucency.
        if(android.os.Build.VERSION.SDK_INT>=31)Canvas(Modifier.matchParentSize().blur(18.dp)){
            translate(left=-16.dp.toPx(),top=size.height-backdrop.size.height+7.dp.toPx()){
                drawLayer(backdrop)
            }
        }
        Box(Modifier.matchParentSize().background(theme.background.copy(alpha=if(android.os.Build.VERSION.SDK_INT>=31).48f else .83f)))
        Row(Modifier.fillMaxSize().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
            Icon(Icons.Outlined.Search,null,tint=theme.ink)
            Text(tr(placeholder),Modifier.weight(1f).padding(start=12.dp),color=theme.ink.copy(alpha=.85f))
            Icon(Icons.Outlined.Mic,null,tint=theme.ink)
            Spacer(Modifier.width(16.dp))
            Icon(Icons.Outlined.PhotoCamera,null,tint=theme.ink)
        }
    }
}

@Composable internal fun SearchOverlay(progress:Float,active:Boolean,query:String,onQuery:(String)->Unit,
    index:CatalogLocalIndex,archive:CatalogLocalIndex,history:SearchHistory,visualMatches:List<Work>,
    busy:Boolean,remoteLoading:Boolean,hasMore:Boolean,message:String?,onMore:()->Unit,onBusy:(Boolean)->Unit,
    onMessage:(String?)->Unit,onVisual:(String,List<Work>)->Unit,onClose:()->Unit,onOpen:(Work)->Unit,
    isSaved:(Work)->Boolean,onSave:(Work)->Unit,community:CommunitySearchState?=null){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val ink=Color(0xFFF8F5EF)
    val theme=LocalReaderTheme.current
    val requester=remember{FocusRequester()}
    val keyboard=LocalSoftwareKeyboardController.current
    LaunchedEffect(active){if(active){delay(100);requester.requestFocus();keyboard?.show()}}
    var task by remember{mutableStateOf<Job?>(null)}
    var pendingFile by remember{mutableStateOf<File?>(null)}
    val latestArchive by rememberUpdatedState(archive)
    val latestVisual by rememberUpdatedState(onVisual)
    val latestBusy by rememberUpdatedState(onBusy)
    val latestMessage by rememberUpdatedState(onMessage)
    val errorFile=tr("No se pudo analizar el archivo")
    val noMatch=tr("No se encontró texto ni portada similar")
    fun analyze(uri:Uri,temp:File?=null){
        task?.cancel()
        latestBusy(true);latestMessage(null)
        task=scope.launch{
            try{
                val result=TemporaryVisualSearch.analyze(context,uri,latestArchive)
                latestVisual(result.query,result.matches)
                if(result.query.isBlank()&&result.matches.isEmpty())latestMessage(noMatch)
            }catch(e:CancellationException){throw e}catch(_:Exception){latestMessage(errorFile)}
            finally{temp?.delete();latestBusy(false)}
        }
    }
    val speech=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){r->
        if(r.resultCode==Activity.RESULT_OK){
            r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf{it.isNotBlank()}?.let{
                onQuery(it);history.record(it)
            }
        }
    }
    val voiceError=tr("No hay servicio de voz disponible")
    val cameraError=tr("No se pudo abrir la cámara")
    val camera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->
        val file=pendingFile;pendingFile=null
        if(ok&&file!=null)analyze(FileProvider.getUriForFile(context,context.packageName+".updates",file),file)
        else file?.delete()
    }
    val file=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->if(uri!=null)analyze(uri)}
    val language=LocalAppLanguage.current
    LaunchedEffect(active){if(!active){task?.cancel();onBusy(false)}}
    DisposableEffect(Unit){onDispose{task?.cancel();pendingFile?.delete()}}
    val sections by produceState(emptyMap<String,List<Work>>(),index,query,visualMatches,language){
        value=withContext(Dispatchers.Default){
            val groups=index.searchSections(query).toMutableMap()
            val visual=visualMatches.mapNotNull{DiscoveryLanguage.discoveryProject(it,language)}
            if(visual.isNotEmpty())groups["Coincidencias visuales aproximadas"]=CatalogPolicy.unique(visual)
            groups
        }
    }
    val vertical=rememberLazyListState()
    val latestMore by rememberUpdatedState(onMore)
    val canMore by rememberUpdatedState(hasMore&&!remoteLoading&&query.isNotBlank())
    LaunchedEffect(query){vertical.scrollToItem(0)}
    LaunchedEffect(vertical,query){
        snapshotFlow{vertical.firstVisibleItemIndex to vertical.firstVisibleItemScrollOffset}.collect{(i,offset)->
            val info=vertical.layoutInfo
            if((i>0||offset>0)&&canMore&&info.visibleItemsInfo.lastOrNull()?.index?.let{it>=info.totalItemsCount-2}==true)latestMore()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.76f*progress))){
        Box(Modifier.matchParentSize().clickable(interactionSource=remember{MutableInteractionSource()},indication=null){keyboard?.hide()})
        if(active||progress>0f)Column(Modifier.fillMaxSize().graphicsLayer{alpha=progress}.safeDrawingPadding().imePadding().padding(horizontal=16.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                IconButton(enabled=!busy,onClick={runCatching{file.launch("*/*")}.onFailure{onMessage(errorFile)}}){
                    Icon(Icons.Outlined.Add,tr("Adjuntar archivo"),tint=ink)
                }
                TextField(query,onQuery,modifier=Modifier.weight(1f).focusRequester(requester),singleLine=true,
                    placeholder={Text(tr(if(community==null)"Buscar por título" else "Buscar grupos y publicaciones"),color=ink.copy(alpha=.7f))},
                    colors=TextFieldDefaults.colors(focusedTextColor=ink,unfocusedTextColor=ink,
                        focusedContainerColor=Color.Transparent,unfocusedContainerColor=Color.Transparent,
                        focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent,cursorColor=ink),
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
                    keyboardActions=KeyboardActions(onSearch={history.record(query);keyboard?.hide()}))
                IconButton(enabled=!busy,onClick={
                    val intent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE,when(language){"pt"->"pt-BR";"en"->"en-US";else->"es"})
                        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,3)
                    runCatching{speech.launch(intent)}.onFailure{onMessage(voiceError)}
                }){Icon(Icons.Outlined.Mic,tr("Buscar por voz"),tint=ink)}
                IconButton(enabled=!busy,onClick={
                    runCatching{
                        val dir=File(context.cacheDir,"search-input").apply{mkdirs()}
                        dir.listFiles()?.filter{System.currentTimeMillis()-it.lastModified()>3600000}?.forEach{it.delete()}
                        val photo=File.createTempFile("query-",".jpg",dir);pendingFile=photo
                        camera.launch(FileProvider.getUriForFile(context,context.packageName+".updates",photo))
                    }.onFailure{pendingFile?.delete();pendingFile=null;onMessage(cameraError)}
                }){Icon(Icons.Outlined.PhotoCamera,tr("Buscar con cámara"),tint=ink)}
            }
            if(busy)Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically){
                CircularProgressIndicator(Modifier.size(20.dp),color=ink,strokeWidth=2.dp)
                Text(tr("Analizando archivo temporal…"),Modifier.padding(start=12.dp),color=ink)
            }
            message?.let{Text(it,Modifier.padding(12.dp),color=ink)}
            LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=vertical,verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(vertical=14.dp)){
                if(query.isBlank()&&visualMatches.isEmpty()){
                    items(history.entries,key={it.query}){entry->
                        Row(Modifier.fillMaxWidth().clickable{onQuery(entry.query)}.padding(vertical=12.dp),
                            verticalAlignment=Alignment.CenterVertically){
                            Icon(Icons.Outlined.History,null,tint=ink.copy(alpha=.8f))
                            Text(entry.query,Modifier.padding(start=18.dp).weight(1f),color=ink)
                        }
                    }
                    if(history.entries.isNotEmpty())item{
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                            IconButton(onClick=history::clear){Icon(Icons.Outlined.Delete,tr("Borrar historial"),tint=ink.copy(alpha=.7f))}
                        }
                    }
                }else{
                    if(community!=null){communitySearchResults(community,query,ink)}else{
                    item{Text(tr("Resultados")+" · "+sections.values.flatten().distinctBy(CatalogStore::workKey).size,color=ink)}
                    sections.forEach{(name,works)->
                        item("heading:"+name){Text(tr(name)+" · "+works.size,color=ink,style=MaterialTheme.typography.titleMedium)}
                        val lanes=if(works.size>3)2 else 1
                        for(lane in 0 until lanes){
                            item("lane:"+name+":"+lane){
                                val row=works.filterIndexed{i,_->i%lanes==lane}
                                val state=rememberLazyListState()
                                LaunchedEffect(state,query){
                                    snapshotFlow{state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset}.collect{(i,offset)->
                                        val info=state.layoutInfo
                                        if((i>0||offset>0)&&canMore&&info.visibleItemsInfo.lastOrNull()?.index?.let{it>=info.totalItemsCount-3}==true)latestMore()
                                    }
                                }
                                LazyRow(state=state,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                                    items(row,key=CatalogStore::workKey){w->WorkCover(w,Modifier.width(112.dp).height(160.dp),isSaved(w),{onOpen(w)},{onSave(w)})}
                                }
                            }
                        }
                    }
                    }
                    if(remoteLoading)item{CircularProgressIndicator(Modifier.size(20.dp),color=ink,strokeWidth=2.dp)}
                    if(hasMore&&!remoteLoading&&query.isNotBlank())item{TextButton(onClick=onMore){Text(tr("Más obras"),color=ink)}}
                }
            }
        }
    }
}
