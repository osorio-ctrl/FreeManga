package com.osorio.freemanga

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import kotlin.math.*

private val Cream = Color(0xFFFFF8EE)
private val Paper = Color(0xFFFFFCF6)
private val Ink = Color(0xFF716B59)
private val Green = Color(0xFF39754F)
private val Sage = Color(0xFFDDE8C8)
private val Peach = Color(0xFFF6D5B4)
private val Honey = Color(0xFFF3B956)
private val Coral = Color(0xFFE88360)
private val Sky = Color(0xFFA7D6D4)
private val Lilac = Color(0xFFD7C9E3)
private val Round = RoundedCornerShape(20.dp)
private val tabs = listOf(Icons.Outlined.Home, Icons.Outlined.MenuBook, Icons.Outlined.Person, Icons.Outlined.Groups, Icons.Outlined.Newspaper)
private val names = listOf("Inicio", "Biblioteca", "Cuenta", "Clubs", "Noticias")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        CatalogSyncWorker.schedule(applicationContext)
        NewPipeBridge.install(OkHttpClient())
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary=Green, background=Cream, surface=Paper, onSurface=Ink)) { FreeManga() } }
    }
}

@Composable private fun FreeManga() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var search by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableIntStateOf(-1) }
    var shelf by rememberSaveable { mutableIntStateOf(0) }
    var dialog by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("library", 0) }
    val saved = remember { mutableStateListOf<Int>().apply { addAll(prefs.getStringSet("demo", setOf("0","1","2"))!!.mapNotNull { it.toIntOrNull() }.sorted()) } }
    val remote = remember { mutableStateListOf<Work>().apply {
        runCatching { val a = org.json.JSONArray(prefs.getString("remote", "[]")); for (i in 0 until a.length()) { val o=a.getJSONObject(i); add(CatalogStore.decodeWork(o)) } }
    } }
    fun persistRemote() { val a=org.json.JSONArray(); remote.forEach { a.put(CatalogStore.encodeWork(it)) }; prefs.edit().putString("remote",a.toString()).apply() }
    fun toggle(id: Int) { if (!saved.remove(id)) saved.add(id); prefs.edit().putStringSet("demo", saved.map { it.toString() }.toSet()).apply() }
    fun open(url: String) {
        if(Sources.match(url)==null)return
        val uri=Uri.parse(url)
        runCatching { CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context,uri) }
            .recoverCatching { context.startActivity(Intent(Intent.ACTION_VIEW,uri)) }
    }
    var localPages by remember { mutableStateOf<List<Uri>>(emptyList()) }
    val pickLocalPages=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        localPages=uris.filter{it.scheme=="content"}.distinct().take(1000)
    }
    val wrapper = remember { WrapperExtractor(java.io.File(context.cacheDir, "catalog-http")) }
    val results = remember { mutableStateListOf<CatalogResult>() }
    val store = remember { CatalogStore(context.applicationContext) }
    var cachedWorks by remember { mutableStateOf<List<Work>>(emptyList()) }
    var recentChapters by remember { mutableStateOf<List<Pair<Work,ChapterLink>>>(emptyList()) }
    LaunchedEffect(query,remote.toList()) {
        while(true){
            val snapshot=remote.toList()
            withContext(Dispatchers.IO){
                store.search(query) to store.recent(snapshot)
            }.let { cachedWorks=it.first;recentChapters=it.second }
            delay(30_000)
        }
    }
    var selectedWork by remember { mutableStateOf<Work?>(null) }
    var chapterResult by remember { mutableStateOf<ChapterResult?>(null) }
    LaunchedEffect(selectedWork) {
        chapterResult=null
        selectedWork?.let { work ->
            val cached=withContext(Dispatchers.IO){store.chapters(work)}
            if(cached.isNotEmpty())chapterResult=ChapterResult(cached,Status.OK,false,"Local index")
            val fresh=wrapper.chapters(work)
            val combined=withContext(Dispatchers.IO){store.saveChapters(work,fresh);store.chapters(work)}
            chapterResult=if(combined.isEmpty())fresh else fresh.copy(chapters=combined,complete=false)
        }
    }
    val scope = rememberCoroutineScope()
    val updater = remember { AppUpdate(context.applicationContext) }
    var readyUpdate by remember { mutableStateOf<java.io.File?>(null) }
    LaunchedEffect(Unit) { while(true){ readyUpdate=updater.prepare(); delay(15*60*1000L) } }
    LaunchedEffect(readyUpdate) { if (readyUpdate != null) dialog="Actualización disponible" }
    var job by remember { mutableStateOf<Job?>(null) }
    var loading by remember { mutableStateOf(false) }
    fun fetch() {
        job?.cancel(); results.clear(); loading=true
        val requested=query
        job=scope.launch {
            try {
                val fetched=wrapper.search(requested){results.add(it)}
                cachedWorks=withContext(Dispatchers.IO){fetched.forEach(store::save);store.search(requested)}
            } finally { if(kotlinx.coroutines.currentCoroutineContext().isActive)loading=false }
        }
    }
    Scaffold(containerColor=Cream, bottomBar={
        Row(Modifier.fillMaxWidth().background(Paper, RoundedCornerShape(topStart=24.dp,topEnd=24.dp)).navigationBarsPadding().padding(horizontal=12.dp,vertical=8.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
            tabs.forEachIndexed { i, icon -> Symbol(icon,names[i],tab==i) { tab=i; search=false } }
        }
    }) { insets ->
        AnimatedContent(targetState=tab,modifier=Modifier.padding(insets).fillMaxSize(),
            transitionSpec={ (fadeIn(tween(240))+slideInHorizontally(tween(300)){it/10}) togetherWith (fadeOut(tween(180))+slideOutHorizontally(tween(250)){-it/12}) },label="navigation") { page ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Icon(tabs[page],names[page],tint=Ink,modifier=Modifier.size(27.dp))
                    Spacer(Modifier.weight(1f))
                    when(page) {
                        0 -> { Symbol(Icons.Outlined.Notifications,"Noticias") { tab=4 }; Symbol(Icons.Outlined.Search,"Buscar",search) { search=!search } }
                        1 -> { Symbol(Icons.Outlined.AddCircleOutline,"Añadir") { tab=0; search=true }; Symbol(Icons.Outlined.MoreHoriz,"Vista",shelf==1) { shelf=1-shelf } }
                        2 -> Symbol(Icons.Outlined.Settings,"Ajustes") { dialog=if(readyUpdate!=null) "Actualización disponible" else "Ajustes" }
                        3 -> { Symbol(Icons.Outlined.Search,"Buscar clubs") { dialog="Clubs de demostración" }; Symbol(Icons.Outlined.Add,"Crear club") { dialog="Clubs de demostración" } }
                        4 -> { Symbol(Icons.Outlined.Notifications,"Alertas") { dialog="Noticias de demostración" }; Symbol(Icons.Outlined.Search,"Buscar obras") { tab=0;search=true } }
                    }
                }
                when(page) {
                    0 -> {
                        AnimatedVisibility(search,enter=expandVertically()+fadeIn(),exit=shrinkVertically()+fadeOut()) {
                            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(query,{query=it},modifier=Modifier.fillMaxWidth(),singleLine=true,shape=Round,placeholder={Text("Buscar obra")},trailingIcon={Symbol(Icons.Outlined.Search,"Buscar en las fuentes"){fetch()}})
                                if(loading) LinearProgressIndicator(Modifier.fillMaxWidth(),color=Green)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)) { results.forEach { r ->
                                    Symbol(when(r.status){ Status.OK->Icons.Outlined.CheckCircle; Status.BLOCKED->Icons.Outlined.Lock; Status.EMPTY->Icons.Outlined.SearchOff; Status.ERROR->Icons.Outlined.ErrorOutline },r.source.name+": "+r.status.name,r.status==Status.OK){open(r.source.root)}
                                } }
                                CatalogPolicy.unique(results.flatMap { it.works } + cachedWorks).filter { CatalogPolicy.matches(it,query) }.take(100).forEach { w ->
                                    Surface(shape=Round,color=Paper) { Row(Modifier.fillMaxWidth().clickable{chapterResult=null;selectedWork=w}.padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
                                        if(w.cover!=null) AsyncImage(w.cover,w.title,Modifier.size(52.dp,72.dp).clip(RoundedCornerShape(8.dp)),contentScale=ContentScale.Crop) else Art(0,Modifier.size(52.dp,72.dp))
                                        Column(Modifier.weight(1f).padding(8.dp)) { Text(w.title,maxLines=2); Text(w.source,style=MaterialTheme.typography.labelSmall) }
                                        Symbol(Icons.Outlined.BookmarkBorder,"Guardar "+w.title,remote.any{CatalogPolicy.canonical(it.url)==CatalogPolicy.canonical(w.url)}) { if(remote.none{CatalogPolicy.canonical(it.url)==CatalogPolicy.canonical(w.url)}) remote.add(w) else remote.removeAll{CatalogPolicy.canonical(it.url)==CatalogPolicy.canonical(w.url)};persistRemote() }
                                    } }
                                }
                            }
                        }
                        Art(8,Modifier.fillMaxWidth().height(174.dp))
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                            listOf(3,0,4).forEachIndexed { i,id -> Cover(id,Modifier.weight(1f).height(if(i==1) 151.dp else 128.dp),saved.contains(id)){toggle(id)} }
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                            listOf(Icons.Outlined.Spa,Icons.Outlined.AutoAwesome,Icons.Outlined.Public,Icons.Outlined.DarkMode).forEachIndexed { i,icon -> Symbol(icon,listOf("Naturaleza","Fantasía","Aventura","Noche")[i],category==i){category=if(category==i)-1 else i} }
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center) { CenterIcon(Icons.Outlined.EmojiEvents,Honey,"Destacados") }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            val ids=if(category<0) listOf(5,6,7) else listOf(category,(category+3)%8,(category+5)%8)
                            ids.forEach { Cover(it,Modifier.weight(1f).height(121.dp),saved.contains(it)){toggle(it)} }
                        }
                    }
                    1 -> {
                        val ids=if(shelf==0) saved.toList() else saved.reversed()
                        for(group in ids.chunked(3)) {
                            Column {
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.Bottom) { group.forEach { Cover(it,Modifier.weight(1f).height(137.dp),true){toggle(it)} }; repeat(3-group.size){Spacer(Modifier.weight(1f))} }
                                Box(Modifier.fillMaxWidth().height(10.dp).background(Peach,RoundedCornerShape(3.dp)))
                            }
                        }
                        for(group in remote.chunked(3)) {
                            Column {
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) { group.forEach { w -> Box(Modifier.weight(1f).height(126.dp).clip(Round).background(Sage).clickable{chapterResult=null;selectedWork=w}.semantics{contentDescription=w.title}) { if(w.cover!=null) AsyncImage(w.cover,w.title,Modifier.fillMaxSize(),contentScale=ContentScale.Crop) else Icon(Icons.Outlined.MenuBook,w.title,Modifier.align(Alignment.Center),tint=Green); Box(Modifier.align(Alignment.BottomEnd)){Symbol(Icons.Outlined.RemoveCircleOutline,"Quitar "+w.title){remote.remove(w);persistRemote()}} } };repeat(3-group.size){Spacer(Modifier.weight(1f))} }
                                Box(Modifier.fillMaxWidth().height(10.dp).background(Peach,RoundedCornerShape(3.dp)))
                            }
                        }
                        Art(10,Modifier.fillMaxWidth().height(114.dp))
                        Panel { Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){ CenterIcon(Icons.Outlined.PieChart,Green,"Progreso");CenterIcon(Icons.Outlined.BarChart,Honey,"Estadísticas");CenterIcon(Icons.Outlined.TrendingUp,Green,"Actividad") } }
                    }
                    2 -> {
                        Box(Modifier.fillMaxWidth().height(156.dp),contentAlignment=Alignment.Center) { Art(9,Modifier.size(126.dp).clip(CircleShape)); CircularProgressIndicator(progress={0.72f},modifier=Modifier.size(143.dp),color=Green,trackColor=Sage,strokeWidth=4.dp) }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) { listOf(Icons.Outlined.MenuBook,Icons.Outlined.Star,Icons.Outlined.LocalFireDepartment,Icons.Outlined.Spa).forEachIndexed{i,v->Symbol(v,"Insignia "+(i+1),true){dialog="Insignia de demostración"}} }
                        Panel { Icon(Icons.Outlined.CalendarMonth,"Calendario de lectura",tint=Ink); repeat(4){r->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){repeat(7){c->Box(Modifier.size(12.dp).background(if((r*7+c)%3==0) Green.copy(alpha=.45f+(c%3)*.2f) else Sage,CircleShape))}}} }
                        Panel { Row(verticalAlignment=Alignment.CenterVertically) { Icon(Icons.Outlined.Groups,"Amigos",tint=Ink);Spacer(Modifier.weight(1f));repeat(3){Art(9,Modifier.size(36.dp).clip(CircleShape))};Symbol(Icons.Outlined.AddCircleOutline,"Añadir amigo"){dialog="Perfil local de demostración"} } }
                        Panel { Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) { listOf(Icons.Outlined.Notifications,Icons.Outlined.DarkMode,Icons.Outlined.Download,Icons.Outlined.Tune).forEachIndexed{i,v->Symbol(v,listOf("Alertas","Tema","Abrir imágenes locales","Preferencias")[i]){if(i==2)pickLocalPages.launch(arrayOf("image/*")) else dialog="Ajustes de demostración"}} } }
                    }
                    3 -> {
                        Art(11,Modifier.fillMaxWidth().height(143.dp).clickable{dialog="Club de lectura · demostración"})
                        Art(12,Modifier.fillMaxWidth().height(143.dp).clickable{dialog="Club nocturno · demostración"})
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){listOf(Icons.Outlined.EmojiEvents,Icons.Outlined.GpsFixed,Icons.Outlined.MenuBook,Icons.Outlined.Spa).forEachIndexed{i,v->Symbol(v,"Club "+(i+1)){dialog="Club de demostración"}}}
                        Panel { Icon(Icons.Outlined.CalendarMonth,"Eventos",tint=Ink);Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){Art(10,Modifier.weight(1f).height(80.dp));Art(11,Modifier.weight(1f).height(80.dp))} }
                        Panel { Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){listOf(Icons.Outlined.ChatBubbleOutline,Icons.Outlined.BarChart,Icons.Outlined.PieChart).forEachIndexed{i,v->Symbol(v,"Actividad del club "+(i+1)){dialog="Club de demostración"}}} }
                    }
                    4 -> {
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){listOf(Icons.Outlined.WbSunny,Icons.Outlined.MenuBook,Icons.Outlined.Movie,Icons.Outlined.Campaign,Icons.Outlined.Spa).forEachIndexed{i,v->Symbol(v,"Filtro "+(i+1),category==i){category=i}}}
                        Art(13,Modifier.fillMaxWidth().height(144.dp).clickable{dialog="Actualizaciones de tu biblioteca"})
                        if(recentChapters.isNotEmpty()) Panel {
                            recentChapters.forEach { (work,chapter) ->
                                Row(Modifier.fillMaxWidth().clickable{open(chapter.url)}.padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
                                    Icon(Icons.Outlined.AutoStories,"Episodio registrado",tint=Green)
                                    Column(Modifier.weight(1f).padding(horizontal=8.dp)){
                                        Text(work.title,maxLines=1)
                                        Text(chapter.title.ifBlank{chapter.number.orEmpty()},style=MaterialTheme.typography.labelSmall,maxLines=1)
                                    }
                                    chapter.language?.let{Text(it,style=MaterialTheme.typography.labelSmall)}
                                }
                            }
                        }
                        Panel { Row(verticalAlignment=Alignment.CenterVertically){Icon(Icons.Outlined.AutoStories,"Capítulos",tint=Coral); Spacer(Modifier.width(12.dp)); LinearProgressIndicator(progress={.5f},modifier=Modifier.weight(1f),color=Green,trackColor=Sage);Symbol(Icons.Outlined.ChevronRight,"Abrir actualización"){dialog="Actualización de demostración"}} }
                        Panel { Row(verticalAlignment=Alignment.CenterVertically){Icon(Icons.Outlined.RocketLaunch,"Novedades",tint=Coral);Spacer(Modifier.width(8.dp));listOf(5,3,1).forEach{Art(it,Modifier.weight(1f).height(72.dp))};Symbol(Icons.Outlined.ChevronRight,"Abrir novedades"){dialog="Noticias de demostración"}} }
                        Panel { Row(verticalAlignment=Alignment.CenterVertically){Art(9,Modifier.size(49.dp).clip(CircleShape)); Spacer(Modifier.width(8.dp));Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){Box(Modifier.fillMaxWidth(.8f).height(6.dp).background(Peach,Round));Box(Modifier.fillMaxWidth(.5f).height(6.dp).background(Sage,Round))}; Symbol(Icons.Outlined.ChevronRight,"Comunicado"){dialog="Noticia de demostración"}} }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
    if(localPages.isNotEmpty()) LocalComicReader(localPages){localPages=emptyList()}
    selectedWork?.let { work ->
        AlertDialog(onDismissRequest={selectedWork=null},title={Text(work.title,maxLines=2)},text={
            Column(Modifier.heightIn(max=380.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                val result=chapterResult
                if(result==null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else {
                    if(result.chapters.isEmpty()) Text(if(result.status==Status.BLOCKED) "Acceso restringido" else "Sin episodios encontrados")
                    if(!result.complete && result.chapters.isNotEmpty()) Text("Índice parcial",style=MaterialTheme.typography.labelSmall)
                    CatalogPolicy.chapterGroups(result.chapters).forEach { variants ->
                        val chapter=variants.first()
                        var expanded by remember(chapter.id){mutableStateOf(false)}
                        Row(Modifier.fillMaxWidth().clickable{if(variants.size==1)open(chapter.url) else expanded=!expanded}.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Icon(Icons.Outlined.MenuBook,"Episodio",tint=Green)
                            Spacer(Modifier.width(8.dp))
                            Text(chapter.title.ifBlank{chapter.number.orEmpty()},modifier=Modifier.weight(1f))
                            chapter.language?.let{Text(it,style=MaterialTheme.typography.labelSmall)}
                            if(variants.size>1)Text(" · "+variants.size,style=MaterialTheme.typography.labelSmall)
                        }
                        AnimatedVisibility(expanded) {
                            Column{variants.forEachIndexed { i,v ->
                                TextButton(onClick={open(v.url)}){Text("Edición "+(i+1)+" · "+v.source)}
                            }}
                        }
                    }
                }
            }
        },confirmButton={IconButton(onClick={open(work.url)}){Icon(Icons.Outlined.Public,"Abrir publicación original")}},dismissButton={IconButton(onClick={selectedWork=null}){Icon(Icons.Outlined.Close,"Cerrar")}})
    }
    if(dialog.isNotEmpty()) AlertDialog(onDismissRequest={dialog=""},text={Text(dialog)},confirmButton={IconButton(onClick={ if(dialog=="Actualización disponible") { readyUpdate?.let { if(updater.install(it)) dialog="" } } else if(dialog=="Ajustes") { dialog="";scope.launch { readyUpdate=updater.prepare(); if(readyUpdate==null) dialog="Sin actualización disponible" } } else dialog="" }){Icon(if(dialog=="Actualización disponible"||dialog=="Ajustes") Icons.Outlined.SystemUpdate else Icons.Outlined.Check,if(dialog=="Actualización disponible") "Instalar actualización" else if(dialog=="Ajustes") "Buscar actualización" else "Cerrar")}}, dismissButton={IconButton(onClick={dialog=""}){Icon(Icons.Outlined.Close,"Cerrar")}})
}
@Composable private fun Panel(content: @Composable ColumnScope.()->Unit) { Surface(shape=Round,color=Paper,shadowElevation=2.dp,modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)} }
@Composable private fun Symbol(icon:ImageVector,label:String,selected:Boolean=false,onClick:()->Unit) {
    val scale by animateFloatAsState(if(selected)1.06f else 1f,spring(stiffness=Spring.StiffnessLow),label="scale")
    val color by animateColorAsState(if(selected)Sage else Color.Transparent,tween(200),label="selection")
    IconButton(onClick=onClick,modifier=Modifier.size(48.dp).scale(scale).background(color,CircleShape)){Icon(icon,label,tint=if(selected)Green else Ink,modifier=Modifier.size(23.dp))}
}
@Composable private fun CenterIcon(icon:ImageVector,tint:Color,label:String) { Box(Modifier.wrapContentSize(),contentAlignment=Alignment.Center){Icon(icon,label,tint=tint,modifier=Modifier.size(28.dp))} }
@Composable private fun Cover(id:Int,modifier:Modifier,saved:Boolean,onClick:()->Unit) {
    Box(modifier) { Art(id,Modifier.fillMaxSize()); Box(Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Paper,CircleShape)){Symbol(if(saved)Icons.Outlined.Favorite else Icons.Outlined.Add,"Ilustración de muestra "+(id+1),saved,onClick)} }
}
@Composable private fun Art(id:Int,modifier:Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(14.dp))) {
        val w=size.width; val h=size.height
        val colors=listOf(Sky,Color(0xFFF3C1B8),Color(0xFF9B9CC8),Lilac,Peach,Sky,Color(0xFFB4A2C6),Sage)
        val base=colors[id%colors.size]
        drawRect(brush=Brush.verticalGradient(listOf(base,Paper)),size=size)
        if(id==8||id==9||id==11||id==12) {
            drawOval(Sage,Offset(-w*.1f,h*.48f),Size(w*1.2f,h*.68f))
            if(id==12) { drawRect(Color(0xFF43546A),size=size);drawCircle(Honey,w*.07f,Offset(w*.76f,h*.19f)) }
            val people=if(id==11)3 else 1
            repeat(people){i->val cx=w*(if(people==1) .53f else .24f+i*.26f);val cy=h*.37f;val r=min(w,h)*.13f
                drawOval(Color(0xFF514337),Offset(cx-r*1.25f,cy-r*1.2f),Size(r*2.5f,r*3f))
                drawCircle(Peach,r,Offset(cx,cy))
                drawOval(if(i%2==0)Coral else Green,Offset(cx-r*1.6f,cy+r*.72f),Size(r*3.2f,r*3.5f))
                drawBook(cx,cy+r*2.0f,r*1.3f,Green,Paper)
            }
            if(id!=9){ repeat(7){i->val x=w*(.06f+i*.145f);drawOval(Green.copy(alpha=.4f),Offset(x,h*.69f),Size(w*.075f,h*.25f))} }
        } else if(id==10) {
            drawRect(Peach,Offset(0f,h*.81f),Size(w,h*.08f))
            repeat(7){i->val x=w*(.13f+i*.095f);val bh=h*(.42f+(i%3)*.1f);drawRoundRect(listOf(Green,Honey,Coral,Sky)[i%4],Offset(x,h*.81f-bh),Size(w*.078f,bh),androidx.compose.ui.geometry.CornerRadius(4f))}
            drawOval(Green,Offset(w*.83f,h*.28f),Size(w*.13f,h*.26f))
        } else if(id==13) {
            drawCircle(Honey,h*.18f,Offset(w*.5f,h*.29f));drawBook(w*.5f,h*.62f,w*.24f,Honey,Paper)
        } else {
            drawCircle(if(id%2==0)Paper else Honey,w*.15f,Offset(w*.72f,h*.22f))
            val p=Path().apply{moveTo(0f,h*.65f);lineTo(w*.3f,h*.27f);lineTo(w*.58f,h*.64f);lineTo(w*.83f,h*.41f);lineTo(w,h*.63f);lineTo(w,h);lineTo(0f,h);close()}
            drawPath(p,Green.copy(alpha=.55f))
            val q=Path().apply{moveTo(0f,h*.8f);quadraticTo(w*.42f,h*.44f,w,h*.75f);lineTo(w,h);lineTo(0f,h);close()}
            drawPath(q,if(id%2==0)Green else Coral.copy(alpha=.8f))
            repeat(4){i->drawCircle(Paper.copy(alpha=.65f),w*.017f,Offset(w*(.12f+i*.13f),h*(.68f+(i%2)*.12f)))}
            if(id==0||id==7){drawCircle(Peach,w*.09f,Offset(w*.48f,h*.47f));drawOval(Honey,Offset(w*.32f,h*.39f),Size(w*.32f,h*.07f));drawOval(Paper,Offset(w*.35f,h*.54f),Size(w*.27f,h*.26f))}
        }
    }
}
private fun DrawScope.drawBook(x:Float,y:Float,r:Float,cover:Color,page:Color) {
    val p=Path().apply{moveTo(x-r,y-r*.55f);quadraticTo(x-r*.4f,y-r*.7f,x,y-r*.32f);quadraticTo(x+r*.4f,y-r*.7f,x+r,y-r*.55f);lineTo(x+r,y+r*.5f);quadraticTo(x+r*.45f,y+r*.32f,x,y+r*.65f);quadraticTo(x-r*.45f,y+r*.32f,x-r,y+r*.5f);close()}
    drawPath(p,cover);drawPath(p,page.copy(alpha=.88f),style=androidx.compose.ui.graphics.drawscope.Stroke(width=r*.09f));drawLine(cover,Offset(x,y-r*.3f),Offset(x,y+r*.6f),r*.05f)
}
