package com.osorio.freemanga

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.ui.PlayerView
import com.villamediana.sound.online.NewPipeHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.ServiceList

private data class NewsStreams(val video:String,val audio:String?=null)
private val videoHttp=OkHttpClient.Builder().build()

/** FreeVideo's original HTTP bridge and extractor dependency, with a news-player adapter. */
private suspend fun resolveNewsStreams(url:String):NewsStreams=withContext(Dispatchers.IO){
    NewPipeHttp.init(videoHttp)
    val canonical=NewsMediaParser.youtube(url)
    val info=if(canonical!=null)StreamInfo.getInfo(ServiceList.YouTube,canonical) else StreamInfo.getInfo(url)
    fun usable(s:org.schabi.newpipe.extractor.stream.Stream)=s.isUrl&&s.deliveryMethod==DeliveryMethod.PROGRESSIVE_HTTP&&s.content.startsWith("https://")
    val combined=info.videoStreams.filter(::usable).lastOrNull()
    if(combined!=null)return@withContext NewsStreams(combined.content)
    val video=info.videoOnlyStreams.filter(::usable).lastOrNull()?:error("No public video stream")
    val audio=info.audioStreams.filter(::usable).maxByOrNull{it.averageBitrate}?:error("No public audio stream")
    NewsStreams(video.content,audio.content)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable internal fun EmbeddedNewsVideo(media:NewsMedia,playing:Boolean,onToggle:()->Unit){
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        if(!playing)OutlinedButton(onClick=onToggle,modifier=Modifier.fillMaxWidth()){
            Text("▶ "+media.label.ifBlank{tr("Reproducir")})
        }else{
            val context=LocalContext.current
            var retry by remember(media.url){mutableIntStateOf(0)}
            var failed by remember(media.url,retry){mutableStateOf(false)}
            val streams by produceState<NewsStreams?>(null,media.url,retry){
                try{value=resolveNewsStreams(media.url)}
                catch(e:CancellationException){throw e}
                catch(e:Exception){android.util.Log.w("FreeVideoNews","Extraction failed",e);failed=true}
            }
            val resolved=streams
            if(failed){
                Text(tr("No se pudo reproducir este archivo."))
                TextButton(onClick={retry++}){Text(tr("Reintentar"))}
            }else if(resolved==null)CircularProgressIndicator()
            else{
                val player=remember(resolved){
                    val factory=ProgressiveMediaSource.Factory(DefaultHttpDataSource.Factory().setUserAgent(NewPipeHttp.USER_AGENT))
                    val video=factory.createMediaSource(MediaItem.fromUri(resolved.video))
                    ExoPlayer.Builder(context).build().apply{
                        setMediaSource(resolved.audio?.let{MergingMediaSource(video,factory.createMediaSource(MediaItem.fromUri(it)))}?:video)
                        prepare();playWhenReady=true
                    }
                }
                DisposableEffect(player){
                    val listener=object:Player.Listener{override fun onPlayerError(error:PlaybackException){failed=true}}
                    player.addListener(listener)
                    onDispose{player.removeListener(listener);player.release()}
                }
                AndroidView(factory={PlayerView(it).apply{this.player=player;useController=true}},modifier=Modifier.fillMaxWidth().aspectRatio(16f/9f),onReset=null,onRelease={it.player=null})
            }
            TextButton(onClick=onToggle){Text(tr("Cerrar reproductor"))}
        }
    }
}
