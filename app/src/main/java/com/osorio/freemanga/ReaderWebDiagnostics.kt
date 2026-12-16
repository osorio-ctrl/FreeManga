package com.osorio.freemanga

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.webkit.ConsoleMessage
import android.webkit.WebView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import org.json.JSONTokener

/** Local, read-only telemetry. No image URLs, response bodies, cookies, tokens,
 * screenshots, hidden reader state, or content copied from the publisher. */
internal class ReaderWebDiagnostics{
    val events=mutableStateMapOf<String,Int>()
    var dom by mutableStateOf("")
        private set
    fun clear(){events.clear();dom=""}
    fun record(kind:String,host:String){
        val key=(kind+" · "+host).take(180)
        if(key in events||events.size<60)events[key]=(events[key]?:0)+1
    }
    fun console(message:ConsoleMessage){
        if(message.messageLevel()!=ConsoleMessage.MessageLevel.ERROR&&message.messageLevel()!=ConsoleMessage.MessageLevel.WARNING)return
        val text=message.message().lowercase()
        val kind=when{
            "cors" in text||"cross-origin" in text->"CORS"
            "content security policy" in text->"CSP"
            "mixed content" in text->"Mixed content"
            "uncaught" in text||"typeerror" in text||"referenceerror" in text->"JavaScript exception"
            "failed to load" in text->"Resource load error"
            else->"Console "+message.messageLevel().name
        }
        record(kind,Sources.host(message.sourceId()).orEmpty())
    }
    fun sample(view:WebView){
        if(!PublishedExternalReader.allowed(view.url.orEmpty()))return
        view.evaluateJavascript(SCRIPT){raw->
            runCatching{
                val obj=JSONObject(JSONTokener(raw).nextValue() as String)
                dom="DOM: "+obj.optString("ready")+" · images "+obj.optInt("images")+
                    " · loaded "+obj.optInt("loaded")+" · failed "+obj.optInt("failed")+
                    " · pending "+obj.optInt("pending")+" · canvas "+obj.optInt("canvas")+
                    " · frames "+obj.optInt("frames")
            }
        }
    }
    fun report()=buildString{
        appendLine("JavaScript: enabled")
        appendLine(dom)
        events.toSortedMap().forEach{(k,v)->appendLine("$k ×$v")}
    }
    companion object{
        private const val SCRIPT="""JSON.stringify({
            ready:document.readyState,
            images:document.images.length,
            loaded:Array.from(document.images).filter(i=>i.complete&&i.naturalWidth>0).length,
            failed:Array.from(document.images).filter(i=>i.complete&&i.naturalWidth===0).length,
            pending:Array.from(document.images).filter(i=>!i.complete).length,
            canvas:document.querySelectorAll('canvas').length,
            frames:document.querySelectorAll('iframe').length
        })"""
    }
}
@Composable internal fun ReaderDiagnosticsPanel(diagnostics:ReaderWebDiagnostics){
    val context=LocalContext.current
    Surface(color=MaterialTheme.colorScheme.surfaceVariant){
        Column(Modifier.fillMaxWidth().padding(10.dp)){
            Text(tr("Diagnóstico del lector"),style=MaterialTheme.typography.titleSmall)
            Text(diagnostics.report(),Modifier.heightIn(max=160.dp).verticalScroll(rememberScrollState()),
                style=MaterialTheme.typography.bodySmall)
            TextButton(onClick={
                val clipboard=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Reader diagnostics",diagnostics.report()))
            }){Text(tr("Copiar diagnóstico"))}
        }
    }
}
