package com.osorio.freemanga

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

/** Public catalog metadata and published episode links only. No remote chapter media. */
class CatalogStore(context:Context):SQLiteOpenHelper(context.applicationContext,"catalog-v1.db",null,3){
    override fun onCreate(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE works (id TEXT PRIMARY KEY, source TEXT NOT NULL, payload TEXT NOT NULL, seen INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE episodes (work_id TEXT NOT NULL, id TEXT NOT NULL, payload TEXT NOT NULL, first_seen INTEGER NOT NULL, PRIMARY KEY(work_id,id))")
        db.execSQL("CREATE TABLE source_state (source TEXT PRIMARY KEY, status TEXT NOT NULL, checked INTEGER NOT NULL, reason TEXT)")
        db.execSQL("CREATE INDEX episode_recent ON episodes(first_seen)")
        createFeed(db)
        createEditionIndex(db)
    }
    private fun createFeed(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE IF NOT EXISTS rotating_feed (id TEXT PRIMARY KEY, source TEXT NOT NULL, payload TEXT NOT NULL, seen INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS rotating_feed_source ON rotating_feed(source)")
    }
    private fun createEditionIndex(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS edition_links (root TEXT NOT NULL, edition TEXT NOT NULL, PRIMARY KEY(root,edition))")
        db.execSQL("CREATE INDEX IF NOT EXISTS edition_links_reverse ON edition_links(edition)")
        db.execSQL("CREATE TABLE IF NOT EXISTS tracked_refresh (work TEXT PRIMARY KEY, checked INTEGER NOT NULL DEFAULT 0, discovered INTEGER NOT NULL DEFAULT 0)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createFeed(db)
        if (oldVersion < 3) createEditionIndex(db)
    }

    internal fun rememberEdition(root: Work, edition: Work) {
        if (!valid(root) || !valid(edition) || workKey(root) == workKey(edition)) return
        val values = ContentValues().apply { put("root", workKey(root)); put("edition", workKey(edition)) }
        writableDatabase.insertWithOnConflict("edition_links", null, values, SQLiteDatabase.CONFLICT_IGNORE)
    }

    internal fun linkedEditions(work: Work): List<Work> {
        val key = workKey(work)
        val sql = """SELECT payload FROM works WHERE id IN (
            SELECT edition FROM edition_links WHERE root = ?
            UNION SELECT root FROM edition_links WHERE edition = ?
            UNION SELECT edition FROM edition_links WHERE root IN (SELECT root FROM edition_links WHERE edition = ?)
        ) ORDER BY seen DESC"""
        return readableDatabase.rawQuery(sql, arrayOf(key, key, key)).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    val edition = runCatching { decodeWork(JSONObject(rows.getString(0))) }.getOrNull() ?: continue
                    if (valid(edition) && workKey(edition) != key && !MangaDexSupport.hidden(edition)) add(edition)
                }
            }
        }
    }

    internal fun refreshTimes(work: Work): Pair<Long, Long> =
        readableDatabase.rawQuery("SELECT checked,discovered FROM tracked_refresh WHERE work=?", arrayOf(workKey(work)))
            .use { if (it.moveToFirst()) it.getLong(0) to it.getLong(1) else 0L to 0L }

    internal fun markRefreshed(work: Work, now: Long, discovered: Boolean) {
        val db = writableDatabase
        val key = workKey(work)
        val row = ContentValues().apply { put("work", key); put("checked", 0L) }
        db.insertWithOnConflict("tracked_refresh", null, row, SQLiteDatabase.CONFLICT_IGNORE)
        db.update("tracked_refresh", ContentValues().apply {
            put("checked", now)
            if (discovered) put("discovered", now)
        }, "work=?", arrayOf(key))
    }
    // Separate temporary feed from persistent work/chapter/history records.
    fun hasFeed(source:Source):Boolean=readableDatabase.rawQuery("SELECT 1 FROM rotating_feed WHERE source=? LIMIT 1",arrayOf(source.name)).use{it.moveToFirst()}
    fun replaceFeed(source:Source,works:List<Work>):Boolean {
        val rows=CatalogPolicy.unique(works.filter{valid(it)&&it.source==source.name&&it.title.isNotBlank()}).take(125)
        if(rows.isEmpty())return false
        val db=writableDatabase
        db.beginTransaction()
        try{
            val previous = if (source.name == "MangaDex") {
                val keys = rows.map(::workKey)
                val parameters = keys.joinToString(",") { "?" }
                db.rawQuery("SELECT id,payload FROM works WHERE id IN ($parameters)", keys.toTypedArray()).use { cursor ->
                    buildMap {
                        while (cursor.moveToNext()) {
                            val work = runCatching { decodeWork(JSONObject(cursor.getString(1))) }.getOrNull()
                            if (work != null) put(cursor.getString(0), work)
                        }
                    }
                }
            } else emptyMap()
            db.delete("rotating_feed","source=?",arrayOf(source.name))
            val now=System.currentTimeMillis()
            for(w in rows)db.insertOrThrow("rotating_feed",null,ContentValues().apply{
                val key = workKey(w)
                val metadata = previous[key]?.let { CatalogPolicy.mergeMetadata(it, w) } ?: w
                put("id",key);put("source",source.name);put("payload",encodeWork(metadata).toString());put("seen",now)
            })
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
        return true
    }
    fun feedWorks():List<Work>{
        val db=readableDatabase
        return Sources.all.flatMap{source->
            val table=if(hasFeed(source))"rotating_feed" else "works"
            db.rawQuery("SELECT payload FROM "+table+" WHERE source=? ORDER BY seen DESC LIMIT 125",arrayOf(source.name)).use{c->
                buildList<Work>{while(c.moveToNext())runCatching{decodeWork(JSONObject(c.getString(0)))}.getOrNull()?.takeIf{valid(it)}?.let{add(it)}}
            }
        }
    }
    companion object{
        fun workKey(w:Work)=CatalogPolicy.canonical(w.url)
        fun encodeWork(w:Work)=JSONObject().put("title",w.title).put("url",w.url).put("source",w.source)
            .put("cover",w.cover.orEmpty()).put("language",w.language.orEmpty()).put("aliases",JSONArray(w.aliases))
            .put("category", w.category).put("genres", JSONArray(w.genres)).put("artists", JSONArray(w.artists))
            .put("ranks", JSONObject(w.ranks)).put("verified", w.verified)
            .put("references",JSONArray(w.references)).put("translations",JSONArray(w.translations))
        fun decodeWork(o:JSONObject):Work{
            fun strings(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            val ranks = o.optJSONObject("ranks")?.let { r -> r.keys().asSequence().associateWith(r::getInt) }.orEmpty()
            return Work(o.getString("title"),o.getString("url"),o.getString("source"),o.optString("cover").ifBlank{null},
                o.optString("language").ifBlank{null},strings("aliases"), o.optString("category"), strings("genres"), strings("artists"), ranks, o.optBoolean("verified"), strings("references"), strings("translations"))
        }
        fun valid(w:Work)=WebPublic.owner(w.url,w.source) != null
        private fun encodeChapter(c:ChapterLink)=JSONObject().put("id",c.id).put("title",c.title).put("number",c.number.orEmpty())
            .put("volume",c.volume.orEmpty()).put("language",c.language.orEmpty()).put("url",c.url).put("source",c.source).put("pages", c.expectedPages ?: -1).put("publishedNumber",c.publishedNumber)
        private fun decodeChapter(o:JSONObject)=ChapterLink(o.getString("id"),o.getString("title"),o.optString("number").ifBlank{null},
            o.optString("volume").ifBlank{null},o.optString("language").ifBlank{null},o.getString("url"),o.getString("source"), o.optInt("pages", -1).takeIf { it > 0 }, o.optBoolean("publishedNumber", o.getString("source") != "WEBTOON"))
    }
    fun save(result:CatalogResult){
        val now=System.currentTimeMillis()
        val db=writableDatabase
        db.beginTransaction()
        try{
            db.insertWithOnConflict("source_state",null,ContentValues().apply{
                put("source",result.source.name);put("status",result.status.name);put("checked",now);put("reason",result.reason)
            },SQLiteDatabase.CONFLICT_REPLACE)
            if(result.status==Status.OK&&!result.cached)result.works.filter{valid(it)&&it.source==result.source.name}.forEach{w->
                val previous = db.rawQuery("SELECT payload FROM works WHERE id=?", arrayOf(workKey(w))).use { cursor ->
                    if (cursor.moveToFirst()) runCatching { decodeWork(JSONObject(cursor.getString(0))) }.getOrNull() else null
                }
                val merged = previous?.let { CatalogPolicy.mergeMetadata(it, w) } ?: w
                db.insertWithOnConflict("works",null,ContentValues().apply{
                    put("id",workKey(merged));put("source",merged.source);put("payload",encodeWork(merged).toString());put("seen",now)
                },SQLiteDatabase.CONFLICT_REPLACE)
            }
            // Do not erase old metadata when a source fails, or when a page is incomplete.
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    private fun updateFeedMetadata(db: SQLiteDatabase, work: Work) {
        val args = arrayOf(workKey(work), work.source)
        val previous = db.rawQuery("SELECT payload FROM rotating_feed WHERE id=? AND source=?", args).use { cursor ->
            if (cursor.moveToFirst()) runCatching { decodeWork(JSONObject(cursor.getString(0))) }.getOrNull() else null
        } ?: return
        db.update("rotating_feed", ContentValues().apply {
            put("payload", encodeWork(CatalogPolicy.mergeMetadata(previous, work)).toString())
        }, "id=? AND source=?", args)
    }

    internal fun refreshMangaDexMetadata(works: List<Work>) {
        if (works.isEmpty()) return
        val source = Sources.all.single { it.name == "MangaDex" }
        val db = writableDatabase
        db.beginTransaction()
        try {
            save(CatalogResult(source, works, Status.OK))
            works.filter { it.source == source.name && valid(it) }.forEach { updateFeedMetadata(db, it) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Persist a selected work's inspected metadata and index as one transaction.
     * Never change work identity or mark a failed inspection as successful. */
    internal fun saveInspection(requested:Work,inspection:WorkInspection){
        val work=inspection.work
        val source=WebPublic.owner(requested.url,requested.source)?:return
        if(!valid(requested)||!valid(work)||requested.source!=work.source||workKey(requested)!=workKey(work))return
        if(inspection.chapters.status in setOf(Status.BLOCKED,Status.ERROR))return
        val db=writableDatabase
        db.beginTransaction()
        try{
            save(CatalogResult(source,listOf(work),Status.OK))
            if (work.source == "MangaDex") updateFeedMetadata(db, work)
            saveChapters(requested,inspection.chapters)
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    fun saveChapters(work:Work,result:ChapterResult){
        if(!valid(work)||result.status!=Status.OK)return
        val db=writableDatabase;val now=System.currentTimeMillis()
        db.beginTransaction()
        try{
            val validChapters = result.chapters.filter { chapter ->
                WebPublic.owner(chapter.url,chapter.source) != null &&
                    (chapter.source == work.source || (work.source == "MangaDex" &&
                        MangaDexSupport.externalChapter(chapter.url, chapter.title, chapter.number, chapter.volume, chapter.language) != null))
            }
            // Replace a confirmed complete index only, preserving history in ReadingLog.
            if(result.complete&&validChapters.isNotEmpty()){
                val keep=validChapters.map(CatalogPolicy::chapterKey).toSet()
                db.rawQuery("SELECT id FROM episodes WHERE work_id=?",arrayOf(workKey(work))).use{cursor->
                    val stale=mutableListOf<String>()
                    while(cursor.moveToNext())if(cursor.getString(0) !in keep)stale.add(cursor.getString(0))
                    stale.forEach{db.delete("episodes","work_id=? AND id=?",arrayOf(workKey(work),it))}
                }
            }
            validChapters.forEach{c->
                val id=CatalogPolicy.chapterKey(c)
                val value=ContentValues().apply{put("payload",encodeChapter(c).toString())}
                if(db.update("episodes",value,"work_id=? AND id=?",arrayOf(workKey(work),id))==0){
                    value.put("work_id",workKey(work));value.put("id",id);value.put("first_seen",now)
                    db.insertWithOnConflict("episodes",null,value,SQLiteDatabase.CONFLICT_IGNORE)
                }
            }
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    fun replaceRanking(source: Source, ranked: List<Work>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val rankings = ranked.associateBy(::workKey)
            db.rawQuery("SELECT id,payload FROM works WHERE source=?", arrayOf(source.name)).use { rows ->
                while (rows.moveToNext()) {
                    val id = rows.getString(0)
                    if (id in rankings) continue
                    val work = runCatching { decodeWork(JSONObject(rows.getString(1))) }.getOrNull() ?: continue
                    if (work.ranks.isEmpty()) continue
                    val value = ContentValues().apply { put("payload", encodeWork(work.copy(ranks = emptyMap())).toString()) }
                    db.update("works", value, "id=?", arrayOf(id))
                }
            }
            save(CatalogResult(source, ranked, Status.OK))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun hasWorks(ids: Collection<String>): Set<String> {
        if (ids.isEmpty()) return emptySet()
        return ids.chunked(200).flatMap { batch ->
            val params = batch.joinToString(",") { "?" }
            readableDatabase.rawQuery("SELECT id,payload FROM works WHERE id IN ($params)", batch.toTypedArray()).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val work = runCatching { decodeWork(JSONObject(cursor.getString(1))) }.getOrNull()
                        if (work?.verified == true) add(cursor.getString(0))
                    }
                }
            }
        }.toSet()
    }

    fun search(query:String,limit:Int=Int.MAX_VALUE):List<Work>{
        val out=mutableListOf<Work>()
        readableDatabase.rawQuery("SELECT payload FROM works ORDER BY seen DESC",null).use{c->
            while(c.moveToNext()&&out.size<limit){
                runCatching{decodeWork(JSONObject(c.getString(0)))}.getOrNull()?.takeIf{valid(it) && CatalogPolicy.matches(it,query)}?.let{out.add(it)}
            }
        }
        return out
    }
    fun chapters(work:Work):List<ChapterLink>{
        val out=mutableListOf<ChapterLink>()
        readableDatabase.rawQuery("SELECT payload FROM episodes WHERE work_id=?",arrayOf(workKey(work))).use{c->
            while(c.moveToNext())runCatching{decodeChapter(JSONObject(c.getString(0)))}.getOrNull()?.let{out.add(it)}
        }
        return ChapterOrder.sorted(out)
    }
    fun recent(saved: List<Work>, limit: Int = 25): List<Pair<Work, ChapterLink>> {
        if (saved.isEmpty()) return emptyList()
        val byId = saved.filterNot(MangaDexSupport::hidden).associateBy(::workKey)
        val db = readableDatabase
        return byId.keys.chunked(200).flatMap { keys ->
            val parameters = keys.joinToString(",") { "?" }
            db.rawQuery("SELECT work_id,payload,first_seen FROM episodes WHERE work_id IN ($parameters)", keys.toTypedArray()).use { rows ->
                val latest = mutableMapOf<String, Pair<ChapterLink, Long>>()
                while (rows.moveToNext()) {
                    val id = rows.getString(0)
                    val chapter = runCatching { decodeChapter(JSONObject(rows.getString(1))) }.getOrNull() ?: continue
                    val previous = latest[id]
                    val number = chapter.number?.toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO
                    val previousNumber = previous?.first?.number?.toBigDecimalOrNull() ?: java.math.BigDecimal.ZERO
                    val seen = rows.getLong(2)
                    if (previous == null || number > previousNumber || (number == previousNumber && seen > previous.second))
                        latest[id] = chapter to seen
                }
                latest.map { (id, info) -> Triple(byId.getValue(id), info.first, info.second) }
            }
        }.sortedByDescending { it.third }.take(limit).map { it.first to it.second }
    }
}
