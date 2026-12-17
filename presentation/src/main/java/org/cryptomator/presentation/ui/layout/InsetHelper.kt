package org.cryptomator.presentation.ui.layout

import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.max

/** Apply system bar insets as *padding* on any View (e.g., toolbars, scroll containers). The bottom edge is handled by [consumeBottomInsetsAsPadding]. */
fun View.applySystemBarsPadding(
	left: Boolean = false,
	top: Boolean = false,
	right: Boolean = false
) {
	val baseL = paddingLeft
	val baseT = paddingTop
	val baseR = paddingRight

	ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
		val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
		v.updatePadding(
			left = if (left) baseL + sys.left else baseL,
			top = if (top) baseT + sys.top else baseT,
			right = if (right) baseR + sys.right else baseR
		)
		insets
	}
	requestApplyInsetsWhenAttached()
}

/** Apply system bar insets as *margins* (useful for floating views like FABs). The bottom edge is handled by [consumeBottomInsetsAsPadding]. */
fun View.applySystemBarsMargins(
	start: Boolean = false,
	top: Boolean = false,
	end: Boolean = false
) {
	val lp = layoutParams as? ViewGroup.MarginLayoutParams ?: return
	val baseStart = lp.marginStart
	val baseEnd = lp.marginEnd
	val baseTop = lp.topMargin

	ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
		val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())

		if (start) lp.marginStart = baseStart + sys.left
		if (end) lp.marginEnd = baseEnd + sys.right
		if (top) lp.topMargin = baseTop + sys.top

		v.layoutParams = lp
		insets
	}
	requestApplyInsetsWhenAttached()
}

/**
 * Keeps everything inside this view above the navigation bar and the keyboard: pads the view by their height and hides
 * that part of the insets from its children, so none of them has to handle the bottom edge on its own.
 */
fun View.consumeBottomInsetsAsPadding() {
	val baseBottom = paddingBottom

	ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
		val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
		val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
		val btm = max(sys.bottom, ime.bottom)
		v.updatePadding(bottom = baseBottom + btm)
		insets.inset(0, 0, 0, btm)
	}
	requestApplyInsetsWhenAttached()
}

/** Helper for preferences */
fun RecyclerView.applyPreferenceInsets(
	left: Boolean = true,
	right: Boolean = true
) {
	clipToPadding = false
	scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
	applySystemBarsPadding(left = left, right = right)
}

/** Ensure we receive insets once attached. */
private fun View.requestApplyInsetsWhenAttached() {
	if (isAttachedToWindow) requestApplyInsets() else addOnAttachStateChangeListener(
		object : View.OnAttachStateChangeListener {
			override fun onViewAttachedToWindow(v: View) {
				v.removeOnAttachStateChangeListener(this); v.requestApplyInsets()
			}

			override fun onViewDetachedFromWindow(v: View) {}
		}
	)
}
