package com.meld.home

import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.wrapped.wrappedHomeCardDue
import com.russhwolf.settings.MapSettings
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WrappedCardHiddenTest {
    private val thisYear = LocalDate(2026, 12, 30)
    private val nextYear = LocalDate(2027, 12, 30)

    private fun withStorage(block: (restart: () -> Settings) -> Unit) {
        val previous = Settings.sharedOverrideForTest()
        val storage = MapSettings()
        try {
            block { Settings(storage).also(Settings::replaceSharedForTest) }
        } finally {
            Settings.replaceSharedForTest(previous)
        }
    }

    @Test
    fun closedCardStaysAwayAfterARestartAndInTheYearsToCome() =
        withStorage { restart ->
            val settings = restart()
            assertTrue(wrappedHomeCardDue(thisYear))
            settings.meldWrappedCardHidden = true
            assertFalse(wrappedHomeCardDue(thisYear))
            restart()
            assertFalse(wrappedHomeCardDue(thisYear))
            assertFalse(wrappedHomeCardDue(nextYear))
        }

    @Test
    fun swipedCardReturnsNextYear() =
        withStorage { restart ->
            restart().wrappedCardDismissedYear = thisYear.year
            assertFalse(wrappedHomeCardDue(thisYear))
            assertTrue(wrappedHomeCardDue(nextYear))
        }
}
