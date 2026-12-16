package com.osorio.freemanga

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.launch

@Composable
internal fun ClubWorks(works: List<Work>, enabled: Set<String>, onOpen: (Work) -> Unit,
    isSaved: (Work) -> Boolean, onSave: (Work) -> Unit, next: String? = null, onMore: () -> Unit = {}) {
    val enriched = zonaWorksWithMetadata(works, inspect = !enabled.containsAll(ContentPreferences.categories))
    val visible = remember(enriched, enabled) { WorkIdentity(enriched.filter { ContentPreferences.allows(it, enabled) }).works }
    val row = rememberLazyListState()
    AutoPage(true, next != null, next, { row.nearEnd(3) }, onMore)
    if (visible.isNotEmpty()) LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        items(visible, key = CatalogStore::workKey) { work ->
            WorkCover(work, Modifier.width(108.dp).height(151.dp), isSaved(work), { onOpen(work) }, { onSave(work) })
        }
    }
}

@Composable
private fun CommunityMedia(media: List<NewsMedia>, open: (String) -> Unit) {
    val context = LocalContext.current
    var playing by remember { mutableStateOf<String?>(null) }
    var zoom by remember { mutableStateOf<NewsMedia?>(null) }
    media.forEach { item -> key(item.url) {
        PublishedMediaCard(item, playing == item.url, { playing = if (playing == item.url) null else item.url },
            { zoom = item }, { if (!openPublished(context, item.url)) open(item.url) })
    } }
    zoom?.let { image ->
        Dialog(onDismissRequest = { zoom = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxWidth().fillMaxHeight(.88f)) {
                Column {
                    IconButton(onClick = { zoom = null }, Modifier.align(Alignment.End)) { Icon(Icons.Outlined.Close, tr("Cerrar")) }
                    AsyncImage(image.url, image.label, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            }
        }
    }
}

@Composable
internal fun CommunityPostCard(post: ClubPost, enabled: Set<String>, onWork: (Work) -> Unit,
    isSaved: (Work) -> Boolean, onSave: (Work) -> Unit, onDiscussion: () -> Unit, open: (String) -> Unit) {
    Panel(horizontalPadding = 0.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (post.author.isNotBlank()) Text(post.author, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelMedium)
            if (post.title.isNotBlank()) Text(tr(post.title), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleMedium)
            if (post.body.isNotBlank()) Text(post.body, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 8)
            CommunityMedia(post.media, open)
            ClubWorks(post.works, enabled, onWork, isSaved, onSave)
            TextButton(onClick = onDiscussion) {
                Icon(Icons.Outlined.ChatBubbleOutline, null)
                Spacer(Modifier.width(8.dp))
                Text(tr("Comentarios") + post.replies.size.takeIf { it > 0 }?.let { " · $it" }.orEmpty())
            }
        }
    }
}

@Composable
internal fun ClubDetailDialog(club: Club, board: ClubBoard?, checked: Boolean, enabled: Set<String>,
    onOpenWork: (Work) -> Unit, isSaved: (Work) -> Boolean, onSave: (Work) -> Unit, onDiscussion: (ClubPost) -> Unit,
    open: (String) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var projects by remember(club.url, board) { mutableStateOf(board?.works.orEmpty()) }
    var next by remember(club.url, board) { mutableStateOf(board?.nextProjects) }
    val seen = remember(club.url, board) { mutableSetOf<String>() }
    var loadingProjects by remember(club.url, board) { mutableStateOf(false) }
    fun more() {
        val cursor = next ?: return
        if (loadingProjects || !seen.add(cursor)) return
        loadingProjects = true
        scope.launch {
            try {
                val page = CommunityBoards.moreProjects(club, cursor)
                projects = CatalogPolicy.unique(projects + page.works)
                next = page.next?.takeUnless { it in seen }
            } finally {
                loadingProjects = false
            }
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().fillMaxHeight(.92f), color = LocalReaderTheme.current.paper) {
            Column(Modifier.padding(vertical = 10.dp)) {
                CommunityHeader(club.title, onClose)
                if (!checked) LinearProgressIndicator(Modifier.fillMaxWidth())
                LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    board?.description?.takeIf(String::isNotBlank)?.let { desc -> item { Text(desc, Modifier.padding(horizontal = 16.dp)) } }
                    if (projects.isNotEmpty() || next != null) item("works") {
                        ClubWorks(projects, enabled, onOpenWork, isSaved, onSave, next.takeUnless { loadingProjects }, ::more)
                    }
                    items(board?.posts.orEmpty(), key = ClubPost::url) { post ->
                        CommunityPostCard(post, enabled, onOpenWork, isSaved, onSave, { onDiscussion(post) }, open)
                    }
                    if (checked && projects.isEmpty() && next == null && board?.posts.isNullOrEmpty()) item { EndOfResults() }
                }
            }
        }
    }
}

@Composable
internal fun ClubDiscussionDialog(seed: ClubPost, enabled: Set<String>, onOpenWork: (Work) -> Unit,
    isSaved: (Work) -> Boolean, onSave: (Work) -> Unit, open: (String) -> Unit, onClose: () -> Unit) {
    var post by remember(seed.url) { mutableStateOf(seed) }
    var loading by remember(seed.url) { mutableStateOf(false) }
    var request by remember(seed.url) { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    val visited = remember(seed.url) { mutableSetOf<String>() }
    LaunchedEffect(seed.url, request) {
        val cursor = post.nextReplies
        if (cursor != null && !visited.add(cursor)) return@LaunchedEffect
        loading = true
        try { post = CommunityBoards.discussion(post, cursor) } finally { loading = false }
    }
    AutoPage(true, !loading && post.nextReplies?.let { it !in visited } == true,
        post.nextReplies, { list.nearEnd() }) { request++ }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().fillMaxHeight(.92f), color = LocalReaderTheme.current.paper) {
            Column(Modifier.padding(vertical = 10.dp)) {
                CommunityHeader(post.title.ifBlank { tr("Comentarios") }, onClose)
                LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (post.body.isNotBlank() || post.media.isNotEmpty() || post.works.isNotEmpty()) item("post") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (post.body.isNotBlank()) Text(post.body)
                            CommunityMedia(post.media, open)
                            ClubWorks(post.works, enabled, onOpenWork, isSaved, onSave)
                        }
                    }
                    items(post.replies, key = ClubReply::id) { reply ->
                        Panel {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (reply.author.isNotBlank()) Text(reply.author, style = MaterialTheme.typography.titleSmall)
                                if (reply.body.isNotBlank()) Text(reply.body)
                                CommunityMedia(reply.media, open)
                            }
                        }
                    }
                    if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    if (!loading && post.replies.isEmpty()) item { EndOfResults() }
                }
            }
        }
    }
}

@Composable
private fun CommunityHeader(title: String, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2)
        IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, tr("Cerrar")) }
    }
}
