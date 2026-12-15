package com.osorio.freemanga

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.ViewStream
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.CachePolicy
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import coil.size.Dimension
import coil.size.Size
import androidx.compose.foundation.lazy.rememberLazyListState

/** Session-only reader for images explicitly selected through Android's document picker. */
@Composable
fun LocalComicReader(pages: List<Uri>, credit:String="", progressKey:String?=null, referer:String?=null, onClose: () -> Unit) {
    if(pages.isEmpty())return
    var vertical by remember { mutableStateOf(true) }
    var rtl by remember { mutableStateOf(false) }
    val context=LocalContext.current
    val prefs=remember{context.getSharedPreferences("reading-progress",0)}
    val initial=remember(progressKey,pages){(progressKey?.let{prefs.getInt(it,0)}?:0).coerceIn(0,pages.lastIndex)}
    val pager=rememberPagerState(initialPage=initial,pageCount={pages.size})
    val scroll=rememberLazyListState(initialFirstVisibleItemIndex=initial)
    LaunchedEffect(vertical,pager.currentPage,scroll.firstVisibleItemIndex){
        progressKey?.let{prefs.edit().putInt(it,if(vertical)scroll.firstVisibleItemIndex else pager.currentPage).apply()}
    }
    val displayWidth = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    fun imageModel(uri: Uri, attempt: Int = 0) = ImageRequest.Builder(context).data(uri).apply {
        if (uri.scheme == "https") {
            referer?.let { setHeader("Referer", it) }
            diskCachePolicy(CachePolicy.DISABLED)
        }
        size(Size(Dimension.Pixels(displayWidth.coerceAtLeast(1)), Dimension.Undefined))
        if (attempt > 0) memoryCachePolicy(CachePolicy.WRITE_ONLY)
    }.build()
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF171511)).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=onClose){Icon(Icons.Outlined.Close,"Cerrar",tint=Color.White)}
                if(credit.isNotBlank())Text(credit,color=Color.White,style=MaterialTheme.typography.labelSmall,modifier=Modifier.weight(1f),maxLines=2) else Spacer(Modifier.weight(1f))
                IconButton(onClick={vertical=!vertical}){
                    Icon(if(vertical)Icons.Outlined.MenuBook else Icons.Outlined.ViewStream,
                        if(vertical)"Lectura por páginas" else "Lectura vertical",tint=Color.White)
                }
                if(!vertical){
                    Text("${pager.currentPage+1}/${pages.size}",color=Color.White)
                    IconButton(onClick={rtl=!rtl}){Icon(Icons.Outlined.SwapHoriz,if(rtl)"Cambiar a izquierda-derecha" else "Cambiar a derecha-izquierda",tint=Color.White)}
                }
            }
            if(vertical){
                LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=scroll){
                    itemsIndexed(pages){i,uri->
                        var ratio by remember(uri){mutableFloatStateOf(.7f)}
                        var failed by remember(uri) { mutableStateOf(false) }
                        var attempt by remember(uri) { mutableIntStateOf(0) }
                        val model = remember(uri, attempt, displayWidth) { imageModel(uri, attempt) }
                        Box(Modifier.fillMaxWidth().aspectRatio(ratio), contentAlignment = Alignment.Center) {
                            AsyncImage(model = model, contentDescription = "Página ${i + 1}",
                                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
                                onError = { failed = true },
                                onSuccess = { result ->
                                    failed = false
                                    val image = result.result.drawable
                                    if (image.intrinsicWidth > 0 && image.intrinsicHeight > 0)
                                        ratio = (image.intrinsicWidth.toFloat() / image.intrinsicHeight).coerceIn(.01f, 10f)
                                })
                            if (failed) TextButton(onClick = { failed = false; attempt++ }) {
                                Text("Reintentar página ${i + 1}", color = Color.White)
                            }
                        }
                    }
                }
            }else{
                HorizontalPager(state=pager,reverseLayout=rtl,modifier=Modifier.weight(1f).fillMaxWidth()){i->
                    AsyncImage(model=imageModel(pages[i]),contentDescription="Página ${i+1}",modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                }
            }
        }
    }
}
