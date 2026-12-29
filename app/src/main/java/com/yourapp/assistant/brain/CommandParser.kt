package com.yourapp.assistant.brain

object CommandParser {

    private val leadingFillerRegex = Regex(
        """^(?:(?:hey|ok|okay)\s+\w+[\s,]+)?(?:please\s+|can you\s+|could you\s+)?""",
        RegexOption.IGNORE_CASE
    )

    // 1. End call
    private val endCallRegex = Regex(
        """^(?:hang\s*up|end|cut|disconnect|drop|stop)(?:\s+the)?(?:\s+phone)?(?:\s+call)?$""",
        RegexOption.IGNORE_CASE
    )

    // 2. System toggles
    private val toggleRegex = Regex(
        """^(turn\s+on|turn\s+off|switch\s+on|switch\s+off|enable|disable|toggle)\s+(?:my\s+|the\s+)?(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 3a. "send message to Aditya on WhatsApp saying hello"
    private val msgToContactOnAppRegex = Regex(
        """^(?:send\s+(?:a\s+)?(?:message|msg)\s+to|message|text|dm)\s+(.+?)\s+(?:on|in)\s+(whatsapp|instagram)(?:\s+(?:saying|that|:))?\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 3b. "send hello to Aditya on WhatsApp"
    private val msgTextToContactOnAppRegex = Regex(
        """^send\s+(.+?)\s+to\s+(.+?)\s+(?:on|in)\s+(whatsapp|instagram)$""",
        RegexOption.IGNORE_CASE
    )

    // 3c. "whatsapp Aditya hello" / "instagram Rahul check this"
    private val directAppMsgRegex = Regex(
        """^(whatsapp|instagram)\s+(\S+)(?:\s+(?:saying|that))?\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 4a. "play Starboy on Spotify" / "play lofi beats on YouTube"
    private val playOnAppRegex = Regex(
        """^play\s+(.+?)\s+(?:on|in)\s+(youtube|spotify|youtube\s+music)$""",
        RegexOption.IGNORE_CASE
    )

    // 4b. "play on Spotify Starboy" / "open YouTube and play lofi beats"
    private val playAppFirstRegex = Regex(
        """^(?:(?:open|launch)\s+)?(youtube|spotify|youtube\s+music)\s+(?:and\s+)?play\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 4c. "play on YouTube lofi beats"
    private val playVerbOnAppFirstRegex = Regex(
        """^play\s+(?:on|in)\s+(youtube|spotify|youtube\s+music)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 4d. Plain "play Starboy" (defaults to Spotify)
    private val playDefaultRegex = Regex(
        """^play\s+(?:song\s+|video\s+)?(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 5a. "open YouTube and search for lofi beats"
    private val openAndSearchRegex = Regex(
        """^(?:open|launch)\s+(.+?)\s+and\s+search(?:\s+for)?\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 5b. "search on YouTube lofi beats" / "search in Spotify Arijit Singh"
    private val searchOnAppFirstRegex = Regex(
        """^search\s+(?:on|in)\s+(youtube|spotify|instagram|amazon|flipkart|chrome|google|play\s+store)\s+(?:for\s+)?(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 5c. "search for lofi beats on YouTube"
    private val searchInAppRegex = Regex(
        """^search(?:\s+for)?\s+(.+?)\s+(?:on|in)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 6. Make call
    private val makeCallRegex = Regex(
        """^(?:call|dial|phone|ring)\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )

    // 7. Open app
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
        if (endCallRegex.matches(cleaned)) return CommandAction.EndCall

        // 2. System toggles
        toggleRegex.matchEntire(cleaned)?.let { match ->
            val verb = match.groupValues[1].lowercase()
            val target = match.groupValues[2].lowercase().trim()
            resolveSetting(target)?.let { setting ->
                val state = when {
                    verb.contains("on") || verb == "enable" -> ToggleState.ON
                    verb.contains("off") || verb == "disable" -> ToggleState.OFF
                    else -> ToggleState.TOGGLE
                }
                return CommandAction.ToggleSetting(setting, state)
            }
        }

        // 3. Messaging (WhatsApp & Instagram)
        msgToContactOnAppRegex.matchEntire(cleaned)?.let { match ->
            val app = resolveMessagingApp(match.groupValues[2])
            if (app != null) {
                return CommandAction.SendMessage(
                    app = app,
                    recipient = match.groupValues[1].trim(),
                    message = match.groupValues[3].trim()
                )
            }
        }
        msgTextToContactOnAppRegex.matchEntire(cleaned)?.let { match ->
            val app = resolveMessagingApp(match.groupValues[3])
            if (app != null) {
                return CommandAction.SendMessage(
                    app = app,
                    recipient = match.groupValues[2].trim(),
                    message = match.groupValues[1].trim()
                )
            }
        }
        directAppMsgRegex.matchEntire(cleaned)?.let { match ->
            val app = resolveMessagingApp(match.groupValues[1])
            if (app != null) {
                return CommandAction.SendMessage(
                    app = app,
                    recipient = match.groupValues[2].trim(),
                    message = match.groupValues[3].trim()
                )
            }
        }

        // 4. Play video / song
        playOnAppRegex.matchEntire(cleaned)?.let { match ->
            return CommandAction.PlayMedia(
                appName = match.groupValues[2].trim(),
                query = match.groupValues[1].trim()
            )
        }
        playAppFirstRegex.matchEntire(cleaned)?.let { match ->
            return CommandAction.PlayMedia(
                appName = match.groupValues[1].trim(),
                query = match.groupValues[2].trim()
            )
        }
        playVerbOnAppFirstRegex.matchEntire(cleaned)?.let { match ->
            return CommandAction.PlayMedia(
                appName = match.groupValues[1].trim(),
                query = match.groupValues[2].trim()
            )
        }
        playDefaultRegex.matchEntire(cleaned)?.let { match ->
            val query = match.groupValues[1].trim()
            val app = if (cleaned.lowercase().contains("video")) "youtube" else "spotify"
            return CommandAction.PlayMedia(appName = app, query = query)
        }

        // 5. Search in app (both word orders)
        openAndSearchRegex.matchEntire(cleaned)?.let { match ->
            return CommandAction.SearchInApp(
                appName = match.groupValues[1].trim(),
                query = match.groupValues[2].trim()
            )
        }
        searchOnAppFirstRegex.matchEntire(cleaned)?.let { match ->
            return CommandAction.SearchInApp(
                appName = match.groupValues[1].trim(),
                query = match.groupValues[2].trim()
            )
        }
        searchInAppRegex.matchEntire(cleaned)?.let { match ->
            return CommandAction.SearchInApp(
                appName = match.groupValues[2].trim(),
                query = match.groupValues[1].trim()
            )
        }

        // 6. Make call
        makeCallRegex.matchEntire(cleaned)?.let { match ->
            return CommandAction.MakeCall(target = match.groupValues[1].trim())
        }

        // 7. Open app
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
