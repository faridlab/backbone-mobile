package id.startapp

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.arkivanov.decompose.defaultComponentContext
import id.startapp.presentation.root.App
import id.startapp.presentation.root.createRootComponent

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isSecondCopy()) {
            finish()
            return
        }
        enableEdgeToEdge()

        val root = createRootComponent(defaultComponentContext())
        setContent { App(root) }
    }

    /**
     * An app first opened by an installer's "Open" gets a new copy from Android at every tap on its icon, on top of
     * what the person was doing. Finishing that copy shows the app as it was left.
     */
    private fun isSecondCopy(): Boolean =
        !isTaskRoot && intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
}
