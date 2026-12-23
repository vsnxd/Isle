package app.isle.events

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle

/** Presses other apps' buttons on behalf of a tap in the island. */
internal class PendingIntents(private val context: Context) {

    /** @return false when the app has taken its button back. */
    fun send(intent: PendingIntent?, fillIn: Intent? = null): Boolean {
        if (intent == null) return false
        return try {
            intent.send(context, 0, fillIn, null, null, null, options())
            true
        } catch (_: PendingIntent.CanceledException) {
            false
        }
    }

    /** Answers a message the way the system's own reply field does. */
    fun reply(action: Notification.Action, text: String): Boolean {
        val inputs = action.remoteInputs ?: return false
        val results = Bundle()
        inputs.filter(RemoteInput::getAllowFreeFormInput).forEach { results.putCharSequence(it.resultKey, text) }
        val fillIn = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(inputs, fillIn, results)
        RemoteInput.setResultsSource(fillIn, RemoteInput.SOURCE_FREE_FORM_INPUT)
        return send(action.actionIntent, fillIn)
    }

    fun launch(packageName: String?): Boolean =
        packageName?.let(context.packageManager::getLaunchIntentForPackage)?.let(::start) ?: false

    fun start(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    /**
     * Android 14 and later only open a screen from the background when the sender agrees to it. The
     * person has just tapped, so Isle does.
     */
    private fun options(): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        val mode =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
            } else {
                @Suppress("DEPRECATION")
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
            }
        return ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(mode).toBundle()
    }
}
