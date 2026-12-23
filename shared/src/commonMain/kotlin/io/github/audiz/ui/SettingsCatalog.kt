package io.github.audiz.ui

import io.github.audiz.support.PROJECT_GITHUB_URL
import io.github.audiz.update.UpdateManager

/**
 * Разделы экрана настроек в стиле структурированного хаба Morphe.
 */
internal enum class SettingsPage(val title: String) {
    MAIN("Настройки"),
    APPEARANCE("Внешний вид"),
    PLAYBACK("Воспроизведение"),
    DSP("Эквалайзер и ViPER DSP"),
    STORAGE("Загрузки и память"),
    ACCOUNT("Аккаунт и Ynison"),
    DEBUG("Отладка и логи"),
    ABOUT("О приложении")
}

/**
 * Запись каталога быстрого поиска по настройкам.
 */
internal data class SettingsSearchEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val keywords: String,
    val page: SettingsPage
)

/**
 * Внешняя ссылка на странице «О приложении».
 */
internal data class SettingsAboutLink(
    val id: String,
    val title: String,
    val subtitle: String,
    val url: String
)

internal object SettingsAboutUrls {
    const val OMNI_GITHUB = PROJECT_GITHUB_URL
    const val OMNI_RELEASES = UpdateManager.RELEASES_PAGE
    const val ORIGINAL_YAMSYNC = "https://github.com/audiz/YamSync"
    const val UPSTREAM_SYNC_VERSION = "1.0.12"
    const val SLOPLESS = "https://slopless.art"
    const val FK_CENSOR_DATA = "https://github.com/fcensor-data/FkCensorData"
    const val FCK_CENSOR = "https://github.com/S4YN3X/F_ckCensor"
    const val FCK_CENSOR_LEGACY = "https://github.com/Hazzz895/FckCensor"
    const val VIPER_DSP = "https://github.com/alienware377/RootlessViPER4Android/tree/viper-extras"
    const val LICENSE_GPL3 = "$PROJECT_GITHUB_URL/blob/main/LICENSE"
}

internal val SETTINGS_ABOUT_LINKS: List<SettingsAboutLink> = listOf(
    SettingsAboutLink(
        id = "github_omni",
        title = "GitHub (Omni)",
        subtitle = "Исходный код форка",
        url = SettingsAboutUrls.OMNI_GITHUB
    ),
    SettingsAboutLink(
        id = "releases",
        title = "Релизы (Скачать)",
        subtitle = "Сборки для всех ОС",
        url = SettingsAboutUrls.OMNI_RELEASES
    ),
    SettingsAboutLink(
        id = "original_yamsync",
        title = "Оригинал YamSync",
        subtitle = "Проект @audiz",
        url = SettingsAboutUrls.ORIGINAL_YAMSYNC
    ),
    SettingsAboutLink(
        id = "slopless",
        title = "База ИИ (Slopless)",
        subtitle = "Метки ИИ-треков",
        url = SettingsAboutUrls.SLOPLESS
    ),
    SettingsAboutLink(
        id = "fkcensor_data",
        title = "База FkCensorData",
        subtitle = "Объединённая база (включая FckCensorData)",
        url = SettingsAboutUrls.FK_CENSOR_DATA
    ),
    SettingsAboutLink(
        id = "fckcensor",
        title = "F_ckCensor (@S4YN3X)",
        subtitle = "Обход блокировок и цензуры",
        url = SettingsAboutUrls.FCK_CENSOR
    ),
    SettingsAboutLink(
        id = "fckcensor_legacy",
        title = "FckCensor (@Hazzz895)",
        subtitle = "Оригинальная база и формат",
        url = SettingsAboutUrls.FCK_CENSOR_LEGACY
    ),
    SettingsAboutLink(
        id = "viper_dsp",
        title = "ViPER DSP",
        subtitle = "Алгоритмы баса",
        url = SettingsAboutUrls.VIPER_DSP
    ),
    SettingsAboutLink(
        id = "license",
        title = "Лицензия GPL-3.0",
        subtitle = "Условия распространения",
        url = SettingsAboutUrls.LICENSE_GPL3
    )
)

internal val SETTINGS_SEARCH_CATALOG: List<SettingsSearchEntry> = listOf(
    SettingsSearchEntry(
        id = "theme_mode",
        title = "Тема оформления",
        subtitle = "Светлая или тёмная тема интерфейса",
        keywords = "тема светлая темная dark light оформление",
        page = SettingsPage.APPEARANCE
    ),
    SettingsSearchEntry(
        id = "design_style",
        title = "Стиль оформления",
        subtitle = "Liquid Glass или ретро-интерфейс Deja Vu",
        keywords = "стиль дизайн liquid glass deja vu winamp винамп интерфейс",
        page = SettingsPage.APPEARANCE
    ),
    SettingsSearchEntry(
        id = "player_background",
        title = "Стиль фона плеера",
        subtitle = "Живой градиент и перетекание цветов обложки",
        keywords = "фон плеер шейдер обложка шелк градиент silk жидкие краски частота кадров fps 30 60 частота экрана обновление дисплея герцы гц hz refresh rate качество фона сбалансированный экономичный",
        page = SettingsPage.APPEARANCE
    ),
    SettingsSearchEntry(
        id = "accent_color",
        title = "Цветовой акцент",
        subtitle = "Разноцветный режим или единый тон палитры",
        keywords = "цвет акцент палитра разноцветный accent color",
        page = SettingsPage.APPEARANCE
    ),
    SettingsSearchEntry(
        id = "ui_mode",
        title = "Вид интерфейса",
        subtitle = "Переключение раскладки Мобильный / ПК",
        keywords = "режим вид мобильный пк desktop mobile раскладка",
        page = SettingsPage.APPEARANCE
    ),
    SettingsSearchEntry(
        id = "save_likes",
        title = "Сохранение лайков",
        subtitle = "Автоматически скачивать треки при добавлении в «Мне нравится»",
        keywords = "лайки автоскачивание мне нравится диск сохранение",
        page = SettingsPage.STORAGE
    ),
    SettingsSearchEntry(
        id = "ai_labels",
        title = "Метки ИИ-музыки",
        subtitle = "Бейджи ИИ-треков и исполнителей (база Slopless)",
        keywords = "ии ai slopless метки нейросеть",
        page = SettingsPage.PLAYBACK
    ),
    SettingsSearchEntry(
        id = "skip_ai_tracks_in_wave",
        title = "Пропускать ИИ-треки в Моей волне",
        subtitle = "Автоматически пропускать ИИ-треки и исполнителей (база Slopless)",
        keywords = "пропускать ии ai треки моя волна slopless нейросеть фильтр",
        page = SettingsPage.PLAYBACK
    ),
    SettingsSearchEntry(
        id = "censor_bypass",
        title = "Обход цензуры и разблокировка (FkCensorData)",
        subtitle = "Восстановление названий, обложек, текстов и подмена удалённых треков",
        keywords = "цензура fckcensor f_ckcensor fkcensordata fkcensor разблокировка подмена обложки аудио база",
        page = SettingsPage.PLAYBACK
    ),
    SettingsSearchEntry(
        id = "prioritize_custom_local_sources",
        title = "Приоритет своих папок и плейлистов",
        subtitle = "Воспроизводить локальные файлы из «Моих папок» вместо потока",
        keywords = "подмена локальные папки плейлисты замена цензура приоритет",
        page = SettingsPage.PLAYBACK
    ),
    SettingsSearchEntry(
        id = "fuzzy_local_matching",
        title = "Нечёткое сопоставление локальных треков",
        subtitle = "Поиск совпадений при отличии символов, ё/е, (Explicit) и масок *",
        keywords = "нечеткий поиск fuzzy совпадение опечатки звездочки подмена локальные",
        page = SettingsPage.PLAYBACK
    ),
    SettingsSearchEntry(
        id = "show_source_badges",
        title = "Индикаторы источников и подмен",
        subtitle = "Компактные бейджи ЛОК / FCK / ЯНД в списках треков и плеере",
        keywords = "индикаторы бейджи источники подмена лок fck янд fckcensor fkcensordata",
        page = SettingsPage.PLAYBACK
    ),
    SettingsSearchEntry(
        id = "crossfade",
        title = "Плавный переход (Кроссфейд)",
        subtitle = "Умный стык или наложение треков (0–12 сек)",
        keywords = "кроссфейд переход стык пауза тишина crossfade секунды",
        page = SettingsPage.PLAYBACK
    ),
    SettingsSearchEntry(
        id = "skip_track_silence",
        title = "Пропускать тишину в начале и конце трека",
        subtitle = "Обрезка тихих вступлений и концовок при воспроизведении",
        keywords = "пропускать тишина начало конец трека обрезка пауза silence gapless",
        page = SettingsPage.PLAYBACK
    ),
    SettingsSearchEntry(
        id = "equalizer_dsp",
        title = "Эквалайзер, срезы и ViPER DSP",
        subtitle = "10 полос EQ, фильтры HPF/LPF, ViPER Bass и Limiter",
        keywords = "эквалайзер eq частоты срезы hpf lpf viper dsp бас лимитер звук",
        page = SettingsPage.DSP
    ),
    SettingsSearchEntry(
        id = "download_quality",
        title = "Качество скачивания",
        subtitle = "Low, Сбалансированное или High (FLAC / HQ)",
        keywords = "качество flac hq low high битрейт скачивание",
        page = SettingsPage.STORAGE
    ),
    SettingsSearchEntry(
        id = "download_path",
        title = "Папка загрузки",
        subtitle = "Выбор директории хранения музыки",
        keywords = "папка путь директория хранилище sd обзор музыка",
        page = SettingsPage.STORAGE
    ),
    SettingsSearchEntry(
        id = "cache_and_cleanup",
        title = "Управление хранилищем и кешем",
        subtitle = "Очистка кеша плейлистов и удаление скачанных треков",
        keywords = "кеш кэш очистить удалить память хранилище треки",
        page = SettingsPage.STORAGE
    ),
    SettingsSearchEntry(
        id = "yandex_oauth",
        title = "Авторизация в Яндекс Музыке",
        subtitle = "OAuth-токен и статус подписки Яндекс Плюс",
        keywords = "аккаунт вход oauth токен яндекс плюс подписка",
        page = SettingsPage.ACCOUNT
    ),
    SettingsSearchEntry(
        id = "ynison",
        title = "Ynison WebSocket (Моя Волна)",
        subtitle = "Синхронизация очереди, хост и сессия",
        keywords = "ynison websocket волна сессия хост устройства",
        page = SettingsPage.ACCOUNT
    ),
    SettingsSearchEntry(
        id = "logs",
        title = "Журнал логов",
        subtitle = "Просмотр и копирование логов работы приложения",
        keywords = "логи журнал отладка ошибки debug logs",
        page = SettingsPage.DEBUG
    ),
    SettingsSearchEntry(
        id = "ui_watchdog",
        title = "Детектор лагов UI (Watchdog)",
        subtitle = "Запись стека потоков при зависаниях (>100 мс)",
        keywords = "watchdog лаги фризы зависания производительность ui",
        page = SettingsPage.DEBUG
    ),
    SettingsSearchEntry(
        id = "about_version",
        title = "О приложении и версия",
        subtitle = "Текущая версия YamSync Omni, обновления и ссылки",
        keywords = "о приложении версия обновление github релизы скачать звезда",
        page = SettingsPage.ABOUT
    ),
    SettingsSearchEntry(
        id = "original_yamsync",
        title = "Оригинальный проект YamSync",
        subtitle = "Ссылка на upstream-репозиторий @audiz и благодарности",
        keywords = "оригинал yamsync audiz форк благодарности лицензия gpl",
        page = SettingsPage.ABOUT
    )
)

internal fun filterSettingsSearchEntries(
    query: String,
    catalog: List<SettingsSearchEntry> = SETTINGS_SEARCH_CATALOG
): List<SettingsSearchEntry> {
    val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return emptyList()
    return catalog.filter { entry ->
        val haystack = buildString {
            append(entry.title.lowercase())
            append(' ')
            append(entry.subtitle.lowercase())
            append(' ')
            append(entry.keywords.lowercase())
            append(' ')
            append(entry.page.title.lowercase())
        }
        tokens.all { token -> haystack.contains(token) }
    }
}
