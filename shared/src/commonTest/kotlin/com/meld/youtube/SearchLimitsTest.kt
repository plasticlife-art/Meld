package com.meld.youtube

import com.metrolist.innertubex.InnerTubeHttpException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class SearchLimitsTest {
    private var now = 1_000L
    private var requests = 0

    private suspend fun YouTubeMusicReach.ask(vararg found: String) =
        search {
            requests++
            found.toList()
        }

    private fun refusal(status: HttpStatusCode) = InnerTubeHttpException("search", status)

    @Test
    fun youTubeMusicIsLeftOutOnceItKeepsAnsweringNothing() =
        runTest {
            val reach = YouTubeMusicReach { now }
            repeat(8) { assertEquals(emptyList(), reach.ask()) }
            assertEquals(5, requests)

            now += 7.hours.inWholeMilliseconds
            assertEquals(listOf("song"), reach.ask("song"))
        }

    @Test
    fun oneResultShowsThatTheCountryIsServed() =
        runTest {
            val reach = YouTubeMusicReach { now }
            reach.ask()
            reach.ask("song")
            repeat(20) { reach.ask() }
            assertEquals(22, requests)
        }

    @Test
    fun switchedOffYouTubeMusicIsNeverAskedAndSwitchedOnItIsAskedAtOnce() =
        runTest {
            var enabled = true
            val reach = YouTubeMusicReach({ enabled }) { now }
            repeat(6) { reach.ask() }
            assertEquals(5, requests)

            enabled = false
            assertTrue(reach.isUnserved())
            assertEquals(emptyList(), reach.ask("song"))
            assertEquals(5, requests)

            enabled = true
            assertEquals(listOf("song"), reach.ask("song"))
            assertEquals(6, requests)
        }

    @Test
    fun aRefusedSearchIsNotRepeatedUntilThePauseIsOver() =
        runTest {
            for (status in listOf(HttpStatusCode.Forbidden, HttpStatusCode.TooManyRequests)) {
                requests = 0
                val pause = SearchPause { now }
                assertFailsWith<InnerTubeHttpException> {
                    pause.guard<Unit> {
                        requests++
                        throw refusal(status)
                    }
                }
                repeat(5) { assertFailsWith<SearchPausedException> { pause.guard { requests++ } } }
                assertEquals(1, requests)

                now += 6.minutes.inWholeMilliseconds
                pause.guard { requests++ }
                assertEquals(2, requests)
            }
        }

    @Test
    fun anotherFailureDoesNotPause() =
        runTest {
            val pause = SearchPause { now }
            assertFailsWith<InnerTubeHttpException> { pause.guard<Unit> { throw refusal(HttpStatusCode.InternalServerError) } }
            assertEquals("found", pause.guard { "found" })
        }

    @Test
    fun aRefusalIsNotAnEmptyAnswer() =
        runTest {
            val reach = YouTubeMusicReach { now }
            repeat(6) {
                assertFailsWith<InnerTubeHttpException> { reach.search<String> { throw refusal(HttpStatusCode.Forbidden) } }
                now += 6.minutes.inWholeMilliseconds
            }
            assertEquals(false, reach.isUnserved())
        }
}
