package com.yourapp.assistant.brain

enum class SystemSetting(val quickSettingsLabels: List<String>) {
    MOBILE_DATA(listOf("Mobile data", "Cellular data", "Data")),
    BLUETOOTH(listOf("Bluetooth")),
    WIFI(listOf("Wi-Fi", "WiFi", "Internet")),
    FLASHLIGHT(listOf("Flashlight", "Torch")),
    HOTSPOT(listOf("Hotspot", "Personal hotspot")),
    AIRPLANE_MODE(listOf("Airplane mode", "Aeroplane mode")),
    DO_NOT_DISTURB(listOf("Do not disturb", "DND"))
}

enum class ToggleState {
    ON, OFF, TOGGLE
}

enum class MessagingApp(val packageName: String, val displayName: String) {
    WHATSAPP("com.whatsapp", "WhatsApp"),
    INSTAGRAM("com.instagram.android", "Instagram")
}

sealed class CommandAction {
    data class ToggleSetting(
        val setting: SystemSetting,
        val state: ToggleState
    ) : CommandAction()

    data class OpenApp(
        val appName: String
    ) : CommandAction()

    data class SearchInApp(
        val appName: String,
        val query: String
    ) : CommandAction()

    data class PlayMedia(
        val appName: String,
        val query: String
    ) : CommandAction()

    data class SendMessage(
        val app: MessagingApp,
        val recipient: String,
        val message: String
    ) : CommandAction()

    data class MakeCall(
        val target: String
    ) : CommandAction()

    data object EndCall : CommandAction()

    data class Unknown(
        val rawTranscript: String
    ) : CommandAction()
}
