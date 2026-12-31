package io.github.audiz

internal enum class PhoneOutputKind { PHONE, WIRED, USB, BLUETOOTH, BLUETOOTH_SPEAKER }

internal data class PhoneOutput(val id: Int, val kind: PhoneOutputKind, val name: String = "")

internal interface PhoneOutputs {
    val items: List<PhoneOutput>
    val selected: PhoneOutput?
    fun select(output: PhoneOutput): Boolean
}

internal expect val AudioPlayer.phoneOutputs: PhoneOutputs?
