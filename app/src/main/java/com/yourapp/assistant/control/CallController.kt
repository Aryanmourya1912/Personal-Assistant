package com.yourapp.assistant.control

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import com.yourapp.assistant.brain.ExecutionResult

class CallController(private val context: Context) {

    fun makeCall(target: String): ExecutionResult {
        if (!hasPermission(Manifest.permission.CALL_PHONE)) {
            return ExecutionResult(false, "CALL_PHONE permission is not granted.")
        }

        val cleanedDigits = target.replace(Regex("""[\s\-()]"""), "")
        val phoneNumber = if (cleanedDigits.matches(Regex("""^\+?\d{3,15}$"""))) {
            cleanedDigits
        } else {
            if (!hasPermission(Manifest.permission.READ_CONTACTS)) {
                return ExecutionResult(false, "READ_CONTACTS permission is needed to call '$target'.")
            }
            lookupContactNumber(target)
                ?: return ExecutionResult(false, "No contact found matching '$target'.")
        }

        val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$phoneNumber")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ExecutionResult(true, "Calling $target ($phoneNumber)")
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun endCall(): ExecutionResult {
        if (!hasPermission(Manifest.permission.ANSWER_PHONE_CALLS)) {
            return ExecutionResult(false, "ANSWER_PHONE_CALLS permission is not granted.")
        }

        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        val ended = telecomManager.endCall()
        return if (ended) {
            ExecutionResult(true, "Call ended.")
        } else {
            ExecutionResult(false, "No active call to end.")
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
            var fallbackNumber: String? = null

            while (cursor.moveToNext()) {
                val displayName = cursor.getString(nameIdx).orEmpty()
                val number = cursor.getString(numIdx).orEmpty()
                if (displayName.equals(queryName, ignoreCase = true)) {
                    return number
                }
                if (fallbackNumber == null) {
                    fallbackNumber = number
                }
            }
            return fallbackNumber
        }
        return null
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
