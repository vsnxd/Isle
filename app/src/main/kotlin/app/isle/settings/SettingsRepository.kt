package app.isle.settings

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Reads and writes [IsleSettings]. One instance per process, shared by the app and its services. */
class SettingsRepository(context: Context, private val scope: CoroutineScope) {

    private val store = DataStoreFactory.create(
        serializer = SettingsSerializer,
        // A damaged file must not take the overlay down with it.
        corruptionHandler = ReplaceFileCorruptionHandler { IsleSettings() },
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        produceFile = { context.applicationContext.dataStoreFile("isle.json") },
    )

    private val updates: Flow<IsleSettings> = store.data.catch { error ->
        if (error is IOException) emit(IsleSettings()) else throw error
    }

    /** Null until the file has been read, so nobody acts on defaults by mistake. */
    val settings: StateFlow<IsleSettings?> = updates.stateIn(scope, SharingStarted.Eagerly, null)

    fun update(transform: (IsleSettings) -> IsleSettings) {
        scope.launch {
            try {
                store.updateData { transform(it) }
            } catch (_: IOException) {
                // Storage is full or broken. The old settings stay in effect, which the UI shows.
            }
        }
    }
}

internal object SettingsSerializer : Serializer<IsleSettings> {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    override val defaultValue = IsleSettings()

    override suspend fun readFrom(input: InputStream): IsleSettings = try {
        json.decodeFromString(IsleSettings.serializer(), input.readBytes().decodeToString())
    } catch (error: SerializationException) {
        throw CorruptionException("Settings cannot be read", error)
    }

    override suspend fun writeTo(t: IsleSettings, output: OutputStream) {
        output.write(json.encodeToString(IsleSettings.serializer(), t).encodeToByteArray())
    }
}
