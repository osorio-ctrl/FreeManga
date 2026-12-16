package com.osorio.freemanga

internal enum class HistoryWarning { ThreeDays, OneDay, Expired }

internal object HistoryRetention {
    const val day = 86_400_000L
    const val duration = 30 * day

    fun warning(seen: Long, started: Long, now: Long): HistoryWarning? {
        val remaining = maxOf(seen, started) + duration - now
        return when {
            remaining <= 0 -> HistoryWarning.Expired
            remaining <= day -> HistoryWarning.OneDay
            remaining <= 3 * day -> HistoryWarning.ThreeDays
            else -> null
        }
    }

    fun isProtected(work: Work, favorites: List<Work>): Boolean =
        favorites.any { EditionCompatibility.sameWork(it, work) }
}
