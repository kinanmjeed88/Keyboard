package com.example.smartkeyboard.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

/**
 * نشاط وسيط لطلب صلاحية الميكروفون (§3.11):
 * يُطلب الإذن عند الحاجة فقط، ويعيد النتيجة إلى خدمة الكيبورد
 * عبر مؤشّر في العملية نفسها (الخدمات لا تملك startActivityForResult).
 */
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
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            deliver(granted)
        } else {
            deliver(false)
        }
        finish()
    }

    override fun onDestroy() {
        // إن أُغلق النشاط دون نتيجة (زر الرجوع) نعيد فشلاً حتى لا يعلّق الطلب
        if (!delivered) deliver(false)
        super.onDestroy()
    }

    private fun deliver(granted: Boolean) {
        if (delivered) return
        delivered = true
        val cb = pendingCallback
        pendingCallback = null
        cb?.invoke(granted)
    }

    companion object {
        private const val REQ_MIC = 9021
        private var pendingCallback: ((Boolean) -> Unit)? = null

        /** تشغيل النشاط وإرجاع النتيجة عبر [onResult] (على الخيط الرئيسي) */
        fun request(context: Context, onResult: (Boolean) -> Unit) {
            pendingCallback = onResult
            context.startActivity(Intent(context, PermissionProxyActivity::class.java))
        }
    }
}
