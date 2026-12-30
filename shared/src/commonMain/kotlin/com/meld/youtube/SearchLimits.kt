package com.meld.youtube

import com.metrolist.innertubex.InnerTubeHttpException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** YouTube refused a search a moment ago, and is left alone until the pause is over. */
internal class SearchPausedException : IllegalStateException("search paused after YouTube refused it")

private val REFUSALS = setOf(403, 429)

/** Whether a search failed because YouTube wants fewer of them, which only waiting helps. */
internal fun Throwable.isSearchRefusal(): Boolean =
    this is SearchPausedException || (this is InnerTubeHttpException && status.value in REFUSALS)

/**
 * Stops asking for a while once YouTube answers that there were too many requests. Asking on, as a queue of
 * unmatched tracks would, only makes it refuse for longer.
 */
internal class SearchPause(
    private val now: () -> Long,
) {
    private val lock = Mutex()
    private var until = 0L

    suspend fun <T> guard(request: suspend () -> T): T {
        if (lock.withLock { now() < until }) throw SearchPausedException()
        return try {
            request()
        } catch (e: InnerTubeHttpException) {
            if (e.isSearchRefusal()) lock.withLock { until = now() + PAUSE_MS }
            throw e
        }
    }

    private companion object {
        val PAUSE_MS = 5.minutes.inWholeMilliseconds
    }
}

/**
 * YouTube Music's searches, left out where it has nothing. In a country it does not serve it answers every
 * search with no results, which would cost each track two or three requests before regular YouTube is asked.
 * One result shows that the country is served, and from then on an empty answer is only an empty answer.
 * With [enabled] false the user has left YouTube Music out, and it is not asked at all.
 */
internal class YouTubeMusicReach(
    private val enabled: () -> Boolean = { true },
    private val now: () -> Long,
) {
    private val pause = SearchPause(now)
    private val lock = Mutex()
    private var served = false
    private var emptyInARow = 0
    private var skipUntil = 0L

    suspend fun isUnserved(): Boolean =
        lock.withLock {
            if (enabled()) return@withLock now() < skipUntil
            // Switched on again, perhaps in another country, it is asked at once.
            skipUntil = 0
            emptyInARow = 0
            true
        }

    suspend fun <T> search(request: suspend () -> List<T>): List<T> {
        if (isUnserved()) return emptyList()
        val found = pause.guard(request)
        lock.withLock {
            if (found.isNotEmpty()) {
                served = true
                skipUntil = 0
            } else if (!served && ++emptyInARow >= EMPTY_SEARCHES) {
                emptyInARow = 0
                skipUntil = now() + SKIP_MS
            }
        }
        return found
    }

    private companion object {
        const val EMPTY_SEARCHES = 5
        val SKIP_MS = 6.hours.inWholeMilliseconds
    }
}
