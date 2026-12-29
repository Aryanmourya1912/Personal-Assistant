package com.yourapp.assistant.control

import android.Manifest
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.MediaStore
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import com.yourapp.assistant.brain.MessagingApp
import kotlinx.coroutines.delay

class AppAutomationController(private val context: Context) {

    companion object {
        private const val TAG = "AppAutomationController"
        private const val PKG_YOUTUBE = "com.google.android.youtube"
        private const val PKG_SPOTIFY = "com.spotify.music"
        private const val DEFAULT_COUNTRY_CODE = "91" // Auto-added to 10-digit local numbers
    }

    fun openAppByName(appName: String): Boolean {
        val pkg = findPackageNameByAppLabel(appName) ?: return false
        return launchPackage(pkg)
    }

    fun launchPackage(packageName: String): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        context.startActivity(launchIntent)
        return true
    }

    /**
     * Plays a song or video directly on Spotify or YouTube.
     */
    suspend fun playInApp(appName: String, query: String): Boolean {
        val lower = appName.lowercase().trim()
        return when {
            lower.contains("spotify") -> playOnSpotify(query)
            lower.contains("youtube") -> playOnYouTube(query)
            else -> searchInApp(appName, query)
        }
    }

    private fun playOnSpotify(query: String): Boolean {
        return try {
            val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                setPackage(PKG_SPOTIFY)
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                putExtra(SearchManager.QUERY, query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Spotify MEDIA_PLAY_FROM_SEARCH failed, falling back to search deep link", e)
            searchOnSpotify(query)
        }
    }

    private suspend fun playOnYouTube(query: String): Boolean {
        if (!searchOnYouTube(query)) return false

        // Wait for results to render, then tap the first video card
        val service = AssistantAccessibilityService.instance ?: return true
        delay(2200)

        val videoNode = service.findNode { node ->
            val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
            desc.contains("views") || desc.contains("ago") || desc.contains("play video")
        }

        if (videoNode != null) {
            service.tapNodeOrBounds(videoNode)
        } else {
            // Fallback tap on the upper-middle first video result area
            val metrics = context.resources.displayMetrics
            service.tapCoordinates(metrics.widthPixels * 0.5f, metrics.heightPixels * 0.32f)
        }
        return true
    }

    /**
     * Searches inside YouTube, Spotify, or any other app.
     */
    suspend fun searchInApp(appName: String, query: String): Boolean {
        val lower = appName.lowercase().trim()
        if (lower.contains("youtube")) return searchOnYouTube(query)
        if (lower.contains("spotify")) return searchOnSpotify(query)

        val service = AssistantAccessibilityService.instance ?: return false
        if (!openAppByName(appName)) return false

        val searchBtn = waitForNode(service, timeoutMs = 2500L) {
            service.findEditableNode() ?: service.findNodeByTextOrDesc(listOf("Search"))
        } ?: return false

        var inputNode = if (searchBtn.isEditable) searchBtn else {
            service.tapNodeOrBounds(searchBtn)
            waitForNode(service, timeoutMs = 1500L) { service.findEditableNode() }
        } ?: return false

        service.setText(inputNode, query)
        delay(300)

        if (!service.submitImeAction(inputNode)) {
            val submitBtn = service.findNodeByTextOrDesc(listOf("Search", "Go"), exactMatch = true)
            service.tapNodeOrBounds(submitBtn)
        }
        return true
    }

    private fun searchOnYouTube(query: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_SEARCH).apply {
                setPackage(PKG_YOUTUBE)
                putExtra(SearchManager.QUERY, query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            try {
                val url = "https://www.youtube.com/results?search_query=${Uri.encode(query)}"
                val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
                true
            } catch (e2: Exception) {
                false
            }
        }
    }

    private fun searchOnSpotify(query: String): Boolean {
        return try {
            val uri = Uri.parse("spotify:search:${Uri.encode(query)}")
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(PKG_SPOTIFY)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Spotify search deep link failed", e)
            false
        }
    }

    suspend fun sendMessage(
        app: MessagingApp,
        recipient: String,
        message: String
    ): Boolean {
        return when (app) {
            MessagingApp.WHATSAPP -> sendWhatsAppMessage(recipient, message)
            MessagingApp.INSTAGRAM -> sendInstagramMessage(recipient, message)
        }
    }

    /**
     * Looks up the contact's phone number and opens WhatsApp directly into their chat
     * with the message pre-filled, then taps Send.
     */
    private suspend fun sendWhatsAppMessage(recipient: String, message: String): Boolean {
        val service = AssistantAccessibilityService.instance ?: return false
        val phoneDigits = resolvePhoneForWhatsApp(recipient)

        if (phoneDigits != null) {
            try {
                val uri = Uri.parse(
                    "whatsapp://send?phone=$phoneDigits&text=${Uri.encode(message)}"
                )
                val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                    setPackage(MessagingApp.WHATSAPP.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)

                // Wait for the chat screen and Send button to appear
                val sendBtn = waitForNode(service, timeoutMs = 4000L) {
                    service.findNodeByViewId("com.whatsapp:id/send")
                        ?: service.findNodeByTextOrDesc(listOf("Send"), exactMatch = true)
                } ?: return false

                delay(250)
                return service.tapNodeOrBounds(sendBtn)
            } catch (e: Exception) {
                Log.w(TAG, "WhatsApp deep link failed, falling back to UI search", e)
            }
        }

        // Fallback if contact isn't saved in phonebook
        if (!launchPackage(MessagingApp.WHATSAPP.packageName)) return false
        val searchNode = waitForNode(service, timeoutMs = 3000L) {
            service.findNodeByViewId("com.whatsapp:id/my_search_bar")
                ?: service.findNodeByViewId("com.whatsapp:id/menuitem_search")
                ?: service.findNodeByTextOrDesc(listOf("Ask Meta AI or Search", "Search"))
        } ?: return false

        service.tapNodeOrBounds(searchNode)
        val input = waitForNode(service, timeoutMs = 2000L) { service.findEditableNode() } ?: return false
        service.setText(input, recipient)

        val contactRow = waitForNode(service, timeoutMs = 2500L) {
            service.findNode { n ->
                !n.isEditable && n.text?.toString()?.contains(recipient, ignoreCase = true) == true
            }
        } ?: return false

        service.tapNodeOrBounds(contactRow)
        val msgBox = waitForNode(service, timeoutMs = 2500L) {
            service.findNodeByViewId("com.whatsapp:id/entry") ?: service.findEditableNode()
        } ?: return false

        service.setText(msgBox, message)
        val sendBtn = waitForNode(service, timeoutMs = 2000L) {
            service.findNodeByViewId("com.whatsapp:id/send")
                ?: service.findNodeByTextOrDesc(listOf("Send"), exactMatch = true)
        } ?: return false

        return service.tapNodeOrBounds(sendBtn)
    }

    /**
     * Opens Instagram DMs using polling + gesture taps (since Instagram ignores ACTION_CLICK on many views).
     */
    private suspend fun sendInstagramMessage(recipient: String, message: String): Boolean {
        val service = AssistantAccessibilityService.instance ?: return false
        if (!launchPackage(MessagingApp.INSTAGRAM.packageName)) return false

        // 1. Open DM inbox (top-right button)
        val dmBtn = waitForNode(service, timeoutMs = 3500L) {
            service.findNodeByViewId("com.instagram.android:id/action_bar_inbox_button")
                ?: service.findNodeByTextOrDesc(listOf("unread message", "No unread messages", "Direct", "Message"))
        } ?: return false

        service.tapNodeOrBounds(dmBtn)

        // 2. Tap DM search bar
        val dmSearch = waitForNode(service, timeoutMs = 3000L) {
            service.findNodeByViewId("com.instagram.android:id/search_edit_text")
                ?: service.findNodeByTextOrDesc(listOf("Search"))
        } ?: return false

        service.tapNodeOrBounds(dmSearch)
        val searchInput = waitForNode(service, timeoutMs = 2000L) {
            service.findEditableNode()
        } ?: return false

        service.setText(searchInput, recipient)
        delay(900)

        // 3. Tap the first matching user thread
        val userRow = waitForNode(service, timeoutMs = 3000L) {
            service.findNode { node ->
                !node.isEditable &&
                    node.text?.toString()?.contains(recipient, ignoreCase = true) == true
            }
        } ?: return false

        service.tapNodeOrBounds(userRow)

        // 4. Type message
        val msgBox = waitForNode(service, timeoutMs = 3000L) {
            service.findNodeByViewId("com.instagram.android:id/row_thread_composer_edittext")
                ?: service.findEditableNode()
        } ?: return false

        service.setText(msgBox, message)
        delay(300)

        // 5. Tap Send
        val sendBtn = waitForNode(service, timeoutMs = 2000L) {
            service.findNodeByViewId("com.instagram.android:id/row_thread_composer_send_button_container")
                ?: service.findNodeByTextOrDesc(listOf("Send"), exactMatch = true)
        } ?: return false

        return service.tapNodeOrBounds(sendBtn)
    }

    private suspend fun waitForNode(
        service: AssistantAccessibilityService,
        timeoutMs: Long,
        finder: () -> AccessibilityNodeInfo?
    ): AccessibilityNodeInfo? {
        val steps = (timeoutMs / 150L).toInt().coerceAtLeast(1)
        repeat(steps) {
            finder()?.let { return it }
            delay(150L)
        }
        return null
    }

    private fun resolvePhoneForWhatsApp(recipient: String): String? {
        val raw = if (recipient.replace(Regex("""[\s\-()]"""), "").matches(Regex("""^\+?\d{10,15}$"""))) {
            recipient
        } else {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED
            ) return null
            lookupContactNumber(recipient) ?: return null
        }

        val digitsOnly = raw.replace(Regex("""\D"""), "")
        return when {
            digitsOnly.length == 10 -> "$DEFAULT_COUNTRY_CODE$digitsOnly"
            digitsOnly.length == 11 && digitsOnly.startsWith("0") -> "$DEFAULT_COUNTRY_CODE${digitsOnly.drop(1)}"
            digitsOnly.length > 10 -> digitsOnly
            else -> null
        }
    }

    private fun lookupContactNumber(queryName: String): String? {
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("%$queryName%")

        context.contentResolver.query(uri, projection, selection, selectionArgs, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            var fallback: String? = null
            while (cursor.moveToNext()) {
                val displayName = cursor.getString(nameIdx).orEmpty()
                val number = cursor.getString(numIdx).orEmpty()
                if (displayName.equals(queryName, ignoreCase = true)) return number
                if (fallback == null) fallback = number
            }
            return fallback
        }
        return null
    }

    private fun findPackageNameByAppLabel(spokenName: String): String? {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        val query = spokenName.trim().lowercase()

        var startsWithMatch: String? = null
        var containsMatch: String? = null

        for (resolveInfo in apps) {
            val label = resolveInfo.loadLabel(pm).toString().trim().lowercase()
            val pkg = resolveInfo.activityInfo.packageName
            if (label == query) return pkg
            if (startsWithMatch == null && label.startsWith(query)) startsWithMatch = pkg
            if (containsMatch == null && label.contains(query)) containsMatch = pkg
        }
        return startsWithMatch ?: containsMatch
    }
}
