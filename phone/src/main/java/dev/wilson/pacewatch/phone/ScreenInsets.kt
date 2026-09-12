package dev.wilson.pacewatch.phone

import android.graphics.Rect
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import androidx.activity.ComponentActivity

/** Keep the scroll viewport outside system overlays, including the focused-field keyboard. */
internal fun ComponentActivity.setInsetContent(content: View) {
    val viewport = FrameLayout(this).apply { addView(content, FrameLayout.LayoutParams(-1, -1)) }
    viewport.setOnApplyWindowInsetsListener { _, insets ->
        val safe =
            insets.getInsets(
                WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout() or
                    WindowInsets.Type.ime()
            )
        viewport.setPadding(safe.left, safe.top, safe.right, safe.bottom)
        if (insets.isVisible(WindowInsets.Type.ime())) {
            viewport.post {
                content
                    .findFocus()
                    ?.takeIf { it !== content }
                    ?.let { field ->
                        field.requestRectangleOnScreen(Rect(0, 0, field.width, field.height), true)
                    }
            }
        }
        insets
    }
    setContentView(viewport)
}
