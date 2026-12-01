package org.lifedroid.upload

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.lifedroid.R
import org.lifedroid.graph
import org.lifedroid.ui.MainActivity

/** Receives only the browser redirect; pending PKCE state is encrypted on disk. */
class DropboxCallbackActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            setText(R.string.connecting_dropbox)
            setPadding(48, 48, 48, 48)
        })
        lifecycleScope.launch {
            val message = try {
                val uri = intent.data
                require(uri?.scheme == "org.lifedroid" && uri.host == "oauth" && uri.path == "/dropbox") {
                    "Invalid Dropbox sign-in link."
                }
                graph.uploads.dropbox.completeSignIn(
                    uri.getQueryParameter("state"), uri.getQueryParameter("code"), uri.getQueryParameter("error"),
                )
                graph.uploads.uploadNow()
                "Dropbox connected"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: "Could not connect Dropbox. Please try again."
            }
            Toast.makeText(this@DropboxCallbackActivity, message, Toast.LENGTH_LONG).show()
            startActivity(Intent(this@DropboxCallbackActivity, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            })
            finish()
        }
    }
}
