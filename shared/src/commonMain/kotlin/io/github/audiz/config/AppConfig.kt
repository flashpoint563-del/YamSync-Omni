package io.github.audiz

/**
 * ⚙️ Константы ключей конфигурации приложения.
 * Устраняют опечатки и централизуют доступ к настройкам приложения.
 */
object AppConfigKeys {
    const val STAR_PROMPT_STATE = "star_prompt_state"
    const val DOWNLOAD_QUALITY = "download_quality"
    const val APP_THEME = "app_theme"
    const val APP_DESIGN_STYLE = "app_design_style"
    const val PLAYER_SNOW = "player_snow"
    const val INK_FRAME_RATE = "ink_frame_rate"
    const val INK_QUALITY = "ink_quality"
    const val PLAYER_BACKGROUND_STYLE = "player_background_style"
    const val ACCENT_COLOR = "accent_color"
    const val UI_MODE = "ui_mode"
    const val RECORD_TO_DISK = "record_to_disk"
    const val SAVE_LIKES_TO_DISK = "save_likes_to_disk"
    const val MUSIC_STORAGE_PATH = "music_storage_path"
    const val SLEEP_TIMER_MINUTES = "sleep_timer_minutes"
    const val PLAYER_VOLUME = "player_volume"
    const val PLAYER_CROSSFADE_SECONDS = "player_crossfade_seconds"
    const val VISUALIZER_LATENCY_MS = "visualizer_latency_ms"
    const val EQ_ENABLED = "eq_enabled"
    const val EQ_HPF = "eq_hpf"
    const val EQ_LPF = "eq_lpf"
    const val EQ_PRESET = "eq_preset"
    const val SESSION_COOKIE = "session_cookie"
    const val KNOWN_LATEST_VERSION = "known_latest_version"
    const val KNOWN_LATEST_RELEASE_URL = "known_latest_release_url"
    const val LAST_UPDATE_CHECK_AT = "last_update_check_at"
    const val RECENT_THEMATIC_WAVES = "recent_thematic_waves"
    const val LAST_WAVE_STYLE = "last_wave_style"
    const val CUSTOM_LOCAL_SOURCES = "custom_local_sources"
    const val PRIORITIZE_CUSTOM_LOCAL_SOURCES = "prioritize_custom_local_sources"
    const val FUZZY_LOCAL_MATCHING = "fuzzy_local_matching"
    const val ENABLE_CENSOR_BYPASS = "enable_censor_bypass"
    const val SHOW_SOURCE_BADGES = "show_source_badges"
    const val TRACK_SOURCE_OVERRIDES = "track_source_overrides"
    const val LAST_PLAYBACK_POSITION = "last_playback_position"
    const val LAST_PLAYBACK_SESSION = "last_playback_session"
    const val UI_WATCHDOG_ENABLED = "ui_watchdog_enabled"
    const val SHOW_AI_LABELS = "show_ai_labels"
    const val SKIP_AI_TRACKS_IN_WAVE = "skip_ai_tracks_in_wave"
    const val SKIP_TRACK_SILENCE = "skip_track_silence"
    const val YAMSYNC_DEVICE_TOKEN = "yamsync_device_token"
    const val YAMSYNC_KNOWN_DEVICES = "yamsync_known_devices"
    const val PLAYER_UP_NEXT = "player_up_next"
    const val PLAYER_SHUFFLE = "player_shuffle"
    const val PLAYER_REPEAT_MODE = "player_repeat_mode"
    const val MOBILE_PLAYER_EXPANDED = "mobile_player_expanded"
    const val TRACKS_LIST_VISIBLE = "tracks_list_visible"
    const val SHOW_PLAYLISTS_DIALOG = "show_playlists_dialog"
    const val EXPANDED_PLAYLIST_ID = "expanded_playlist_id"
    const val LAST_ADD_TO_PLAYLIST_TAB = "last_add_to_playlist_tab"
    const val WINDOW_WIDTH = "window_width"
    const val WINDOW_HEIGHT = "window_height"
    const val WINDOW_IS_MAXIMIZED = "window_is_maximized"

    fun eqBand(index: Int): String = "eq_band_$index"
}

/**
 * 🔥 КРОСС-ПЛАТФОРМЕННЫЕ КОНТРАКТЫ ХРАНИЛИЩА КОНФИГУРАЦИИ И ФАЙЛОВ
 */
expect fun saveFilePlatformSpecific(bytes: ByteArray, fileName: String)
expect fun saveSessionToken(token: String)
expect fun loadSavedSessionToken(): String?
expect fun saveAppConfig(key: String, value: String)
expect fun loadAppConfig(key: String): String?
expect fun getFileSize(filePath: String): Long
