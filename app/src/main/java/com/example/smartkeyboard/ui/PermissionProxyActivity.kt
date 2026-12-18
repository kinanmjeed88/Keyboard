package com.example.smartkeyboard.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

/** Single in-process permission request for the IME's microphone action. */
class PermissionProxyActivity : AppCompatActivity() {
    private var delivered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            deliver(true)
            finish()
            return
        }
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.RECORD_AUDIO),
            REQ_MIC
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC) {
            deliver(
                grantResults.isNotEmpty() &&
                    grantResults[0] == PackageManager.PERMISSION_GRANTED
            )
        } else {
            deliver(false)
        }
        finish()
    }

    override fun onDestroy() {
        // Back/outside cancellation must not leave the IME waiting forever.
        if (!delivered) deliver(false)
        super.onDestroy()
    }

    private fun deliver(granted: Boolean) {
        if (delivered) return
        delivered = true
        val callback = pendingCallback
        pendingCallback = null
        callback?.invoke(granted)
    }

    companion object {
        private const val REQ_MIC = 9021
        // Requests originate on the main thread. Do not replace an outstanding
        // callback: doing so could deliver one field's result to another field.
        private var pendingCallback: ((Boolean) -> Unit)? = null

        /** Release a service-owned callback when the IME itself is destroyed. */
        fun cancelPending() {
            pendingCallback = null
        }

        fun request(context: Context, onResult: (Boolean) -> Unit) {
            if (pendingCallback != null) {
                onResult(false)
                return
            }
            pendingCallback = onResult
            try {
                context.startActivity(
                    Intent(context, PermissionProxyActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: RuntimeException) {
                pendingCallback = null
                onResult(false)
            }
        }
    }
}
