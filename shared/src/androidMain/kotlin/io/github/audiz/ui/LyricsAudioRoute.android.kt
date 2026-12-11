package io.github.audiz.ui

import android.media.MediaRouter
import androidx.compose.runtime.*

@Composable
internal actual fun lyricsAudioRoute(): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    val router = remember(context) {
        context.getSystemService(android.content.Context.MEDIA_ROUTER_SERVICE) as MediaRouter
    }
    val type = MediaRouter.ROUTE_TYPE_LIVE_AUDIO
    fun selected(): String {
        val route = router.getSelectedRoute(type)
        return "${route.deviceType}_${route.name}"
    }
    var key by remember(router) { mutableStateOf(selected()) }
    DisposableEffect(router) {
        val callback = object : MediaRouter.SimpleCallback() {
            override fun onRouteSelected(router: MediaRouter, type: Int, info: MediaRouter.RouteInfo) {
                key = selected()
            }
            override fun onRouteChanged(router: MediaRouter, info: MediaRouter.RouteInfo) {
                key = selected()
            }
        }
        router.addCallback(type, callback)
        key = selected()
        onDispose { router.removeCallback(callback) }
    }
    return key
}
