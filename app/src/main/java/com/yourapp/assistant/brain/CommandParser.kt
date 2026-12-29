package com.yourapp.assistant.brain

object CommandParser {

    // Strip polite prefixes or stray wake words before matching
    private val leadingFillerRegex = Regex(
        """^(?:(?:hey|ok|okay)\s+\w+[\s,]+)?(?:please\s+|can you\s+|could you\s+)?""",
        RegexOption.IGNORE_CASE
    )

    // 1. End call
    private val endCallRegex = Regex(
        """^(?:hang\s*up|end|cut|disconnect|drop|stop)(?:\s+the)?(?:\s+phone)?(?:\s+call)?$""",
        RegexOption.IGNORE_CASE
    )

    // 2. System toggles: "turn on mobile data", "disable bluetooth", "toggle wifi"
    private val toggleRegex = Regex(
        """^(turn\s+on|turn\s+off|switch\s+on|switch\s+off|enable|disable|toggle)\s+(?:my\s+|the\s+)?(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 3a. "send message to Aditya on WhatsApp saying I am on my way"
    //     "message Mom on Instagram that I reached"
    private val msgToContactOnAppRegex = Regex(
        """^(?:send\s+(?:a\s+)?message\s+to|message|text|dm)\s+(.+?)\s+on\s+(whatsapp|instagram)(?:\s+(?:saying|that|:))?\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 3b. "send I am coming to Aditya on WhatsApp"
    private val msgTextToContactOnAppRegex = Regex(
        """^send\s+(.+?)\s+to\s+(.+?)\s+on\s+(whatsapp|instagram)$""",
        RegexOption.IGNORE_CASE
    )

    // 3c. "whatsapp Aditya I am coming" / "instagram Rahul check this out"
    private val directAppMsgRegex = Regex(
        """^(whatsapp|instagram)\s+(\S+)(?:\s+(?:saying|that))?\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 4a. "open YouTube and search for lofi beats"
    private val openAndSearchRegex = Regex(
        """^(?:open|launch)\s+(.+?)\s+and\s+search(?:\s+for)?\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 4b. "search for lofi beats on YouTube" / "search sneakers in Amazon"
    private val searchInAppRegex = Regex(
        """^search(?:\s+for)?\s+(.+?)\s+(?:on|in)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 5. Make call: "call Mom", "dial 9876543210"
    private val makeCallRegex = Regex(
        """^(?:call|dial|phone|ring)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 6. Open app: "open Spotify", "launch Instagram"
    private val openAppRegex = Regex(
        """^(?:open|launch|start)\s+(?:the\s+)?(.+?)(?:\s+app)?$""",
        RegexOption.IGNORE_CASE
    )

    fun parse(rawTranscript: String): CommandAction {
        val cleaned = rawTranscript
            .trim()
            .replace(Regex("""[.?!]+$"""), "")
            .replace(leadingFillerRegex, "")
            .trim()

        if (cleaned.isEmpty()) return CommandAction.Unknown(rawTranscript)

        // 1. End call
        if (endCallRegex.matches(cleaned)) {
            return CommandAction.EndCall
        }

        // 2. System toggle
        toggleRegex.matchEntire(cleaned)?.let { match ->
            val verb = match.groupValues[1].lowercase()
            val target = match.groupValues[2].lowercase().trim()
            val setting = resolveSetting(target)
            if (setting != null) {
                val state = when {
                    verb.contains("on") || verb == "enable" -> ToggleState.ON
                    verb.contains("off") || verb == "disable" -> ToggleState.OFF
                    else -> ToggleState.TOGGLE
                }
                return CommandAction.ToggleSetting(setting, state)
            }
        }

        // 3a. Message contact on app
        msgToContactOnAppRegex.matchEntire(cleaned)?.let { match ->
            val recipient = match.groupValues[1].trim()
            val app = resolveMessagingApp(match.groupValues[2])
            val message = match.groupValues[3].trim()
            if (app != null && recipient.isNotEmpty() && message.isNotEmpty()) {
                return CommandAction.SendMessage(app, recipient, message)
            }
        }

        // 3b. Send <text> to <contact> on <app>
        msgTextToContactOnAppRegex.matchEntire(cleaned)?.let { match ->
            val message = match.groupValues[1].trim()
            val recipient = match.groupValues[2].trim()
            val app = resolveMessagingApp(match.groupValues[3])
            if (app != null && recipient.isNotEmpty() && message.isNotEmpty()) {
                return CommandAction.SendMessage(app, recipient, message)
            }
        }

        // 3c. Direct "<app> <contact> <message>"
        directAppMsgRegex.matchEntire(cleaned)?.let { match ->
            val app = resolveMessagingApp(match.groupValues[1])
            val recipient = match.groupValues[2].trim()
            val message = match.groupValues[3].trim()
            if (app != null && recipient.isNotEmpty() && message.isNotEmpty()) {
                return CommandAction.SendMessage(app, recipient, message)
            }
        }

        // 4a. Open <app> and search <query>
        openAndSearchRegex.matchEntire(cleaned)?.let { match ->
            return CommandAction.SearchInApp(
                appName = match.groupValues[1].trim(),
                query = match.groupValues[2].trim()
            )
        }

        // 4b. Search <query> on/in <app>
        searchInAppRegex.matchEntire(cleaned)?.let { match ->
            return CommandAction.SearchInApp(
                appName = match.groupValues[2].trim(),
                query = match.groupValues[1].trim()
            )
        }

        // 5. Make call
        makeCallRegex.matchEntire(cleaned)?.let { match ->
            return CommandAction.MakeCall(target = match.groupValues[1].trim())
        }

        // 6. Open app
        openAppRegex.matchEntire(cleaned)?.let { match ->
            return CommandAction.OpenApp(appName = match.groupValues[1].trim())
        }

        return CommandAction.Unknown(rawTranscript)
    }

    private fun resolveSetting(target: String): SystemSetting? = when {
        target.contains("mobile data") || target == "data" || target.contains("cellular") ->
            SystemSetting.MOBILE_DATA
        target.contains("bluetooth") ->
            SystemSetting.BLUETOOTH
        target.contains("wi-fi") || target.contains("wifi") || target == "wi fi" ->
            SystemSetting.WIFI
        target.contains("flashlight") || target.contains("torch") ->
            SystemSetting.FLASHLIGHT
        target.contains("hotspot") ->
            SystemSetting.HOTSPOT
        target.contains("airplane") || target.contains("aeroplane") || target.contains("flight mode") ->
            SystemSetting.AIRPLANE_MODE
        target.contains("do not disturb") || target == "dnd" ->
            SystemSetting.DO_NOT_DISTURB
        else -> null
    }

    private fun resolveMessagingApp(name: String): MessagingApp? = when (name.lowercase()) {
        "whatsapp" -> MessagingApp.WHATSAPP
        "instagram" -> MessagingApp.INSTAGRAM
        else -> null
    }
}
