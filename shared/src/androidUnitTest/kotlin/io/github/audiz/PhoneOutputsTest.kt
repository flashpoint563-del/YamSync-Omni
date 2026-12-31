package io.github.audiz

import android.media.AudioDeviceInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PhoneOutputsTest {
    @Test
    fun onlySpeakerRemainsWithoutMediaAccessories() {
        val ports = listOf(
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_TELEPHONY,
            AudioDeviceInfo.TYPE_FM,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        )
        val outputs = ports.mapIndexedNotNull { index, type -> phoneOutput(index, type, "") }
        assertEquals(listOf(PhoneOutput(1, PhoneOutputKind.PHONE)), outputs)
    }

    @Test
    fun bluetoothMediaKeepsItsModelWithoutADuplicateCallPort() {
        val name = "CMF Buds Pro 2"
        assertNull(phoneOutput(7, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, name))
        assertEquals(
            PhoneOutput(8, PhoneOutputKind.BLUETOOTH, name),
            phoneOutput(8, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, name)
        )
        assertEquals(PhoneOutputKind.BLUETOOTH, phoneOutput(9, AudioDeviceInfo.TYPE_BLE_HEADSET, name)?.kind)
        assertEquals(
            PhoneOutput(10, PhoneOutputKind.BLUETOOTH_SPEAKER, "Speaker"),
            phoneOutput(10, AudioDeviceInfo.TYPE_BLE_SPEAKER, "Speaker")
        )
    }

    @Test
    fun wiredHeadsetsWithAndWithoutMicrophoneAreSupported() {
        assertEquals(PhoneOutputKind.WIRED, phoneOutput(1, AudioDeviceInfo.TYPE_WIRED_HEADSET, "")?.kind)
        assertEquals(PhoneOutputKind.WIRED, phoneOutput(2, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, "")?.kind)
        assertEquals(PhoneOutputKind.USB, phoneOutput(3, AudioDeviceInfo.TYPE_USB_HEADSET, "")?.kind)
    }
}
