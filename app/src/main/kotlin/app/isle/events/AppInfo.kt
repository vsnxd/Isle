package app.isle.events

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.core.graphics.drawable.toBitmap

/** Names and icons of other apps. */
object AppInfo {

    fun label(context: Context, packageName: String): String = try {
        val packages = context.packageManager
        packages.getApplicationLabel(packages.getApplicationInfo(packageName, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        packageName.substringAfterLast('.').replaceFirstChar(Char::uppercase)
    }

    /** Reads from storage, so not for the main thread. */
    fun icon(context: Context, packageName: String, sizePx: Int): Bitmap? = try {
        context.packageManager.getApplicationIcon(packageName).toBitmap(sizePx, sizePx)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}
