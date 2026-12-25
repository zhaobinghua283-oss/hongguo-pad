package com.hongguo.account

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.android.DramaCard
import com.hongguo.android.HongguoApplication
import com.hongguo.android.LibraryEntry
import com.hongguo.android.LocalReservationStore
import com.hongguo.android.withLocalReservations
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** UI recreation does not create a new login session or resend a verification code. */
class AccountViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = (application as HongguoApplication).accountRepository
    private val localReservations = (application as HongguoApplication).localReservations
    val state = repository.state
    /** Device-local reservations; empty for accounts that never reserved without logging in. */
    internal val localEntries = localReservations.entries
    /** Cloud account state with this device's reservations overlaid; use this for shelf display. */
    internal val reservationState = combine(repository.state, localReservations.entries) { account, device ->
        account.withLocalReservations(device)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        repository.state.value.withLocalReservations(localReservations.entries.value),
    )
    val ownerKey: String? get() = repository.ownerKey
    val sessionKey: String get() = repository.sessionKey

    /** Reserve an upcoming work on this device without logging in. Returns true when newly saved. */
    internal fun reserveLocal(card: DramaCard, releaseText: String): Boolean = runCatching {
        localReservations.add(card, releaseText)
    }.getOrDefault(false)

    internal fun cancelLocalReservation(id: String): Boolean = runCatching { localReservations.remove(id) }.getOrDefault(false)

    fun startQrLogin() = repository.startQrLogin()
    fun cancelLogin() = repository.cancelLogin()
    fun sendSms(phone: String) = repository.sendSms(phone)
    fun verifySms(code: String) = repository.verifySms(code)
    fun retryWebsiteAccount() = repository.retryWebsiteAccount()
    fun logout() = repository.logout()
    fun refresh() = repository.refresh()
    fun setSyncEnabled(enabled: Boolean) = repository.setSyncEnabled(enabled)
    fun setFavorite(card: DramaCard, add: Boolean, expectedOwner: String? = ownerKey) = repository.setFavorite(card, add, expectedOwner)
    fun resolveFavorite(seriesId: String) = repository.resolveFavorite(seriesId)
    fun reserve(work: RelatedWork, expectedOwner: String? = ownerKey) = repository.reserve(work, expectedOwner)
    fun selectSection(section: AccountSection) = repository.selectSection(section)
    fun consumeMessage() = repository.consumeMessage()
    fun consumeReservationResult(result: ReservationResult) = repository.consumeReservationResult(result)
    fun reportProgress(entry: LibraryEntry, durationMs: Long, force: Boolean = false, ownerKey: String? = this.ownerKey) =
        repository.reportProgress(entry, durationMs, force, ownerKey)
    fun flushProgress(ownerKey: String?) = repository.flushProgress(ownerKey)
}
