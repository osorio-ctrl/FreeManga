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

/** Session-only reader for images explicitly selected through Android's document picker. */
@Composable
fun LocalComicReader(pages: List<Uri>, onClose: () -> Unit) {
    if(pages.isEmpty())return
    var vertical by remember { mutableStateOf(true) }
    var rtl by remember { mutableStateOf(false) }
    val pager=rememberPagerState(pageCount={pages.size})
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF171511)).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=onClose){Icon(Icons.Outlined.Close,"Cerrar",tint=Color.White)}
                Spacer(Modifier.weight(1f))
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
                LazyColumn(Modifier.weight(1f).fillMaxWidth()){
                    itemsIndexed(pages){i,uri->
                        var ratio by remember(uri){mutableFloatStateOf(.7f)}
                        AsyncImage(model=uri,contentDescription="Página ${i+1}",
                            modifier=Modifier.fillMaxWidth().aspectRatio(ratio),
                            contentScale=ContentScale.Fit,
                            onSuccess={s->val d=s.result.drawable;if(d.intrinsicWidth>0&&d.intrinsicHeight>0)ratio=(d.intrinsicWidth.toFloat()/d.intrinsicHeight).coerceIn(.02f,10f)})
                    }
                }
            }else{
                HorizontalPager(state=pager,reverseLayout=rtl,modifier=Modifier.weight(1f).fillMaxWidth()){i->
                    AsyncImage(model=pages[i],contentDescription="Página ${i+1}",modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                }
            }
        }
    }
}
