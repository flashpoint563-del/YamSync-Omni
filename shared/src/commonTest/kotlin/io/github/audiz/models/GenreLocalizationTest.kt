package io.github.audiz.models

import kotlin.test.Test
import kotlin.test.assertEquals

class GenreLocalizationTest {
    @Test
    fun translatesKnownYandexGenresToRussian() {
        assertEquals("Рок", localizeGenre("rock"))
        assertEquals("Русский рэп", localizeGenre("rusrap"))
        assertEquals("Электроника", localizeGenre("electronics"))
        assertEquals("Поп-рок", localizeGenre("pop-rock"))
        assertEquals("R&B", localizeGenre("rnb"))
        assertEquals("Lo-Fi", localizeGenre("lofi"))
        assertEquals("Фонк", localizeGenre("phonkgenre"))
        assertEquals("Фонк", localizeGenre("phongenre"))
        assertEquals("Фонк", localizeGenre("genre:phonk"))
        assertEquals("Гиперпоп", localizeGenre("hyperpopgenre"))
        assertEquals("Металкор", localizeGenre("metalcoregenre"))
        assertEquals("Трип-хоп", localizeGenre("triphopgenre"))
        assertEquals("Эмбиент", localizeGenre("ambientgenre"))
        assertEquals("Украинский рок", localizeGenre("ukrrock"))
        assertEquals("Q-Pop", localizeGenre("qazaqpop"))
        assertEquals("Аниме", localizeGenre("animemusic"))
        assertEquals("Синти-поп", localizeGenre("synthpopgenre"))
    }

    @Test
    fun deduplicatesNormalizedGenresAndFormatsUnknownFallback() {
        assertEquals(
            listOf("Рок", "Альтернатива"),
            localizeGenres(listOf("rock", "allrock", "alternative"), limit = 2)
        )
        assertEquals(
            "Synth Funk",
            localizeGenre("synth_funk")
        )
    }
}
