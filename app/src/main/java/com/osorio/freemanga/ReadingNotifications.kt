package com.osorio.freemanga

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.concurrent.TimeUnit

internal fun favoriteWorks(context: Context): List<Work> {
    val favorites = context.getSharedPreferences("library", 0).getString("remote", "[]").orEmpty()
    val entries = runCatching { JSONArray(favorites) }.getOrNull() ?: return emptyList()
    return (0 until entries.length()).mapNotNull { index ->
        entries.optJSONObject(index)?.let { runCatching { CatalogStore.decodeWork(it) }.getOrNull() }
    }
}

internal fun trackedWorks(context: Context): List<Work> {
    val favorites = favoriteWorks(context)
    return CatalogPolicy.unique(favorites + ReadingLog(context).use { it.works() })
}

class ReadingNotifications(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork() = withContext(Dispatchers.IO) {
        val context = applicationContext
        val preferences = context.getSharedPreferences("reading-alerts", 0)
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            return@withContext Result.success()
        val saved = trackedWorks(context)
        if (saved.isEmpty()) return@withContext Result.success()
        val notices = mutableListOf<String>()
        if (preferences.getBoolean("chapters", false)) {
            CatalogStore(context).use { store ->
                val start = Math.floorMod(preferences.getInt("offset", 0), saved.size)
                val batch = (0 until minOf(8, saved.size)).map { saved[(start + it) % saved.size] }
                for (work in batch) {
                    val chapters = store.chapters(work) + store.linkedEditions(work).flatMap(store::chapters)
                    val latest = chapters.filter { it.publishedNumber }
                        .mapNotNull { it.number?.toBigDecimalOrNull() }.maxOrNull() ?: continue
                    val key = "latest:" + CatalogStore.workKey(work)
                    val previous = preferences.getString(key, null)?.toBigDecimalOrNull()
                    if (previous != null && latest > previous) notices.add("${work.title} · capítulo $latest")
                    if (previous == null || latest > previous) preferences.edit().putString(key, latest.toPlainString()).apply()
                }
                preferences.edit().putInt("offset", (start + batch.size) % saved.size).apply()
            }
        }
        if (preferences.getBoolean("news", false)) {
            val articles = CommunityFeed.news(context)
            if (articles.isNotEmpty()) {
                val latest = articles.maxOf(Article::date)
                val previous = preferences.getLong("news-since", 0)
                if (previous > 0) articles.filter { it.date > previous && CommunityFeed.about(it, saved) }
                    .take(4).forEach { notices.add(it.title) }
                if (latest > previous) preferences.edit().putLong("news-since", latest).apply()
            }
        }
        if (notices.isNotEmpty()) publish(context, notices)
        Result.success()
    }

    private fun publish(context: Context, notices: List<String>) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = "free-manga-reading"
        manager.createNotificationChannel(NotificationChannel(channel, "Novedades de lectura", NotificationManager.IMPORTANCE_DEFAULT))
        val open = Intent(context, MainActivity::class.java).putExtra("open_news", true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(context, 29, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val inbox = NotificationCompat.InboxStyle()
        notices.take(6).forEach { inbox.addLine(it) }
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Novedades de tus obras")
            .setContentText(notices.first()).setContentIntent(pending).setAutoCancel(true)
            .setStyle(inbox).build()
        manager.notify(29, notification)
    }

    companion object {
        fun configure(context: Context) {
            val prefs = context.getSharedPreferences("reading-alerts", 0)
            val manager = WorkManager.getInstance(context)
            if (!prefs.getBoolean("chapters", false) && !prefs.getBoolean("news", false)) {
                manager.cancelUniqueWork("reading-notifications")
                return
            }
            val request = PeriodicWorkRequestBuilder<ReadingNotifications>(2, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            manager.enqueueUniquePeriodicWork("reading-notifications", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
