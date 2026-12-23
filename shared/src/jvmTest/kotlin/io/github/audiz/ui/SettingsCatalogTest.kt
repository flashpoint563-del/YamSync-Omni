package io.github.audiz.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsCatalogTest {

    @Test
    fun displayRefreshRateSearchOpensAppearance() {
        for (query in listOf("Частота экрана", "частота дисплея", "Гц", "refresh rate", "60 FPS")) {
            val results = filterSettingsSearchEntries(query)
            assertTrue(results.any { it.id == "player_background" && it.page == SettingsPage.APPEARANCE }, query)
        }
    }

    @Test
    fun `blank or whitespace query returns no search entries`() {
        assertTrue(filterSettingsSearchEntries("").isEmpty())
        assertTrue(filterSettingsSearchEntries("   ").isEmpty())
    }

    @Test
    fun `search finds crossfade playback setting across case and keywords`() {
        val byTitle = filterSettingsSearchEntries("КРОССФЕЙД")
        assertTrue(byTitle.any { it.id == "crossfade" && it.page == SettingsPage.PLAYBACK })

        val bySeconds = filterSettingsSearchEntries("0-12")
        // Multi-word query across subtitle + keywords
        val multi = filterSettingsSearchEntries("стык переход")
        assertTrue(multi.any { it.id == "crossfade" })
        assertTrue(bySeconds.isEmpty())
    }

    @Test
    fun `search finds appearance, storage, account, debug, and about entries`() {
        assertTrue(filterSettingsSearchEntries("liquid glass").any { it.page == SettingsPage.APPEARANCE })
        assertTrue(filterSettingsSearchEntries("flac").any { it.page == SettingsPage.STORAGE })
        assertTrue(filterSettingsSearchEntries("oauth").any { it.page == SettingsPage.ACCOUNT })
        assertTrue(filterSettingsSearchEntries("watchdog").any { it.page == SettingsPage.DEBUG })
        assertTrue(filterSettingsSearchEntries("audiz").any { it.page == SettingsPage.ABOUT })
        assertTrue(filterSettingsSearchEntries("версия").any { it.page == SettingsPage.ABOUT })
        assertTrue(filterSettingsSearchEntries("бейджи").any { it.id == "show_source_badges" && it.page == SettingsPage.PLAYBACK })
        assertTrue(
            filterSettingsSearchEntries("пропускать ии волне")
                .any { it.id == "skip_ai_tracks_in_wave" && it.page == SettingsPage.PLAYBACK }
        )
        assertTrue(
            filterSettingsSearchEntries("пропускать тишину")
                .any { it.id == "skip_track_silence" && it.page == SettingsPage.PLAYBACK }
        )
    }

    @Test
    fun `every settings sub-page is reachable from search catalog`() {
        val reachablePages = SETTINGS_SEARCH_CATALOG.map { it.page }.toSet()
        val expectedSubPages = SettingsPage.entries.filter { it != SettingsPage.MAIN }.toSet()
        assertEquals(expectedSubPages, reachablePages)
    }

    @Test
    fun `about links contain original YamSync project and valid unique URLs`() {
        val ids = SETTINGS_ABOUT_LINKS.map { it.id }
        assertEquals(ids.distinct().size, ids.size)

        val urls = SETTINGS_ABOUT_LINKS.map { it.url }
        assertEquals(urls.distinct().size, urls.size)
        assertTrue(urls.all { it.startsWith("https://") })
        assertTrue(SETTINGS_ABOUT_LINKS.any { it.url == "https://github.com/audiz/YamSync" })
        assertTrue(SETTINGS_ABOUT_LINKS.any { it.url == "https://github.com/fcensor-data/FkCensorData" })
        assertTrue(SETTINGS_ABOUT_LINKS.any { it.url == "https://github.com/S4YN3X/F_ckCensor" })
        assertTrue(SETTINGS_ABOUT_LINKS.any { it.url == "https://github.com/Hazzz895/FckCensor" })
        assertTrue(SETTINGS_ABOUT_LINKS.any { it.url == "https://github.com/flashpoint563-del/YamSync-Omni" })
        assertTrue(filterSettingsSearchEntries("fkcensordata").any { it.id == "censor_bypass" && it.page == SettingsPage.PLAYBACK })
    }

    @Test
    fun movedSettingsOpenTheirOwnSections() {
        assertTrue(filterSettingsSearchEntries("лайки").any { it.page == SettingsPage.STORAGE })
        assertTrue(filterSettingsSearchEntries("viper").any { it.page == SettingsPage.DSP })
    }
}
