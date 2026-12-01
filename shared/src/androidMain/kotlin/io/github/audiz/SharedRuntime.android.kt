package io.github.audiz

import io.github.audiz.auto.AndroidMediaRuntime

actual fun obtainSharedSearchViewModel(): SearchViewModel? {
    val context = AppContextHolder.getOrNull() ?: return null
    return AndroidMediaRuntime.getOrCreateViewModel(context)
}
