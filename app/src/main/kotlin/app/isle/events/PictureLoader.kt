package app.isle.events

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Brings the pictures of notifications into the art store, in the background.
 *
 * Some notifications change several times a second. Each activity therefore has one worker that always
 * takes the latest picture and skips whatever came in between.
 */
internal class PictureLoader(
    private val context: Context,
    private val scope: CoroutineScope,
    private val art: ArtStore,
) {
    private class Request(val picture: Picture, val packageName: String)

    private class Worker(val requests: MutableStateFlow<Request?>, val job: Job)

    private val workers = HashMap<String, Worker>()

    fun load(id: String, picture: Picture?, packageName: String) {
        if (picture == null) return forget(id)
        val worker = workers.getOrPut(id) {
            val requests = MutableStateFlow<Request?>(null)
            Worker(requests, scope.launch { work(id, requests) })
        }
        worker.requests.value = Request(picture, packageName)
    }

    fun forget(id: String) {
        workers.remove(id)?.job?.cancel()
        art.remove(id)
    }

    private suspend fun work(id: String, requests: MutableStateFlow<Request?>) {
        var last: Bitmap? = null
        requests.filterNotNull().collect { request ->
            val bitmap = withContext(Dispatchers.Default) {
                val next = draw(request.picture) ?: AppInfo.icon(context, request.packageName, SIDE)
                next.takeUnless { it == null || last?.sameAs(it) == true }
            } ?: return@collect
            last = bitmap
            art.put(id, ArtStore.prepare(bitmap, request.picture.style))
        }
    }

    private fun draw(picture: Picture): Bitmap? = try {
        val drawable = picture.icon?.loadDrawable(context)
        (drawable as? BitmapDrawable)?.bitmap ?: drawable?.toBitmap(SIDE, SIDE)
    } catch (_: RuntimeException) {
        // The icon belongs to another app and may point at something Isle cannot open.
        null
    }

    private companion object {
        const val SIDE = 192
    }
}
