package com.Two.assistant.chat

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.Two.assistant.MainActivity
import com.Two.assistant.media.AttachmentStore
import kotlinx.coroutines.launch

class ShareToTwoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val intent = intent
        val action = intent.action
        val type = intent.type

        lifecycleScope.launch {
            if (Intent.ACTION_SEND == action && type != null) {
                val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (uri != null) {
                    AttachmentStore.saveUri(this@ShareToTwoActivity, uri)
                }
            } else if (Intent.ACTION_SEND_MULTIPLE == action && type != null) {
                val uris = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                uris?.forEach { uri ->
                    AttachmentStore.saveUri(this@ShareToTwoActivity, uri)
                }
            }

            // Launch MainActivity
            val mainIntent = Intent(this@ShareToTwoActivity, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            startActivity(mainIntent)
            finish()
        }
    }
}
