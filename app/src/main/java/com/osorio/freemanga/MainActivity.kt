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
import androidx.activity.SystemBarStyle
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import coil.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import kotlin.math.*

private val Cream = Color(0xFFFBF3E7)
private val Paper = Color(0xFFFFFAF1)
private val Ink = Color(0xFF716B59)
private val Green = Color(0xFF39754F)
private val Sage = Color(0xFFDFE8CD)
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
        enableEdgeToEdge(statusBarStyle=SystemBarStyle.light(0xFFFBF3E7.toInt(),0xFFFBF3E7.toInt()),navigationBarStyle=SystemBarStyle.light(0xFFFFFAF1.toInt(),0xFFFFFAF1.toInt()))
        CatalogSyncWorker.schedule(applicationContext)
        NewPipeBridge.install(OkHttpClient())
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary=Green, background=Cream, surface=Paper, onSurface=Ink)) { FreeManga() } }
    }
}

@Composable private fun FreeManga() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var search by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var newsFilter by rememberSaveable { mutableIntStateOf(0) }
    var category by rememberSaveable { mutableIntStateOf(-1) }
    var shelf by rememberSaveable { mutableIntStateOf(0) }
    var dialog by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("library", 0) }
    val remote = remember { mutableStateListOf<Work>().apply {
        runCatching { val a = org.json.JSONArray(prefs.getString("remote", "[]")); for (i in 0 until a.length()) { val o=a.getJSONObject(i); add(CatalogStore.decodeWork(o)) } }
    } }
    fun persistRemote() { val a=org.json.JSONArray(); remote.forEach { a.put(CatalogStore.encodeWork(it)) }; prefs.edit().putString("remote",a.toString()).apply() }
    fun isSaved(w:Work)=remote.any{CatalogPolicy.canonical(it.url)==CatalogPolicy.canonical(w.url)}
    fun toggleWork(w:Work){
        if(isSaved(w))remote.removeAll{CatalogPolicy.canonical(it.url)==CatalogPolicy.canonical(w.url)} else remote.add(w)
        persistRemote()
    }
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
    var homeWorks by remember { mutableStateOf(StarterCatalog.works) }
    var refreshingHome by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        val previous=withContext(Dispatchers.IO){store.search("")}
        homeWorks=StarterCatalog.combine(previous)
        try {
            val found=wrapper.search(""){result->
                if(result.status==Status.OK)homeWorks=StarterCatalog.combine(homeWorks+result.works)
            }
            val fresh=withContext(Dispatchers.IO){found.forEach(store::save);store.search("")}
            homeWorks=StarterCatalog.combine(fresh)
        } finally { refreshingHome=false }
    }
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
    var readingChapter by remember { mutableStateOf<ChapterLink?>(null) }
    var readerResult by remember { mutableStateOf<ReaderResult?>(null) }
    var startReading by remember { mutableStateOf(false) }
    fun selectBook(work: Work) {
        chapterResult = null
        selectedWork = work
        startReading = true
    }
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
    val updateCredential=remember{UpdateCredential(context.applicationContext)}
    var updateSettings by remember{mutableStateOf(false)}
    var updateToken by remember{mutableStateOf("")}
    var tokenError by remember{mutableStateOf(false)}

    var readerAttempt by remember { mutableIntStateOf(0) }
    val chapterReader=remember{ChapterReader()}
    val lastChapter = remember { context.getSharedPreferences("last-chapter", 0) }
    fun readChapter(chapter:ChapterLink){readerResult=null;readingChapter=chapter}
    LaunchedEffect(selectedWork, chapterResult, startReading) {
        if (startReading) {
            val available = chapterResult?.chapters.orEmpty()
            val previous = selectedWork?.let { lastChapter.getString(CatalogStore.workKey(it), null) }
            val first = available.firstOrNull { CatalogPolicy.chapterKey(it) == previous } ?: available.minByOrNull { it.number?.toDoubleOrNull() ?: Double.MAX_VALUE }
            if (first != null) {
                startReading = false
                readChapter(first)
            }
        }
    }
    LaunchedEffect(readingChapter,readerAttempt){
        readingChapter?.let { chapter ->
            val result = chapterReader.load(chapter)
            readerResult = result
            if (result.chapter != null) selectedWork?.let { work ->
                lastChapter.edit().putString(CatalogStore.workKey(work), CatalogPolicy.chapterKey(chapter)).apply()
            }
        }
    }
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
                        2 -> Symbol(Icons.Outlined.Settings,"Ajustes") { if(readyUpdate!=null)dialog="Actualización disponible" else updateSettings=true }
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
                                CatalogPolicy.unique(results.flatMap { it.works } + cachedWorks + StarterCatalog.works).filter { CatalogPolicy.matches(it,query) }.take(100).forEach { w ->
                                    Surface(shape=Round,color=Paper) { Row(Modifier.fillMaxWidth().clickable{selectBook(w)}.padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
                                        val cover = coverModel(w)
                                        if(cover!=null) AsyncImage(cover,w.title,Modifier.size(52.dp,72.dp).clip(RoundedCornerShape(8.dp)),contentScale=ContentScale.Crop) else CozyArt(0,Modifier.size(52.dp,72.dp))
                                        Column(Modifier.weight(1f).padding(8.dp)) { Text(w.title,maxLines=2); Text(w.source,style=MaterialTheme.typography.labelSmall) }
                                        Symbol(Icons.Outlined.BookmarkBorder,"Guardar "+w.title,remote.any{CatalogPolicy.canonical(it.url)==CatalogPolicy.canonical(w.url)}) { if(remote.none{CatalogPolicy.canonical(it.url)==CatalogPolicy.canonical(w.url)}) remote.add(w) else remote.removeAll{CatalogPolicy.canonical(it.url)==CatalogPolicy.canonical(w.url)};persistRemote() }
                                    } }
                                }
                            }
                        }
                        val visible=if(category in 0..3){
                            val genres=listOf("romance","fantasy","action","drama")
                            homeWorks.filter{it.url.contains("/"+genres[category]+"/",true)}
                        }else homeWorks
                        Box(Modifier.fillMaxWidth().height(300.dp)){
                            CozyArt(8,Modifier.fillMaxWidth().height(205.dp))
                            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal=10.dp),horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.Bottom){
                                homeWorks.take(3).forEachIndexed{i,w->
                                    WorkCover(w,Modifier.weight(1f).height(if(i==1)166.dp else 142.dp),isSaved(w),{selectBook(w)},{toggleWork(w)})
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                            val hues=listOf(Color(0xFFE4EBC8),Color(0xFFFFE7AE),Color(0xFFD9E8DE),Color(0xFFE9DCEF))
                            listOf(Icons.Outlined.Spa,Icons.Outlined.AutoAwesome,Icons.Outlined.Public,Icons.Outlined.DarkMode).forEachIndexed { i,icon ->
                                IconButton(onClick={category=if(category==i)-1 else i},modifier=Modifier.size(46.dp).background(hues[i],CircleShape)){
                                    Icon(icon,listOf("Romance","Fantasía","Acción","Drama")[i],tint=if(category==i)Green else Ink)
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Spa,null,tint=Honey,modifier=Modifier.size(21.dp));Spacer(Modifier.width(10.dp))
                            CenterIcon(Icons.Outlined.EmojiEvents,Honey,"Destacados");Spacer(Modifier.width(10.dp));Icon(Icons.Outlined.Spa,null,tint=Honey,modifier=Modifier.size(21.dp))
                        }
                        val features=if(category<0)visible.drop(3).take(9) else visible.take(9)
                        if(features.isEmpty() && category>=0)Text("Sin obras en esta categoría",style=MaterialTheme.typography.labelMedium,modifier=Modifier.align(Alignment.CenterHorizontally))
                        features.chunked(3).forEach{group->
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                group.forEach{w->WorkCover(w,Modifier.weight(1f).height(148.dp),isSaved(w),{selectBook(w)},{toggleWork(w)})}
                                repeat(3-group.size){Spacer(Modifier.weight(1f))}
                            }
                        }
                        if(refreshingHome)LinearProgressIndicator(Modifier.fillMaxWidth(),color=Green)
                    }
                    1 -> {
                        val ordered=if(shelf==0)remote.toList() else remote.reversed()
                        if (ordered.isEmpty()) Text("Guarda tus favoritas con +", style=MaterialTheme.typography.labelMedium)
                        val books = ordered.ifEmpty { homeWorks.take(6) }
                        for(group in books.chunked(3)){
                            Column{
                                Row(Modifier.fillMaxWidth().padding(horizontal=5.dp),horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.Bottom){
                                    group.forEach{w->WorkCover(w,Modifier.weight(1f).height(155.dp),isSaved(w),{selectBook(w)},{toggleWork(w)})}
                                    repeat(3-group.size){Spacer(Modifier.weight(1f))}
                                }
                                Box(Modifier.fillMaxWidth().height(11.dp).shadow(3.dp,RoundedCornerShape(4.dp)).background(Peach,RoundedCornerShape(4.dp)))
                            }
                        }
                        CozyArt(10,Modifier.fillMaxWidth().height(120.dp).clickable{tab=0;search=true})
                        Panel { Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){ CenterIcon(Icons.Outlined.PieChart,Green,"Progreso");CenterIcon(Icons.Outlined.BarChart,Honey,"Estadísticas");CenterIcon(Icons.Outlined.TrendingUp,Green,"Actividad") } }
                    }
                    2 -> {
                        Box(Modifier.fillMaxWidth().height(173.dp),contentAlignment=Alignment.Center) { CozyArt(9,Modifier.width(210.dp).height(170.dp)) }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) { listOf(Icons.Outlined.MenuBook,Icons.Outlined.Star,Icons.Outlined.LocalFireDepartment,Icons.Outlined.Spa).forEachIndexed{i,v->val tone=listOf(Honey,Color(0xFF75ADA0),Coral,Color(0xFF8DA966))[i];IconButton(onClick={dialog="Insignias · próximamente"},modifier=Modifier.size(46.dp).background(tone.copy(alpha=.28f),CircleShape)){Icon(v,"Insignia "+(i+1),tint=tone)}} }
                        Panel { Icon(Icons.Outlined.CalendarMonth,"Calendario de lectura",tint=Ink); repeat(4){r->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){repeat(7){c->Box(Modifier.size(12.dp).background(if((r*7+c)%3==0) Green.copy(alpha=.45f+(c%3)*.2f) else Sage,CircleShape))}}} }
                        Panel { Row(verticalAlignment=Alignment.CenterVertically) { Icon(Icons.Outlined.Groups,"Amigos",tint=Ink);Spacer(Modifier.weight(1f));Symbol(Icons.Outlined.AddCircleOutline,"Añadir amigo"){dialog="Perfil local de demostración"} } }
                        Panel { Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) { listOf(Icons.Outlined.Notifications,Icons.Outlined.DarkMode,Icons.Outlined.Download,Icons.Outlined.Tune).forEachIndexed{i,v->Symbol(v,listOf("Alertas","Tema","Abrir imágenes locales","Preferencias")[i]){if(i==2)pickLocalPages.launch(arrayOf("image/*")) else dialog="Ajustes de demostración"}} } }
                    }
                    3 -> {
                        CozyArt(11,Modifier.fillMaxWidth().height(161.dp).clickable{dialog="Club de lectura · demostración"})
                        CozyArt(12,Modifier.fillMaxWidth().height(138.dp).clickable{dialog="Club nocturno · demostración"})
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){listOf(Icons.Outlined.EmojiEvents,Icons.Outlined.GpsFixed,Icons.Outlined.MenuBook,Icons.Outlined.Spa).forEachIndexed{i,v->Symbol(v,"Club "+(i+1)){dialog="Club de demostración"}}}
                        Panel { Icon(Icons.Outlined.CalendarMonth,"Eventos",tint=Ink);Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){CozyArt(10,Modifier.weight(1f).height(80.dp));CozyArt(11,Modifier.weight(1f).height(80.dp))} }
                        Panel { Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){listOf(Icons.Outlined.ChatBubbleOutline,Icons.Outlined.BarChart,Icons.Outlined.PieChart).forEachIndexed{i,v->Symbol(v,"Actividad del club "+(i+1)){dialog="Club de demostración"}}} }
                    }
                    4 -> {
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){listOf(Icons.Outlined.WbSunny,Icons.Outlined.MenuBook,Icons.Outlined.Movie,Icons.Outlined.Campaign,Icons.Outlined.Spa).forEachIndexed{i,v->Symbol(v,"Filtro "+(i+1),newsFilter==i){newsFilter=i}}}
                        CozyArt(13,Modifier.fillMaxWidth().height(150.dp).clickable{dialog="Actualizaciones de tu biblioteca"})
                        if(recentChapters.isNotEmpty()) Panel {
                            recentChapters.forEach { (work,chapter) ->
                                Row(Modifier.fillMaxWidth().clickable{readChapter(chapter)}.padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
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
                        Panel { Row(verticalAlignment=Alignment.CenterVertically){Icon(Icons.Outlined.RocketLaunch,"Novedades",tint=Coral);Spacer(Modifier.width(8.dp));homeWorks.take(3).forEach{w->WorkCover(w,Modifier.weight(1f).height(85.dp),isSaved(w),{selectBook(w)},{toggleWork(w)},false)};Symbol(Icons.Outlined.ChevronRight,"Abrir catálogo"){tab=0;search=true}} }
                        Panel { Row(verticalAlignment=Alignment.CenterVertically){CozyArt(9,Modifier.size(49.dp).clip(CircleShape)); Spacer(Modifier.width(8.dp));Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){Box(Modifier.fillMaxWidth(.8f).height(6.dp).background(Peach,Round));Box(Modifier.fillMaxWidth(.5f).height(6.dp).background(Sage,Round))}; Symbol(Icons.Outlined.ChevronRight,"Comunicado"){dialog="Noticia de demostración"}} }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
    if(localPages.isNotEmpty()) LocalComicReader(localPages){localPages=emptyList()}
    readingChapter?.let{chapter->
        val result=readerResult
        val book=result?.chapter
        if(book!=null)LocalComicReader(book.pages.map{Uri.parse(it)},book.credit,CatalogPolicy.chapterKey(chapter),book.referer){readingChapter=null}
        else AlertDialog(onDismissRequest={readingChapter=null},title={Text(chapter.title.ifBlank{chapter.number.orEmpty()})},text={
            if(result==null)LinearProgressIndicator(Modifier.fillMaxWidth())
            else Text(result.reason.orEmpty())
        },confirmButton={TextButton(onClick={readingChapter=null}){Text("Volver")}},dismissButton={
            if(result!=null)TextButton(onClick={readerResult=null;readerAttempt++}){Text("Reintentar")}
        })
    }
    if(updateSettings)AlertDialog(onDismissRequest={updateSettings=false;updateToken=""},title={Text("Actualizaciones privadas")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Configura una vez un token GitHub de acceso limitado a FreeManga, con Actions: lectura. La clave se guarda cifrada en este teléfono.")
            OutlinedTextField(updateToken,{updateToken=it;tokenError=false},singleLine=true,visualTransformation=PasswordVisualTransformation(),label={Text("Token fine-grained")},isError=tokenError)
            if(tokenError)Text("Token no válido",color=MaterialTheme.colorScheme.error)
            if(updateCredential.get()!=null)Text("Credencial configurada")
            TextButton(onClick={updateCredential.set("");updateToken="";updateSettings=false}){Text("Eliminar credencial")}
        }
    },confirmButton={TextButton(onClick={
        if(updateToken.isNotBlank()&&!updateCredential.set(updateToken)){tokenError=true}
        else{updateToken="";updateSettings=false;scope.launch{readyUpdate=updater.prepare();dialog=if(readyUpdate!=null)"Actualización disponible" else "Sin actualización disponible o no se pudo consultar"}}
    }){Text("Guardar y comprobar")}},dismissButton={TextButton(onClick={updateSettings=false;updateToken=""}){Text("Cerrar")}})
    if(readingChapter==null)selectedWork?.let { work ->
        AlertDialog(onDismissRequest={selectedWork=null},title={Text(work.title,maxLines=2)},text={
            LazyColumn(Modifier.heightIn(max=380.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                val result=chapterResult
                if(result==null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else {
                    if(result.chapters.isEmpty()) item { Text(if(result.status==Status.BLOCKED) "Acceso restringido" else "Sin episodios encontrados") }
                    if(!result.complete && result.chapters.isNotEmpty()) item { Text("Índice parcial",style=MaterialTheme.typography.labelSmall) }
                    items(CatalogPolicy.chapterGroups(result.chapters)) { variants ->
                        val chapter=variants.first()
                        var expanded by remember(chapter.id){mutableStateOf(false)}
                        Row(Modifier.fillMaxWidth().clickable{if(variants.size==1)readChapter(chapter) else expanded=!expanded}.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Icon(Icons.Outlined.MenuBook,"Episodio",tint=Green)
                            Spacer(Modifier.width(8.dp))
                            Text(chapter.title.ifBlank{chapter.number.orEmpty()},modifier=Modifier.weight(1f))
                            chapter.language?.let{Text(it,style=MaterialTheme.typography.labelSmall)}
                            if(variants.size>1)Text(" · "+variants.size,style=MaterialTheme.typography.labelSmall)
                        }
                        AnimatedVisibility(expanded) {
                            Column{variants.forEachIndexed { i,v ->
                                TextButton(onClick={readChapter(v)}){Text("Edición "+(i+1)+" · "+v.source)}
                            }}
                        }
                    }
                }
            }
        },confirmButton={chapterResult?.chapters?.minByOrNull { it.number?.toDoubleOrNull() ?: Double.MAX_VALUE }?.let { first -> TextButton(onClick={readChapter(first)}){Text("Leer capítulo "+first.number.orEmpty())} }},dismissButton={IconButton(onClick={selectedWork=null}){Icon(Icons.Outlined.Close,"Cerrar")}})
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
@Composable private fun WorkCover(w:Work,modifier:Modifier,saved:Boolean,onOpen:()->Unit,onSave:()->Unit,showSave:Boolean=true){
    var lookup by remember(w) { mutableStateOf(w.cover == null) }
    val published by produceState<String?>(null, w, lookup) {
        if (lookup && bundledCover(w) == null) value = PublishedImages.publishedCover(w)
    }
    val cover = coverModel(w, published ?: w.cover)
    var failed by remember(cover){mutableStateOf(false)}
    Box(modifier.shadow(3.dp,RoundedCornerShape(13.dp)).border(2.dp,Paper,RoundedCornerShape(13.dp)).clip(RoundedCornerShape(13.dp)).background(Sage).clickable(onClick=onOpen).semantics{contentDescription=w.title}){
        if(cover!=null&&!failed){
            AsyncImage(cover,w.title,Modifier.fillMaxSize(),contentScale=ContentScale.Crop,onError={failed=true;lookup=true})
        }else{
            Icon(Icons.Outlined.MenuBook,null,modifier=Modifier.align(Alignment.Center).size(32.dp),tint=Green)
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,Color(0xCC263D2F)))).padding(start=6.dp,end=if(showSave)35.dp else 6.dp,top=18.dp,bottom=7.dp)){
            Text(w.title,color=Color.White,style=MaterialTheme.typography.labelSmall,maxLines=2)
        }
        if(showSave)IconButton(onClick=onSave,modifier=Modifier.align(Alignment.BottomEnd).padding(4.dp).size(31.dp).background(Paper,CircleShape)){
            Icon(if(saved)Icons.Outlined.Favorite else Icons.Outlined.Add,if(saved)"Quitar "+w.title else "Guardar "+w.title,tint=if(saved)Coral else Green,modifier=Modifier.size(17.dp))
        }
    }
}


private fun bundledCover(work: Work): Int? = if (work.source == "WEBTOON") when (EpisodeIndex.workId(work.url)) {
            "1718" -> R.drawable.cover_1718
            "7948" -> R.drawable.cover_7948
            "2154" -> R.drawable.cover_2154
            "1320" -> R.drawable.cover_1320
            "679" -> R.drawable.cover_679
            "2135" -> R.drawable.cover_2135
            else -> null
        } else null


@Composable private fun coverModel(work: Work, coverUrl: String? = work.cover): Any? {
    val context = LocalContext.current
    return remember(work, coverUrl) {
        bundledCover(work) ?: coverUrl?.let { url ->
            coil.request.ImageRequest.Builder(context).data(url).apply {
                Sources.match(work.url)?.let { setHeader("Referer", it.root) }
            }.build()
        }
    }
}
