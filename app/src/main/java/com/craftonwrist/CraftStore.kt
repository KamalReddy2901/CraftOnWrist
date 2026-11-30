package com.craftonwrist

import android.app.Application
import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import java.security.KeyStore
import java.time.Duration
import java.time.Instant
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

private class Connection(val url: String, val token: String) {
    init {
        val uri = Uri.parse(url)
        require(uri.scheme == "https" && uri.encodedAuthority == "connect.craft.do" &&
            uri.query == null && uri.fragment == null &&
            Regex("/links?/[A-Za-z0-9_-]+/api/v1/?").matches(uri.encodedPath.orEmpty()))
        require(token.none { it.isISOControl() })
    }
}

private class SecretStore(context: Context) {
    private val file = AtomicFile(context.noBackupFilesDir.resolve("connection.sealed"))
    private val alias = "craft_connection"
    private val algorithm = "AES/GCM/NoPadding"

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
            generateKey()
        }
    }

    fun read(): Connection? {
        if (!file.baseFile.exists()) return null
        val bytes = file.readFully()
        val cipher = Cipher.getInstance(algorithm)
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        val json = JSONObject(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
        return Connection(json.getString("url"), json.getString("token"))
    }

    fun save(connection: Connection) {
        val cipher = Cipher.getInstance(algorithm)
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        val json = JSONObject().put("url", connection.url).put("token", connection.token)
        file.replace(cipher.iv + cipher.doFinal(json.toString().toByteArray()))
    }
}

private fun AtomicFile.replace(bytes: ByteArray) {
    val output = startWrite()
    try {
        output.write(bytes)
        finishWrite(output)
    } catch (error: Exception) {
        failWrite(output)
        throw error
    }
}

internal data class Snapshot(val tasks: TaskList, val synced: Instant, val etag: String)
internal data class SyncState(
    val snapshot: Snapshot? = null,
    val connected: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
)

internal class CraftStore(private val context: Context) {
    private val secretStore = SecretStore(context)
    private val cache = AtomicFile(context.noBackupFilesDir.resolve("craft-cache.json"))
    private val lock = Mutex()
    private val mutable = MutableStateFlow(SyncState())
    val state = mutable.asStateFlow()
    private var payload: JSONObject? = null
    @Volatile private var loaded = false

    private fun load() {
        if (loaded) return
        val connected = runCatching { secretStore.read() != null }
        val snapshot = runCatching {
            val envelope = JSONObject(String(cache.readFully(), Charsets.UTF_8))
            val document = envelope.getJSONObject("document")
            val snapshot = Snapshot(
                CraftParser.parse(document),
                Instant.parse(envelope.getString("synced")),
                envelope.optString("etag"),
            )
            payload = document
            snapshot
        }.getOrNull()
        mutable.value = SyncState(snapshot, connected.getOrDefault(false), error = if (connected.isFailure)
            "Reconnect Craft to restore access." else null)
        loaded = true
    }

    suspend fun local(): SyncState {
        if (loaded) return state.value
        return withContext(Dispatchers.IO) { lock.withLock { load(); state.value } }
    }

    suspend fun configure(url: String, token: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            load()
            val connection = Connection(url.trim(), token.trim())
            secretStore.save(connection)
            mutable.value = mutable.value.copy(connected = true, error = null)
        }
        refresh(force = true)
    }

    suspend fun refresh(force: Boolean = false, recoverInBackground: Boolean = true): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            load()
            val current = state.value
            if (!current.connected) return@withLock true
            if (!force && current.error == null &&
                current.snapshot?.synced?.isAfter(Instant.now().minus(Duration.ofMinutes(2))) == true
            ) return@withLock true
            mutable.value = current.copy(busy = true)
            try {
                val connection = requireNotNull(secretStore.read())
                fetchDocument(connection, current.snapshot?.etag?.takeUnless { force }.orEmpty())
                true
            } catch (error: CancellationException) {
                mutable.value = current
                throw error
            } catch (error: CraftFailure) {
                mutable.value = current.copy(error = error.message)
                !error.retry
            } catch (_: IOException) {
                mutable.value = current.copy(error = "Craft is unreachable. Sync will resume automatically.")
                false
            } catch (_: Exception) {
                mutable.value = current.copy(error = "Couldn’t read the Craft document or connection.")
                true
            }
        }
    }.also { completed ->
        if (!completed && recoverInBackground) queueSyncRecovery(context)
    }

    // Serialize edits with reads so an older sync cannot overwrite a freshly confirmed edit.
    suspend fun edit(change: TaskEdit): String? = withContext(Dispatchers.IO) {
        lock.withLock {
            load()
            if (!state.value.connected) return@withLock "Connect Craft before editing tasks."
            mutable.value = state.value.copy(busy = true)
            var writeAttempted = false
            try {
                val connection = requireNotNull(secretStore.read())
                val fresh = fetchDocument(connection, keepBusy = true)
                change.validate(fresh.tasks)?.let { return@withLock it }

                val request = connection.request(change.endpoint).apply {
                    requestMethod = "PUT"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    val body = change.requestBody().toString().toByteArray(Charsets.UTF_8)
                    setFixedLengthStreamingMode(body.size)
                    writeAttempted = true
                    try {
                        outputStream.use { it.write(body) }
                    } catch (error: IOException) {
                        disconnect()
                        throw error
                    }
                }
                val acknowledged = try {
                    when (val status = request.responseCode) {
                        200 -> change.acknowledged(request.readJson())
                        401, 403 -> return@withLock "Set this Craft connection to Read and write to edit tasks."
                        404, 409 -> return@withLock "The task changed in Craft. Refresh and try again."
                        429 -> return@withLock "Craft is rate limiting. Try the edit again later."
                        in 500..599 -> throw IOException("Craft write status $status")
                        else -> return@withLock "Craft couldn’t save the edit (HTTP $status)."
                    }
                } finally {
                    request.disconnect()
                }
                fetchDocument(connection)
                if (acknowledged) null else "Craft refreshed. Check whether the change was applied."
            } catch (error: CancellationException) {
                if (writeAttempted) queueSyncRecovery(context)
                throw error
            } catch (error: CraftFailure) {
                if (error.retry || writeAttempted) queueSyncRecovery(context)
                if (writeAttempted) "Couldn’t confirm the edit. Refresh before trying again." else error.message
            } catch (_: Exception) {
                queueSyncRecovery(context)
                if (writeAttempted) "Couldn’t confirm the edit. Refresh before trying again."
                else "Couldn’t reach Craft to edit this task."
            } finally {
                mutable.value = state.value.copy(busy = false)
            }
        }
    }

    private fun Connection.request(path: String): HttpsURLConnection =
        (URL(url.trimEnd('/') + path).openConnection() as HttpsURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 16_000
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            if (token.isNotEmpty()) setRequestProperty("Authorization", "Bearer $token")
        }

    private fun HttpsURLConnection.readJson() =
        inputStream.bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }

    private fun fetchDocument(connection: Connection, etag: String = "", keepBusy: Boolean = false): Snapshot {
        val request = connection.request("/blocks?id=$DOCUMENT_ID&maxDepth=-1")
        if (etag.isNotBlank()) request.setRequestProperty("If-None-Match", etag)
        try {
            val status = request.responseCode
            val document = when (status) {
                200 -> request.readJson()
                304 -> requireNotNull(payload)
                401, 403 -> throw CraftFailure("Craft denied access. Check the API URL and key.")
                404 -> throw CraftFailure("Document unavailable. Check the connection’s document selection.")
                408 -> throw CraftFailure("Craft timed out. Sync will resume automatically.", true)
                429 -> throw CraftFailure("Craft is rate limiting. Try again later.", true)
                in 500..599 -> throw CraftFailure("Craft is temporarily unavailable.", true)
                else -> throw CraftFailure("Craft returned HTTP $status.")
            }
            val snapshot = Snapshot(
                CraftParser.parse(document), Instant.now(),
                request.getHeaderField("ETag") ?: if (status == 304) etag else "",
            )
            val envelope = JSONObject().put("document", document)
                .put("synced", snapshot.synced.toString()).put("etag", snapshot.etag)
            cache.replace(envelope.toString().toByteArray())
            payload = document
            val previous = state.value.snapshot
            mutable.value = SyncState(snapshot, connected = true, busy = keepBusy)
            if (snapshot.tasks != previous?.tasks) updateWatchSurfaces(context)
            return snapshot
        } finally {
            request.disconnect()
        }
    }

    private class CraftFailure(override val message: String, val retry: Boolean = false) : Exception(message)
}

internal class WristApplication : Application() {
    val store by lazy { CraftStore(this) }
}

internal val Context.craftStore get() = (applicationContext as WristApplication).store

private val connectedNetwork = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

private fun queueSyncRecovery(context: Context) {
    val request = OneTimeWorkRequestBuilder<SyncWorker>()
        .setConstraints(connectedNetwork)
        .setInitialDelay(Duration.ofSeconds(30))
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofMinutes(1))
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork("craft-sync-recovery", ExistingWorkPolicy.KEEP, request)
}

internal fun scheduleSync(context: Context) {
    val sync = PeriodicWorkRequestBuilder<SyncWorker>(Duration.ofHours(1), Duration.ofMinutes(15))
        .setConstraints(connectedNetwork)
        .build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork("craft-sync", ExistingPeriodicWorkPolicy.KEEP, sync)
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        if (applicationContext.craftStore.refresh(recoverInBackground = false)) {
            checkReminders(applicationContext)
            Result.success()
        } else {
            Result.retry()
        }
}
