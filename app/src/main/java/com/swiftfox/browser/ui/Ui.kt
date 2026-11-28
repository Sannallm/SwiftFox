package com.swiftfox.browser.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.swiftfox.browser.R

/** Material Icons 字体图标编码。图标字体来自 Google Material Design Icons（Apache 2.0）。 */
object Icons {
    const val BACK = "\ue5c4"
    const val FORWARD = "\ue5c8"
    const val HOME = "\ue88a"
    const val RELOAD = "\ue5d5"
    const val CLOSE = "\ue5cd"
    const val MENU = "\ue5d2"
    const val ADD = "\ue145"
    const val LOCK = "\ue897"
    const val GLOBE = "\ue80b"
    const val SEARCH = "\ue8b6"
    const val STAR = "\ue838"
    const val STAR_BORDER = "\ue83a"
    const val HISTORY = "\ue889"
    const val DOWNLOAD = "\ue2c4"
    const val KEY = "\ue0da"
    const val TRANSLATE = "\ue8e2"
    const val DESKTOP = "\ue30c"
    const val DARK = "\ue51c"
    const val FIND = "\ue880"
    const val ZOOM = "\ue8ff"
    const val SHARE = "\ue80d"
    const val BUG = "\ue868"
    const val SETTINGS = "\ue8b8"
    const val INFO = "\ue88e"
    const val DELETE = "\ue872"
    const val PAUSE = "\ue034"
    const val PLAY = "\ue037"
    const val CANCEL = "\ue5c9"
    const val EYE = "\ue8f4"
    const val EYE_OFF = "\ue8f5"
    const val CHECK = "\ue5ca"
    const val SECURITY = "\ue32a"
    const val OPEN_NEW = "\ue89e"
    const val CHEVRON = "\ue5cc"
    const val TAB = "\ue8d8"
    const val FILE = "\ue24d"
    const val IMAGE = "\ue3f4"
    const val VIDEO = "\ue02c"
    const val MUSIC = "\ue3a1"
    const val APK = "\ue859"
    const val PDF = "\ue415"
    const val ARCHIVE = "\ue149"
    const val CODE = "\ue86f"
    const val REFRESH = "\ue5d5"
    const val COPY = "\ue14d"
    const val LINK = "\ue157"
    const val SHIELD = "\ue32a"
    const val FOLDER = "\ue2c7"
    const val SPEED = "\ue9e4"
    const val SYNC = "\ue627"
    const val CLEANING = "\ue16c"
    const val WARNING = "\ue002"
}

fun TextView.setIcon(code: String, @ColorRes colorRes: Int = R.color.icon) {
    typeface = ResourcesCompat.getFont(context, R.font.material_icons) ?: Typeface.DEFAULT
    text = code
    includeFontPadding = false
    setTextColor(ContextCompat.getColor(context, colorRes))
}

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

fun View.visible(show: Boolean, invisible: Boolean = false) {
    visibility = if (show) View.VISIBLE else if (invisible) View.INVISIBLE else View.GONE
}

fun Context.toast(message: CharSequence?) {
    if (message.isNullOrEmpty()) return
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

fun Context.hideKeyboard(view: View) {
    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
    imm.hideSoftInputFromWindow(view.windowToken, 0)
}

fun Context.confirm(title: CharSequence, message: CharSequence, onConfirm: () -> Unit) {
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setMessage(message)
        .setNegativeButton(R.string.common_cancel, null)
        .setPositiveButton(R.string.common_ok) { _, _ -> onConfirm() }
        .show()
}

fun Context.color(@ColorRes res: Int): Int = ContextCompat.getColor(this, res)

fun Context.colorStateList(@ColorRes res: Int): ColorStateList = ColorStateList.valueOf(color(res))
