package id.startapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import id.startapp.presentation.util.returnTo

/**
 * Opened by `<the app's URL scheme>://return`, the address a page in the browser tab ends with. It shows nothing and
 * reads nothing from the address: it only brings the app back in front, without the tab.
 */
class ReturnActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(returnTo(this, MainActivity::class.java))
        finish()
    }
}
