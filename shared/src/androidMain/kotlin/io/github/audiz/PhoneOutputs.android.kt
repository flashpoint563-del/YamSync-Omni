package io.github.audiz

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.lang.ref.WeakReference

internal actual val AudioPlayer.phoneOutputs: PhoneOutputs? get() = outputRouter

internal class AndroidPhoneOutputs(
    private val context: Context,
    private val route: (AudioDeviceInfo?) -> Unit
) : PhoneOutputs {
    private val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private var track = WeakReference<AudioTrack>(null)
    private var ports = emptyList<AudioDeviceInfo>()
    override var items by mutableStateOf(emptyList<PhoneOutput>())
        private set
    override var selected by mutableStateOf<PhoneOutput?>(null)
        private set
    var preferred: AudioDeviceInfo? = null
        private set

    private val verify = Runnable { updateSelection(confirm = true) }
    private val routing = AudioRouting.OnRoutingChangedListener { source ->
        if (source === track.get()) updateSelection()
    }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) = refresh()
        override fun onAudioDevicesRemoved(removed: Array<AudioDeviceInfo>) = refresh()
    }

    init {
        refresh()
        manager.registerAudioDeviceCallback(devices, main)
    }

    private fun refresh() {
        // Only live media ports. The SCO port can also exist for calls without media audio.
        ports = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        items = ports.mapNotNull { port ->
            val model = port.productName.toString().trim().takeUnless { it == Build.MODEL }.orEmpty()
            phoneOutput(port.id, port.type, model)
        }.sortedBy { it.kind }
        if (preferred != null && (items.size <= 1 || items.none { it.id == preferred?.id })) {
            main.removeCallbacks(verify)
            preferred = null
            route(null)
        }
        updateSelection()
    }

    override fun select(output: PhoneOutput): Boolean {
        refresh()
        if (output !in items) return false
        preferred = ports.first { it.id == output.id }
        selected = output
        route(preferred)
        main.removeCallbacks(verify)
        main.postDelayed(verify, 1500)
        return true
    }

    fun observe(audioTrack: AudioTrack) {
        track.get()?.removeOnRoutingChangedListener(routing)
        track = WeakReference(audioTrack)
        audioTrack.addOnRoutingChangedListener(routing, main)
        updateSelection()
    }

    private fun updateSelection(confirm: Boolean = false) {
        val actual = track.get()?.routedDevice?.id
        if (actual != null && preferred != null && actual != preferred?.id) {
            // Give Android time to move a running stream before reporting a rejected route.
            if (!confirm) {
                main.removeCallbacks(verify)
                main.postDelayed(verify, 1500)
                return
            }
            preferred = null
            route(null)
            Toast.makeText(context, "Android не переключил аудиовыход", Toast.LENGTH_SHORT).show()
        }
        val id = actual ?: preferred?.id ?: defaultMediaPort()
        selected = items.find { it.id == id }
            ?: items.firstOrNull { it.kind != PhoneOutputKind.PHONE }
            ?: items.firstOrNull()
    }

    private fun defaultMediaPort(): Int? {
        if (Build.VERSION.SDK_INT < 33 || items.size <= 1) return null
        val music = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        return try {
            manager.getAudioDevicesForAttributes(music).firstOrNull()?.id
        } catch (_: SecurityException) {
            null
        }
    }

    fun release() {
        manager.unregisterAudioDeviceCallback(devices)
        track.get()?.removeOnRoutingChangedListener(routing)
        main.removeCallbacks(verify)
    }
}

internal fun phoneOutput(id: Int, type: Int, model: String): PhoneOutput? {
    val kind = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> PhoneOutputKind.PHONE
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> PhoneOutputKind.WIRED
        AudioDeviceInfo.TYPE_USB_HEADSET -> PhoneOutputKind.USB
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_HEARING_AID -> PhoneOutputKind.BLUETOOTH
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> PhoneOutputKind.BLUETOOTH_SPEAKER
        else -> return null
    }
    return PhoneOutput(id, kind, model)
}
