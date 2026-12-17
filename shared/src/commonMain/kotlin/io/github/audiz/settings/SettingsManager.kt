package io.github.audiz.settings

import io.github.audiz.ui.InkFrameRate
import io.github.audiz.ui.InkQuality
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.audiz.AppConfigKeys
import io.github.audiz.YandexCookieService
import io.github.audiz.api.MusicRepository
import io.github.audiz.getDefaultMusicDir
import io.github.audiz.getPlatform
import io.github.audiz.loadAppConfig
import io.github.audiz.loadMusicStoragePath
import io.github.audiz.localFileExists
import io.github.audiz.loadSavedSessionToken
import io.github.audiz.saveAppConfig
import io.github.audiz.saveMusicStoragePath
import io.github.audiz.saveSessionToken

/**
 * ⚙️ Менеджер настроек приложения и авторизации в Яндекс Музыке.
 * Инкапсулирует:
 * - Управление токеном доступа OAuth (сохранение в реестр, извлечение, валидация).
 * - Настройки звука (качество скачивания).
 * - Оформление (тема оформления, режим интерфейса Desktop/Mobile).
 * - Настройки пути к хранилищу музыки.
 */
class SettingsManager(
    private val repository: MusicRepository,
    private val onTokenUpdated: ((String) -> Unit)? = null,
    private val onStoragePathUpdated: ((String) -> Unit)? = null
) {
    // 🔧 Текущий OAuth access_token
    var currentAccessToken by mutableStateOf("")
        private set

    var currentSessionCookie: String
        get() = currentAccessToken
        set(value) { currentAccessToken = value }

    // 🔑 Сервис авторизации
    val cookieService = YandexCookieService()
    var isExchangingToken by mutableStateOf(false)
        private set
    var authStatusMessage by mutableStateOf<String?>(null)
    var storageStatusMessage by mutableStateOf<String?>(null)

    // 👑 Статус подписки Яндекс Плюс: null (проверяется/неизвестно), true (активна), false (не активна)
    var hasPlusSubscription by mutableStateOf<Boolean?>(null)
        private set

    suspend fun checkPlusSubscription() {
        if (currentAccessToken.isBlank()) {
            hasPlusSubscription = null
            return
        }
        val plus = repository.getAccountPlusInfo()
        hasPlusSubscription = plus
    }

    // 🎚️ Качество скачивания ("1" = low, "2" = high)
    var selectedQuality by mutableStateOf(loadAppConfig(AppConfigKeys.DOWNLOAD_QUALITY) ?: "1")
        private set

    // 🎨 Тема (Dark, Light, System)
    var appTheme by mutableStateOf(loadAppConfig(AppConfigKeys.APP_THEME) ?: "Dark")
        private set

    // 🎨 Стиль оформления (Classic, Liquid Glass)
    var appDesignStyle by mutableStateOf(
        io.github.audiz.ui.AppDesignStyle.fromKey(loadAppConfig(AppConfigKeys.APP_DESIGN_STYLE))
    )
        private set

    // 🌊 Стиль живого фона плеера (Шёлк, Жидкие краски с блёстками)
    var playerSnow by mutableStateOf(loadAppConfig(AppConfigKeys.PLAYER_SNOW) == "true")
        private set

    fun savePlayerSnow(enabled: Boolean) {
        playerSnow = enabled
        saveAppConfig(AppConfigKeys.PLAYER_SNOW, enabled.toString())
    }

    var inkFrameRate by mutableStateOf(
        loadAppConfig(AppConfigKeys.INK_FRAME_RATE)?.let { stored ->
            InkFrameRate.entries.firstOrNull { it.fps.toString() == stored }
        } ?: InkFrameRate.FPS_60
    )
        private set

    fun saveInkFrameRate(value: InkFrameRate) {
        inkFrameRate = value
        saveAppConfig(AppConfigKeys.INK_FRAME_RATE, value.fps.toString())
    }

    var inkQuality by mutableStateOf(
        loadAppConfig(AppConfigKeys.INK_QUALITY)?.let { stored ->
            InkQuality.entries.firstOrNull { it.key == stored }
        } ?: InkQuality.HIGH
    )
        private set

    fun saveInkQuality(value: InkQuality) {
        inkQuality = value
        saveAppConfig(AppConfigKeys.INK_QUALITY, value.key)
    }

    var playerBackgroundStyle by mutableStateOf(
        io.github.audiz.ui.PlayerBackgroundStyle.fromKey(loadAppConfig(AppConfigKeys.PLAYER_BACKGROUND_STYLE))
    )
        private set

    // 🎨 Акцентный цвет интерфейса (по умолчанию разноцветная палитра)
    var accentColor by mutableStateOf(loadAppConfig(AppConfigKeys.ACCENT_COLOR) ?: "multicolor")
        private set

    // 📱 Режим интерфейса (mobile, desktop - по умолчанию mobile)
    var uiMode by mutableStateOf(
        loadAppConfig(AppConfigKeys.UI_MODE)?.takeIf { it == "mobile" || it == "desktop" } ?: "mobile"
    )
        private set

    val isMobileUi: Boolean
        get() = when (uiMode) {
            "desktop" -> false
            else -> true
        }

    // 📂 Путь хранения музыки (настраиваемый)
    var musicStoragePath by mutableStateOf(
        loadMusicStoragePath()?.takeIf { it.isNotBlank() && localFileExists(it) } ?: getDefaultMusicDir()
    )
        private set

    // 🐕 Детектор зависаний UI (Watchdog)
    var isUiWatchdogEnabled by mutableStateOf(loadAppConfig(AppConfigKeys.UI_WATCHDOG_ENABLED) == "true")
        private set

    // 🤖 Отображение ИИ-меток (Slopless)
    var showAiLabels by mutableStateOf(loadAppConfig(AppConfigKeys.SHOW_AI_LABELS) != "false")
        private set

    // 🌊 Автопропуск ИИ-треков в Моей волне
    var skipAiTracksInWave by mutableStateOf(loadAppConfig(AppConfigKeys.SKIP_AI_TRACKS_IN_WAVE) == "true")
        private set

    // 🔇 Пропуск тишины в начале и конце трека
    var skipTrackSilence by mutableStateOf(loadAppConfig(AppConfigKeys.SKIP_TRACK_SILENCE) == "true")
        private set

    // 📂 Приоритет пользовательских папок и плейлистов при воспроизведении
    var prioritizeCustomLocalSources by mutableStateOf(
        loadAppConfig(AppConfigKeys.PRIORITIZE_CUSTOM_LOCAL_SOURCES) != "false"
    )
        private set

    // 🔍 Нечёткий поиск локальных совпадений (ё/е, теги, опечатки, звёздочки)
    var fuzzyLocalMatching by mutableStateOf(
        loadAppConfig(AppConfigKeys.FUZZY_LOCAL_MATCHING) != "false"
    )
        private set

    // 🛡️ Разблокировка треков и обход цензуры (FckCensor)
    var enableCensorBypass by mutableStateOf(
        loadAppConfig(AppConfigKeys.ENABLE_CENSOR_BYPASS) != "false"
    )
        private set

    // 🏷️ Индикаторы источников и подмен (ЛОК / FCK)
    var showSourceBadges by mutableStateOf(
        loadAppConfig(AppConfigKeys.SHOW_SOURCE_BADGES) != "false"
    )
        private set

    init {
        repository.fckCensorRegistry.isEnabled = enableCensorBypass
        val savedSession = loadSavedSessionToken()
        if (!savedSession.isNullOrBlank()) {
            val cleanToken = YandexCookieService.extractAccessToken(savedSession)
            repository.updateAccessToken(cleanToken)
            currentAccessToken = cleanToken
        } else {
            val defaultToken = repository.getAccessToken()
            if (defaultToken.isNotBlank()) {
                saveSessionToken(defaultToken)
                currentAccessToken = defaultToken
            }
        }
        if (isUiWatchdogEnabled) {
            io.github.audiz.debug.UiWatchdog.start()
        }
    }

    fun saveQuality(quality: String) {
        selectedQuality = quality
        saveAppConfig(AppConfigKeys.DOWNLOAD_QUALITY, quality)
    }

    fun saveTheme(theme: String) {
        appTheme = theme
        saveAppConfig(AppConfigKeys.APP_THEME, theme)
    }

    fun saveDesignStyle(style: io.github.audiz.ui.AppDesignStyle) {
        if (!style.isAvailable) return
        appDesignStyle = style
        saveAppConfig(AppConfigKeys.APP_DESIGN_STYLE, style.key)
    }

    fun savePlayerBackgroundStyle(style: io.github.audiz.ui.PlayerBackgroundStyle) {
        playerBackgroundStyle = style
        saveAppConfig(AppConfigKeys.PLAYER_BACKGROUND_STYLE, style.key)
    }

    fun saveAccentColor(color: String) {
        accentColor = color
        saveAppConfig(AppConfigKeys.ACCENT_COLOR, color)
    }

    fun saveUiMode(mode: String) {
        uiMode = mode
        saveAppConfig(AppConfigKeys.UI_MODE, mode)
    }

    fun saveMusicPath(newPath: String) {
        if (newPath.isBlank()) return
        saveMusicStoragePath(newPath)
        musicStoragePath = newPath
        onStoragePathUpdated?.invoke(newPath)
    }

    fun saveNewToken(tokenOrUrl: String, onComplete: ((Boolean) -> Unit)? = null) {
        val cleanToken = YandexCookieService.extractAccessToken(tokenOrUrl)
        if (cleanToken.isBlank()) {
            authStatusMessage = "❌ Вставьте токен или ссылку"
            onComplete?.invoke(false)
            return
        }
        saveSessionToken(cleanToken)
        repository.updateAccessToken(cleanToken)
        currentAccessToken = cleanToken
        authStatusMessage = "✅ Токен успешно сохранен и применен!"
        onComplete?.invoke(true)
        onTokenUpdated?.invoke(cleanToken)
    }

    fun saveNewSession(tokenOrCookie: String) {
        saveNewToken(tokenOrCookie)
    }

    fun exchangeTokenForSession(tokenOrUrl: String, onComplete: ((Boolean) -> Unit)? = null) {
        saveNewToken(tokenOrUrl, onComplete)
    }

    fun toggleUiWatchdog(enabled: Boolean) {
        isUiWatchdogEnabled = enabled
        saveAppConfig(AppConfigKeys.UI_WATCHDOG_ENABLED, enabled.toString())
        if (enabled) {
            io.github.audiz.debug.UiWatchdog.start()
        } else {
            io.github.audiz.debug.UiWatchdog.stop()
        }
    }

    fun toggleAiLabels(enabled: Boolean) {
        showAiLabels = enabled
        saveAppConfig(AppConfigKeys.SHOW_AI_LABELS, enabled.toString())
    }

    fun saveShowAiLabels(enabled: Boolean) {
        toggleAiLabels(enabled)
    }

    fun saveSkipAiTracksInWave(enabled: Boolean) {
        skipAiTracksInWave = enabled
        saveAppConfig(AppConfigKeys.SKIP_AI_TRACKS_IN_WAVE, enabled.toString())
    }

    fun saveSkipTrackSilence(enabled: Boolean) {
        skipTrackSilence = enabled
        saveAppConfig(AppConfigKeys.SKIP_TRACK_SILENCE, enabled.toString())
    }

    fun savePrioritizeCustomLocalSources(enabled: Boolean) {
        prioritizeCustomLocalSources = enabled
        saveAppConfig(AppConfigKeys.PRIORITIZE_CUSTOM_LOCAL_SOURCES, enabled.toString())
        io.github.audiz.player.LocalTrackResolver.invalidateAllCaches()
    }

    fun saveFuzzyLocalMatching(enabled: Boolean) {
        fuzzyLocalMatching = enabled
        saveAppConfig(AppConfigKeys.FUZZY_LOCAL_MATCHING, enabled.toString())
        io.github.audiz.player.LocalTrackResolver.invalidateAllCaches()
    }

    fun saveEnableCensorBypass(enabled: Boolean) {
        enableCensorBypass = enabled
        saveAppConfig(AppConfigKeys.ENABLE_CENSOR_BYPASS, enabled.toString())
        repository.fckCensorRegistry.isEnabled = enabled
        io.github.audiz.player.LocalTrackResolver.invalidateAllCaches()
    }

    fun saveShowSourceBadges(enabled: Boolean) {
        showSourceBadges = enabled
        saveAppConfig(AppConfigKeys.SHOW_SOURCE_BADGES, enabled.toString())
    }
}
