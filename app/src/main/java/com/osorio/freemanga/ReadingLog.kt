package com.osorio.freemanga

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject
import java.time.LocalDate

internal data class ReadingDay(val date: LocalDate, val pages: Int, val chapters: Int)
internal data class ReadingStats(
    val works: List<Work> = emptyList(),
    val days: List<ReadingDay> = emptyList(),
    val genres: List<Pair<String, Int>> = emptyList(),
    val pages: Int = 0,
    val completed: Int = 0,
    val uniquePages: Int = 0,
) {
    val longestStreak: Int by lazy {
        var longest = 0
        var run = 0
        var previous: LocalDate? = null
        days.asSequence().map(ReadingDay::date).distinct().sorted().forEach { day ->
            run = if (previous?.plusDays(1) == day) run + 1 else 1
            longest = maxOf(longest, run)
            previous = day
        }
        longest
    }
}

internal class ReadingLog(context: Context) : SQLiteOpenHelper(context.applicationContext, "reading.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE works (id TEXT PRIMARY KEY, payload TEXT NOT NULL, seen INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE pages (chapter TEXT NOT NULL, work TEXT NOT NULL, page INTEGER NOT NULL, day TEXT NOT NULL, total INTEGER NOT NULL, PRIMARY KEY(chapter,page,day))")
        db.execSQL("CREATE INDEX reading_work ON pages(work)")
        db.execSQL("CREATE INDEX reading_day ON pages(day)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun record(work: Work?, chapterKey: String, page: Int, total: Int): Boolean {
        if (page !in 0 until total) return false
        val db = writableDatabase
        val workId = work?.let { workId(db, it) }.orEmpty()
        db.beginTransaction()
        try {
            val inserted = db.insertWithOnConflict("pages", null, ContentValues().apply {
                put("chapter", chapterKey)
                put("work", workId)
                put("page", page)
                put("day", LocalDate.now().toString())
                put("total", total)
            }, SQLiteDatabase.CONFLICT_IGNORE) != -1L
            if (work != null) saveWork(db, work, workId)
            db.setTransactionSuccessful()
            return inserted
        } finally {
            db.endTransaction()
        }
    }

    fun started(work: Work) = saveWork(writableDatabase, work)

    // Keep pre-upgrade page statistics linked to the original row when its edition matches.
    private fun workId(db: SQLiteDatabase, work: Work): String {
        val legacy = CatalogStore.workKey(work)
        val saved = db.rawQuery("SELECT payload FROM works WHERE id=?", arrayOf(legacy)).use { rows ->
            if (rows.moveToFirst()) runCatching { CatalogStore.decodeWork(JSONObject(rows.getString(0))) }.getOrNull() else null
        }
        return if (saved != null && ReadingLanguages.code(saved.language) == ReadingLanguages.code(work.language)) legacy
            else ReadingLanguages.editionKey(work)
    }

    private fun saveWork(db: SQLiteDatabase, work: Work, id: String = workId(db, work)) {
        db.insertWithOnConflict("works", null, ContentValues().apply {
            put("id", id)
            put("payload", CatalogStore.encodeWork(work).toString())
            put("seen", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun remove(editions: List<Work>): Set<String> {
        val db = writableDatabase
        val removed = mutableSetOf<String>()
        db.beginTransaction()
        try {
            editions.map { workId(db, it) }.distinct().forEach { id ->
                db.rawQuery("SELECT DISTINCT chapter FROM pages WHERE work=?", arrayOf(id)).use { rows ->
                    while (rows.moveToNext()) removed.add(rows.getString(0))
                }
                db.delete("pages", "work=?", arrayOf(id))
                db.delete("works", "id=?", arrayOf(id))
            }
            removed.removeAll { chapter ->
                db.rawQuery("SELECT 1 FROM pages WHERE chapter=? LIMIT 1", arrayOf(chapter)).use { it.moveToFirst() }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return removed
    }

    fun works(): List<Work> = readableDatabase.rawQuery("SELECT payload FROM works ORDER BY seen DESC", null).use { rows ->
        buildList {
            while (rows.moveToNext()) runCatching { CatalogStore.decodeWork(JSONObject(rows.getString(0))) }
                .getOrNull()?.let(::add)
        }
    }

    fun stats(): ReadingStats {
        val db = readableDatabase
        val days = db.rawQuery("SELECT day,COUNT(*),COUNT(DISTINCT chapter) FROM pages GROUP BY day ORDER BY day", null).use { rows ->
            buildList { while (rows.moveToNext()) add(ReadingDay(LocalDate.parse(rows.getString(0)), rows.getInt(1), rows.getInt(2))) }
        }
        val completed = db.rawQuery("SELECT COUNT(*) FROM (SELECT chapter FROM pages GROUP BY chapter HAVING COUNT(DISTINCT page) >= MAX(total))", null)
            .use { if (it.moveToFirst()) it.getInt(0) else 0 }
        val genres = mutableMapOf<String, Pair<String, Int>>()
        db.rawQuery("SELECT works.payload,COUNT(*) FROM pages JOIN works ON works.id=pages.work GROUP BY works.id", null).use { rows ->
            while (rows.moveToNext()) {
                val work = runCatching { CatalogStore.decodeWork(JSONObject(rows.getString(0))) }.getOrNull() ?: continue
                for (key in GenreTags.keys(work.genres)) {
                    genres[key] = key to ((genres[key]?.second ?: 0) + rows.getInt(1))
                }
            }
        }
        val uniquePages = db.rawQuery("SELECT COUNT(*) FROM (SELECT chapter,page FROM pages GROUP BY chapter,page)", null)
            .use { if (it.moveToFirst()) it.getInt(0) else 0 }
        return ReadingStats(works(), days, genres.values.sortedByDescending { it.second }, days.sumOf { it.pages }, completed, uniquePages)
    }
}
