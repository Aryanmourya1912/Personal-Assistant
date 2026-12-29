package com.yourapp.assistant.control

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import com.yourapp.assistant.brain.MessagingApp
import kotlinx.coroutines.delay

class AppAutomationController(private val context: Context) {

    companion object {
        private const val TAG = "AppAutomationController"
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

    suspend fun searchInApp(appName: String, query: String): Boolean {
        val service = AssistantAccessibilityService.instance ?: return false
        if (!openAppByName(appName)) return false

        delay(1400)

        // 1. Tap the search icon / bar if an EditText isn't already visible
        var inputNode = service.findEditableNode()
        if (inputNode == null) {
            val searchButton = service.findNodeByTextOrDesc(listOf("Search"))
            if (searchButton != null) {
                service.clickNode(searchButton)
                delay(700)
                inputNode = service.findEditableNode()
            }
        }

        if (inputNode == null) {
            Log.w(TAG, "Could not find search input in $appName")
            return false
        }

        // 2. Inject the search query and submit
        service.setText(inputNode, query)
        delay(300)

        if (!service.submitImeAction(inputNode)) {
            // Fallback: tap a visible Search/Go button or first suggestion
            val submitBtn = service.findNodeByTextOrDesc(listOf("Search", "Go"), exactMatch = true)
            service.clickNode(submitBtn)
        }
        return true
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

    private suspend fun sendWhatsAppMessage(recipient: String, message: String): Boolean {
        val service = AssistantAccessibilityService.instance ?: return false
        if (!launchPackage(MessagingApp.WHATSAPP.packageName)) return false
        delay(1300)

        // 1. Open Search bar in WhatsApp
        val searchBtn = service.findNodeByViewId("com.whatsapp:id/menuitem_search")
            ?: service.findNodeByViewId("com.whatsapp:id/my_search_bar")
            ?: service.findNodeByTextOrDesc(listOf("Search", "Ask Meta AI or Search"))
            ?: return false

        service.clickNode(searchBtn)
        delay(600)

        // 2. Type recipient name
        val searchInput = service.findNodeByViewId("com.whatsapp:id/search_src_text")
            ?: service.findEditableNode()
            ?: return false
        service.setText(searchInput, recipient)
        delay(900)

        // 3. Click the matching contact row
        val contactRow = service.findNode { node ->
            val id = node.viewIdResourceName.orEmpty()
            val text = node.text?.toString().orEmpty()
            (id.contains("conversations_row_contact_name") || id.contains("contactpicker_row_name")) &&
                text.contains(recipient, ignoreCase = true)
        } ?: service.findNode { node ->
            !node.isEditable && node.text?.toString()?.contains(recipient, ignoreCase = true) == true
        } ?: return false

        service.clickNode(contactRow)
        delay(800)

        // 4. Type message in chat input
        val msgBox = service.findNodeByViewId("com.whatsapp:id/entry")
            ?: service.findEditableNode()
            ?: return false
        service.setText(msgBox, message)
        delay(350)

        // 5. Tap Send
        val sendBtn = service.findNodeByViewId("com.whatsapp:id/send")
            ?: service.findNodeByTextOrDesc(listOf("Send"), exactMatch = true)
            ?: return false

        return service.clickNode(sendBtn)
    }

    private suspend fun sendInstagramMessage(recipient: String, message: String): Boolean {
        val service = AssistantAccessibilityService.instance ?: return false
        if (!launchPackage(MessagingApp.INSTAGRAM.packageName)) return false
        delay(1600)

        // 1. Open Direct Messages (top-right inbox icon)
        val dmBtn = service.findNodeByViewId("com.instagram.android:id/action_bar_inbox_button")
            ?: service.findNodeByTextOrDesc(listOf("Message", "Direct", "unread messages"))
            ?: return false

        service.clickNode(dmBtn)
        delay(1000)

        // 2. Tap DM search bar
        val dmSearch = service.findNodeByViewId("com.instagram.android:id/search_edit_text")
            ?: service.findNodeByTextOrDesc(listOf("Search"))
            ?: return false

        service.clickNode(dmSearch)
        delay(600)

        val searchInput = service.findEditableNode() ?: return false
        service.setText(searchInput, recipient)
        delay(1000)

        // 3. Tap the first matching user thread
        val userRow = service.findNode { node ->
            !node.isEditable && node.text?.toString()?.contains(recipient, ignoreCase = true) == true
        } ?: return false

        service.clickNode(userRow)
        delay(900)

        // 4. Type message
        val msgBox = service.findNodeByViewId("com.instagram.android:id/row_thread_composer_edittext")
            ?: service.findEditableNode()
            ?: return false
        service.setText(msgBox, message)
        delay(350)

        // 5. Tap Send
        val sendBtn = service.findNodeByViewId("com.instagram.android:id/row_thread_composer_send_button_container")
            ?: service.findNodeByTextOrDesc(listOf("Send"), exactMatch = true)
            ?: return false

        return service.clickNode(sendBtn)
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
