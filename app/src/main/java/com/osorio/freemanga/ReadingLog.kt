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
    val activity: List<ReadingAffinity> = emptyList(),
    val gardenUnits:Double = 0.0
)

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
        val workId = work?.let(CatalogStore::workKey).orEmpty()
        db.beginTransaction()
        try {
            val inserted = db.insertWithOnConflict("pages", null, ContentValues().apply {
                put("chapter", chapterKey)
                put("work", workId)
                put("page", page)
                put("day", LocalDate.now().toString())
                put("total", total)
            }, SQLiteDatabase.CONFLICT_IGNORE) != -1L
            if (work != null) saveWork(db, work)
            db.setTransactionSuccessful()
            return inserted
        } finally {
            db.endTransaction()
        }
    }

    /** Remove only this work's personal activity, never shared catalog metadata. */
    fun deleteWork(work:Work):Set<String>{
        val id=CatalogStore.workKey(work)
        val db=writableDatabase
        db.beginTransaction()
        try{
            val keys=db.rawQuery("SELECT DISTINCT chapter FROM pages WHERE work=?",arrayOf(id)).use{rows->
                buildSet{while(rows.moveToNext())add(rows.getString(0))}
            }
            db.delete("pages","work=?",arrayOf(id))
            db.delete("works","id=?",arrayOf(id))
            db.setTransactionSuccessful()
            return keys
        }finally{db.endTransaction()}
    }

    fun started(work: Work) = saveWork(writableDatabase, work)

    private fun saveWork(db: SQLiteDatabase, work: Work) {
        db.insertWithOnConflict("works", null, ContentValues().apply {
            put("id", CatalogStore.workKey(work))
            put("payload", CatalogStore.encodeWork(work).toString())
            put("seen", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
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
            buildList {
                while (rows.moveToNext()) {
                    val day = try {
                        LocalDate.parse(rows.getString(0))
                    } catch (_: java.time.format.DateTimeParseException) {
                        continue
                    }
                    add(ReadingDay(day, rows.getInt(1), rows.getInt(2)))
                }
            }
        }
        val completed = db.rawQuery("SELECT COUNT(*) FROM (SELECT chapter FROM pages GROUP BY chapter HAVING COUNT(DISTINCT page) >= MAX(total))", null)
            .use { if (it.moveToFirst()) it.getInt(0) else 0 }
        val genres = mutableMapOf<String, Pair<String, Int>>()
        val activity=mutableListOf<ReadingAffinity>()
        val recentSince=LocalDate.now().minusDays(30).toString()
        db.rawQuery("SELECT works.payload,COUNT(*),COUNT(DISTINCT pages.chapter),COUNT(DISTINCT CASE WHEN pages.day>=? THEN pages.chapter END) FROM pages JOIN works ON works.id=pages.work GROUP BY works.id", arrayOf(recentSince)).use { rows ->
            while (rows.moveToNext()) {
                val work = runCatching { CatalogStore.decodeWork(JSONObject(rows.getString(0))) }.getOrNull() ?: continue
                activity.add(ReadingAffinity(work,rows.getInt(1),rows.getInt(2),rows.getInt(3)))
                for (key in GenreTags.keys(work.genres)) {
                    genres[key] = key to ((genres[key]?.second ?: 0) + rows.getInt(1))
                }
            }
        }
        // Distinct pages per chapter across days: rereading cannot farm garden growth.
        val garden=db.rawQuery("SELECT COUNT(DISTINCT page),MAX(total) FROM pages GROUP BY chapter",null).use{rows->
            var units=0.0
            while(rows.moveToNext())units+=(rows.getInt(0).toDouble()/rows.getInt(1).coerceAtLeast(1)).coerceIn(0.0,1.0)
            units
        }
        return ReadingStats(works(), days, genres.values.sortedByDescending { it.second }, days.sumOf { it.pages }, completed,activity,garden)
    }
}
