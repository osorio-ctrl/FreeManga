package com.osorio.freemanga

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.text.Normalizer
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

internal data class Article(val title: String, val url: String, val tags: List<String>, val summary: String, val date: Long, val image:String?=null, val media:List<NewsMedia> = emptyList(), val paragraphs:List<String> = emptyList())
internal object CommunityFeed {
    private val client = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).followRedirects(false).build()
    private const val newsFeed = "https://www.animenewsnetwork.com/news/rss.xml?ann-edition=w"
    fun cachedNews(context:Context)=parseNews(context.getSharedPreferences("community-cache",0).getString("rss","").orEmpty())
    suspend fun news(context: Context): List<Article> {
        val response = fetchPublic(client, newsFeed, "application/rss+xml, application/xml")
        val prefs = context.getSharedPreferences("community-cache", 0)
        if (response.status == Status.OK) {
            val articles = parseNews(response.body)
            if (articles.isNotEmpty()) {
                prefs.edit().putString("rss", response.body).apply()
                return articles
            }
        }
        return parseNews(prefs.getString("rss", "").orEmpty())
    }

    fun parseNews(body: String): List<Article> = Jsoup.parse(body, "", Parser.xmlParser()).select("item").mapNotNull { row ->
        val url = row.selectFirst("link")?.text().orEmpty()
        val title = row.selectFirst("title")?.text().orEmpty()
        if (Sources.host(url) != "animenewsnetwork.com" || title.isBlank()) return@mapNotNull null
        val date = runCatching {
            ZonedDateTime.parse(row.selectFirst("pubDate")?.text().orEmpty(), DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond()
        }.getOrDefault(0)
        val description=Jsoup.parse(row.selectFirst("description")?.text().orEmpty(),url)
        val media=NewsMediaParser.feedMedia(row,url)
        val image=media.firstOrNull{it.kind==NewsMediaKind.IMAGE||it.kind==NewsMediaKind.GIF}?.url
            ?: description.selectFirst("img")?.absUrl("src")?.takeIf(PublishedImages::validUrl)
        Article(title,url,row.select("category").eachText(),description.text(),date,image,media,NewsMediaParser.feedParagraphs(row,url))
    }.distinctBy(Article::url).sortedByDescending(Article::date)

    private fun words(text: String) = " " + Normalizer.normalize(text, Normalizer.Form.NFD).lowercase()
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim() + " "

    fun about(article: Article, works: List<Work>): Boolean {
        val text = words(article.title + " " + article.summary)
        return works.any { work ->
            (listOf(work.title) + work.aliases).map(::words).any { title -> title.trim().length >= 4 && title in text }
        }
    }
}

@Composable internal fun NewsScreen(
    works:List<Work>,chapters:List<Pair<Work,ChapterLink>>,articles:List<Article>,
    loading:Boolean,onRefresh:()->Unit,onArticle:(Article)->Unit,read:(Work,ChapterLink)->Unit
){
    var filter by remember { mutableStateOf("Todos") }
    val matches=remember(articles,filter,works){when(filter){
        "Todos"->articles
        "Mis obras"->articles.filter{CommunityFeed.about(it,works)}
        else->articles.filter{it.tags.any{tag->tag.equals(filter,true)}}
    }}
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize().padding(horizontal=16.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(top=56.dp,bottom=16.dp)){
        item("filters"){
            LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                items(listOf("Todos","Mis obras","Anime","Manga")){name->
                    FilterChip(filter==name,{filter=name},label={Text(tr(name))})
                }
            }
        }
        if(filter in listOf("Todos","Mis obras")&&chapters.isNotEmpty()){
            item("chapter-title"){Text(tr("Capítulos de tu biblioteca"),style=MaterialTheme.typography.titleMedium)}
            item("chapter-shelf"){LibraryChapterShelf(chapters,read)}
        }
        if(loading&&articles.isEmpty())item("loading"){LinearProgressIndicator(Modifier.fillMaxWidth())}
        else if(matches.isEmpty())item("empty"){Text(tr(if(articles.isEmpty())"Las noticias no están disponibles ahora." else "Sin novedades para esta sección."))}
        items(matches,key=Article::url){article->NewsArticleCard(article){onArticle(article)}}
        item("refresh"){TextButton(onClick=onRefresh,enabled=!loading){Text(tr("Actualizar noticias"))}}
    }
}

@Composable internal fun LibraryChapterShelf(chapters:List<Pair<Work,ChapterLink>>,read:(Work,ChapterLink)->Unit){
    LazyRow(horizontalArrangement=Arrangement.spacedBy(10.dp)){
        items(chapters.distinctBy{(w,c)->CatalogStore.workKey(w)+"|"+CatalogPolicy.chapterKey(c)},key={(w,c)->CatalogStore.workKey(w)+"|"+CatalogPolicy.chapterKey(c)}){(work,chapter)->
            Box(Modifier.width(258.dp)){
                ChapterNewsCard(work,chapter){read(work,chapter)}
            }
        }
    }
}
@Composable internal fun ChapterNewsCard(work:Work,chapter:ChapterLink,onRead:()->Unit){
    Panel{
        Row(Modifier.fillMaxWidth().clickable(onClick=onRead).padding(6.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text(work.title,style=MaterialTheme.typography.titleSmall,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(chapter.title.ifBlank{tr("Capítulo")+" "+chapter.number.orEmpty()},style=MaterialTheme.typography.bodySmall,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.ChevronRight,tr("Abrir capítulo"))
        }
    }
}
