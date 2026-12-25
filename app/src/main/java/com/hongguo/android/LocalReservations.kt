// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.Context
import android.util.AtomicFile
import com.hongguo.account.AccountState
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * An upcoming work reserved on this device, without an account. Kept separately from the cloud
 * reservation list so it survives logout, offline use and account switching.
 */
internal data class LocalReservation(
    /** Series id of the upcoming work. */
    val id: String,
    val card: DramaCard,
    val releaseText: String = "",
    val publishAt: Long = 0L,
    val createdAt: Long = 0L,
)

/** Series ids are numeric; local storage accepts the same long ids the media routes already use. */
internal fun validLocalReservationId(value: String): Boolean = value.matches(Regex("[0-9]{1,64}")) && value.any { it != '0' }

/** Pure JSON codec; the store only touches Android's AtomicFile. */
internal object LocalReservationCodec {
    private const val VERSION = 1

    fun encode(entries: List<LocalReservation>): String {
        val root = JSONObject().put("version", VERSION)
        val rows = JSONArray()
        entries.forEach { entry ->
            rows.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("title", entry.card.title)
                    .put("cover", entry.card.cover)
                    .put("episodeCount", entry.card.episodeCount)
                    .put("summary", entry.card.summary)
                    .put("releaseText", entry.releaseText)
                    .put("publishAt", entry.publishAt)
                    .put("createdAt", entry.createdAt),
            )
        }
        return root.put("entries", rows).toString()
    }

    fun decode(raw: String): List<LocalReservation> {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        val rows = root.optJSONArray("entries") ?: return emptyList()
        val seen = HashSet<String>()
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = row.optString("id", "").trim()
            if (!validLocalReservationId(id) || !seen.add(id)) return@mapNotNull null
            val title = row.optString("title", "").trim()
            val cover = row.optString("cover", "").trim()
            LocalReservation(
                id = id,
                card = DramaCard(
                    id = id,
                    title = title,
                    cover = cover,
                    episodeCount = row.optInt("episodeCount", 0).coerceAtLeast(0),
                    summary = row.optString("summary", "").trim(),
                ),
                releaseText = row.optString("releaseText", "").trim().take(60),
                publishAt = row.optLong("publishAt", 0L).coerceAtLeast(0L),
                createdAt = row.optLong("createdAt", 0L).coerceAtLeast(0L),
            )
        }
    }
}

/**
 * Device-local reservations persisted as `files/local-reservations.json` (AtomicFile).
 * A corrupt or unreadable file is treated as empty instead of crashing the app.
 */
internal class LocalReservationStore private constructor(private val file: AtomicFile) {
    constructor(context: Context) : this(AtomicFile(File(context.filesDir, "local-reservations.json")))

    private val lock = Any()
    private val _entries = MutableStateFlow(readFromDisk())
    val entries: StateFlow<List<LocalReservation>> = _entries.asStateFlow()

    /** Returns true when the work was newly reserved. Throws IOException if it cannot be persisted. */
    fun add(card: DramaCard, releaseText: String, publishAt: Long = 0L): Boolean = synchronized(lock) {
        if (!validLocalReservationId(card.id)) return false
        val current = _entries.value
        if (current.any { it.id == card.id }) return false
        val entry = LocalReservation(
            id = card.id,
            card = card.copy(id = card.id, title = card.title.trim().take(200), summary = card.summary.trim().take(4000)),
            releaseText = releaseText.trim().take(60),
            publishAt = publishAt.coerceAtLeast(0L),
            createdAt = System.currentTimeMillis(),
        )
        val next = listOf(entry) + current
        persist(next)
        _entries.value = next
        true
    }

    /** Returns true when a local reservation was removed. */
    fun remove(id: String): Boolean = synchronized(lock) {
        val current = _entries.value
        val next = current.filterNot { it.id == id }
        if (next.size == current.size) return false
        persist(next)
        _entries.value = next
        true
    }

    private fun readFromDisk(): List<LocalReservation> = runCatching {
        if (!file.baseFile.exists()) return@runCatching emptyList()
        LocalReservationCodec.decode(file.readFully().toString(Charsets.UTF_8))
    }.getOrDefault(emptyList())

    private fun persist(entries: List<LocalReservation>) {
        var stream: java.io.FileOutputStream? = null
        try {
            stream = file.startWrite()
            stream.write(LocalReservationCodec.encode(entries).toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (error: Exception) {
            if (stream != null) file.failWrite(stream)
            throw IOException("本机预约保存失败", error)
        }
    }
}

/**
 * Overlays device-local reservations on the cloud account state for display. Cloud entries win
 * when both refer to the same series; local-only entries are listed first with their release text.
 */
internal fun AccountState.withLocalReservations(entries: List<LocalReservation>): AccountState {
    if (entries.isEmpty()) return this
    val cloudIds = reservations.map { it.card.id.removePrefix("reservation:") }.toSet()
    val localOnly = entries.filter { it.id !in cloudIds }
    if (localOnly.isEmpty()) return this
    val localEntries = localOnly.map { LibraryEntry(card = it.card, updatedAt = it.createdAt) }
    val localRelease = localOnly.filter { it.releaseText.isNotEmpty() }.associate { it.card.id to it.releaseText }
    val localOnline = localOnly.filter { it.id in reservationOnlineIds }.map { it.id }.toSet()
    return copy(
        reservations = localEntries + reservations,
        reservationOnlineIds = reservationOnlineIds + localOnline,
        reservationReleaseTexts = reservationReleaseTexts + localRelease,
        localReservationIds = localOnly.associate { it.card.id to it.id },
    )
}
