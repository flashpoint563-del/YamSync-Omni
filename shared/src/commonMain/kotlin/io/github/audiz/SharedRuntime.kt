package io.github.audiz

/**
 * Возвращает общий singleton-экземпляр SearchViewModel для платформ с фоновым сервисом
 * (Android: общий рантайм между MainActivity и MediaPlaybackService для Android Auto).
 * На Desktop / iOS возвращает null, позволяя Compose создавать стандартную ViewModel.
 */
expect fun obtainSharedSearchViewModel(): SearchViewModel?
