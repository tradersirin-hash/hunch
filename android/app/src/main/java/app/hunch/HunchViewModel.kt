package app.hunch

import android.app.Application
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.withResumed
import com.funkatronics.encoders.Base58
import com.solanamobile.seekerconnect.SeekerConnectException
import com.solanamobile.seekerconnect.SeekerConnectException.Code
import com.solanamobile.seekerconnect.SeekerConnectPresenter
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

enum class Tab { TODAY, LEAGUE, YOU }

sealed interface SealStep {
    data object Idle : SealStep
    data object Building : SealStep
    data object InWallet : SealStep
    /** The first transaction expired while the wallet was open; a fresh one is waiting in the wallet. */
    data object InWalletAgain : SealStep
    data class Confirming(val signature: String) : SealStep
    data class Done(val seal: Seal) : SealStep
    data class Failed(val message: String, val suggestMainnet: Boolean = false) : SealStep
}

data class UiState(
    val wallet: String? = null,
    val network: String = Wallet.DEVNET,
    val tab: Tab = Tab.TODAY,
    val clockOffset: Long = 0,
    val today: Today? = null,
    val practice: Round? = null,
    val loading: Boolean = false,
    val error: String? = null,
    /** The round on screen, daily or practice; null shows the tabs. */
    val round: Round? = null,
    val live: Live? = null,
    val draft: List<Call?> = listOf(null, null, null),
    val seal: SealStep = SealStep.Idle,
    val me: Me? = null,
    val league: League? = null,
    val leaguePeriod: String = "week",
    val pnl: Pnl? = null,
    val pnlError: String? = null,
    val pnlLoading: Boolean = false,
    val reminders: Boolean = true,
    val connecting: Boolean = false,
)

class HunchViewModel(application: Application) : AndroidViewModel(application) {
    val dialogs = SeekerConnectDialogState()

    // While sealing, the seal bar shows its own error text, so the library's error dialog stays quiet.
    @Volatile private var sealing = false
    private val presenter = object : SeekerConnectPresenter {
        override fun interactionStarted(cancel: () -> Unit): () -> Unit = dialogs.interactionStarted(cancel)
        override fun interactionFailed(e: SeekerConnectException) {
            if (!sealing) dialogs.interactionFailed(e)
        }
    }
    private val wallet = Wallet(application, presenter)
    private val api = ProxyClient(BuildConfig.HUNCH_PROXY_URL)
    private val prefs = Prefs(application)

    private val _ui = MutableStateFlow(UiState(network = prefs.network, reminders = prefs.reminders))
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var roundJob: Job? = null

    init {
        viewModelScope.launch {
            val auth = wallet.of(prefs.network).restore() ?: wallet.devnet.restore()
            val address = auth?.accounts?.firstOrNull()?.address
            prefs.wallet = address
            _ui.update { it.copy(wallet = address) }
            refresh()
        }
    }

    fun now(): Long = System.currentTimeMillis() + _ui.value.clockOffset

    // ---- wallet ----

    fun connect(host: ComponentActivity) {
        if (_ui.value.connecting) return
        _ui.update { it.copy(connecting = true, error = null) }
        host.lifecycleScope.launch {
            try {
                WalletSessionService.start(host)
                val auth = wallet.of(_ui.value.network).connect(host)
                val address = auth.accounts.first().address
                prefs.wallet = address
                _ui.update { it.copy(wallet = address) }
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(error = friendly(e)) }
            } finally {
                WalletSessionService.stop(host)
                _ui.update { it.copy(connecting = false) }
            }
        }
    }

    fun disconnect() = viewModelScope.launch {
        wallet.devnet.disconnect()
        wallet.mainnet.disconnect()
        prefs.wallet = null
        prefs.practiceId = null
        _ui.update { UiState(network = it.network, reminders = it.reminders, today = it.today, league = it.league) }
    }

    fun setNetwork(network: String) {
        prefs.network = network
        _ui.update { it.copy(network = network) }
    }

    fun setReminders(on: Boolean) {
        prefs.reminders = on
        _ui.update { it.copy(reminders = on) }
        val today = _ui.value.today
        if (on && today != null) Reminders.scheduleDaily(getApplication<Application>(), today) else Reminders.cancelDaily(getApplication<Application>())
    }

    // ---- loading ----

    fun selectTab(tab: Tab) {
        _ui.update { it.copy(tab = tab) }
        when (tab) {
            Tab.TODAY -> refresh()
            Tab.LEAGUE -> loadLeague(_ui.value.leaguePeriod)
            Tab.YOU -> loadMe()
        }
    }

    fun refresh() = viewModelScope.launch {
        _ui.update { it.copy(loading = true) }
        try {
            val w = _ui.value.wallet
            val today = retrying { api.today(w) }
            _ui.update { it.copy(today = today, clockOffset = today.now - System.currentTimeMillis(), error = null) }
            val practice = prefs.practiceId?.let { id -> runCatching { api.round(id, w) }.getOrNull() }
            if (practice == null) prefs.practiceId = null
            _ui.update { it.copy(practice = practice) }
            if (prefs.reminders) Reminders.scheduleDaily(getApplication<Application>(), today)
            HunchWidget.save(getApplication<Application>(), today, _ui.value.me, now())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _ui.update { it.copy(error = friendly(e)) }
        } finally {
            _ui.update { it.copy(loading = false) }
        }
    }

    fun loadMe() = viewModelScope.launch {
        val w = _ui.value.wallet ?: return@launch
        runCatching { retrying { api.me(w) } }
            .onSuccess { me ->
                _ui.update { it.copy(me = me) }
                _ui.value.today?.let { HunchWidget.save(getApplication<Application>(), it, me, now()) }
            }
            .onFailure { e -> _ui.update { it.copy(error = friendly(e)) } }
    }

    fun loadLeague(period: String) = viewModelScope.launch {
        _ui.update { it.copy(leaguePeriod = period) }
        runCatching { retrying { api.league(period) } }
            .onSuccess { l -> _ui.update { it.copy(league = l) } }
            .onFailure { e -> _ui.update { it.copy(error = friendly(e)) } }
    }

    fun loadPnl() = viewModelScope.launch {
        val w = _ui.value.wallet ?: return@launch
        _ui.update { it.copy(pnlLoading = true, pnlError = null) }
        runCatching { api.pnl(w) }
            .onSuccess { p -> _ui.update { it.copy(pnl = p) } }
            .onFailure { e -> _ui.update { it.copy(pnlError = friendly(e)) } }
        _ui.update { it.copy(pnlLoading = false) }
    }

    fun dismissError() = _ui.update { it.copy(error = null) }

    /**
     * A slow or waking network drops a request now and then: a read is tried again after 2, 4 and
     * 8 seconds before the error shows. Errors the server reported are not retried.
     */
    private suspend fun <T> retrying(block: suspend () -> T): T {
        var wait = 2_000L
        repeat(3) {
            try {
                return block()
            } catch (e: ApiException) {
                throw e
            } catch (e: IOException) {
                Log.w("Hunch", "request failed, trying again in ${wait / 1000}s", e)
            }
            delay(wait)
            wait *= 2
        }
        return block()
    }

    // ---- rounds ----

    fun startPractice() = viewModelScope.launch {
        val w = _ui.value.wallet ?: return@launch
        _ui.update { it.copy(loading = true) }
        try {
            val r = api.practice(w)
            prefs.practiceId = r.id
            _ui.update { it.copy(practice = r) }
            openRound(r)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _ui.update { it.copy(error = friendly(e)) }
        } finally {
            _ui.update { it.copy(loading = false) }
        }
    }

    /** Shows a round. Open rounds take calls; later states poll live prices until the result is in. */
    fun openRound(r: Round) {
        val draft = r.mine?.calls?.map<Call, Call?> { it } ?: listOf(null, null, null)
        _ui.update { it.copy(round = r, live = null, draft = draft, seal = if (r.mine != null) SealStep.Done(r.mine) else SealStep.Idle) }
        roundJob?.cancel()
        roundJob = viewModelScope.launch { followRound(r.id) }
    }

    // Opened from a notification: the network can need a moment after the app comes back to the
    // foreground, so a failed fetch is retried before giving up.
    fun openRoundById(id: String) = viewModelScope.launch {
        repeat(4) { attempt ->
            val result = runCatching { api.round(id, _ui.value.wallet) }
            result.getOrNull()?.let { openRound(it); return@launch }
            val e = result.exceptionOrNull()
            Log.w("Hunch", "open round $id failed", e)
            if (e !is IOException) return@launch
            delay(1500L * (attempt + 1))
        }
    }

    fun closeRound() {
        roundJob?.cancel()
        roundJob = null
        _ui.update { it.copy(round = null, live = null, seal = SealStep.Idle) }
        refresh()
    }

    private suspend fun followRound(id: String) {
        while (true) {
            val r = _ui.value.round ?: return
            if (r.id != id) return
            val now = now()
            if (r.state == "resolved") return
            if (now >= r.closesAt || r.mine != null) {
                runCatching { api.live(id) }.onSuccess { l -> _ui.update { if (it.round?.id == id) it.copy(live = l) else it } }
            }
            if (now >= r.resolveAt || now in r.opensAt..r.closesAt || r.state == "upcoming") {
                runCatching { api.round(id, _ui.value.wallet) }.onSuccess { fresh ->
                    _ui.update { if (it.round?.id == id) it.copy(round = fresh) else it }
                    if (fresh.state == "resolved") onResolved(fresh)
                }
            }
            delay(if (now >= r.resolveAt) 15_000 else 30_000)
        }
    }

    private fun onResolved(r: Round) {
        prefs.pendingResults = prefs.pendingResults - r.id
        loadMe()
    }

    fun setCall(index: Int, call: Call?) {
        _ui.update { s ->
            if (s.round?.mine != null) s else s.copy(draft = s.draft.toMutableList().also { it[index] = call })
        }
    }

    // ---- sealing ----

    /**
     * Seals the three calls on Solana: the proxy builds a one-memo transaction (and, on devnet,
     * signs it as fee payer), the wallet signs and sends it, and the proxy checks it on chain.
     */
    fun seal(host: ComponentActivity) {
        val s = _ui.value
        val r = s.round ?: return
        val w = s.wallet ?: return
        val calls = s.draft.filterNotNull()
        if (calls.size != 3 || s.seal is SealStep.Building || s.seal is SealStep.InWallet || s.seal is SealStep.InWalletAgain || s.seal is SealStep.Confirming) return
        val network = s.network
        host.lifecycleScope.launch {
            try {
                _ui.update { it.copy(seal = SealStep.InWallet) }
                val client = wallet.of(network)
                suspend fun signInWallet() = client.transact(host) { auth ->
                    val address = auth.accounts.first().address
                    if (address != w) throw IllegalStateException("The wallet signed in with a different account. Disconnect and connect again.")
                    // Built inside the wallet session: a Solana blockhash lasts under a minute, so fetch it as late as possible.
                    val built = api.buildSeal(r.id, w, network, calls)
                    signAndSendTransactions(listOf(built.transaction), null).single()
                }
                sealing = true
                WalletSessionService.start(host)
                val signer = try {
                    try {
                        signInWallet()
                    } catch (e: SeekerConnectException) {
                        // The wallet stayed open past the blockhash's life, so the network refused the
                        // transaction and nothing was sealed. Build a fresh one and ask the wallet once more.
                        if (!notSubmitted(e)) throw e
                        Log.w("Hunch", "seal expired in the wallet, asking again", e)
                        _ui.update { it.copy(seal = SealStep.InWalletAgain) }
                        // Let the first wallet screen close and Hunch come back to the front before asking again.
                        host.withResumed { }
                        delay(600)
                        signInWallet()
                    }
                } finally {
                    sealing = false
                    WalletSessionService.stop(host)
                }
                val signature = Base58.encodeToString(signer)
                _ui.update { it.copy(seal = SealStep.Confirming(signature)) }
                val seal = confirm(r.id, w, network, calls, signature)
                _ui.update { it.copy(seal = SealStep.Done(seal), round = it.round?.copy(mine = seal)) }
                prefs.pendingResults = prefs.pendingResults + r.id
                Reminders.scheduleResult(getApplication<Application>(), r.id, r.resolveAt)
                runCatching { api.round(r.id, w) }.onSuccess { fresh -> _ui.update { if (it.round?.id == r.id) it.copy(round = fresh) else it } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Hunch", "seal failed", e)
                val mainnetHint = network == Wallet.DEVNET && (
                    (e is SeekerConnectException && (e.code == Code.WALLET_ERROR || e.code == Code.AUTHORIZATION_DECLINED)) ||
                        (e is ApiException && (e.code == "sponsor-limit" || e.code == "sponsor-budget" || e.code == "no-sponsor"))
                    )
                _ui.update { it.copy(seal = SealStep.Failed(friendly(e), mainnetHint)) }
            }
        }
    }

    private suspend fun confirm(roundId: String, wallet: String, network: String, calls: List<Call>, signature: String): Seal {
        repeat(30) {
            try {
                api.confirmSeal(roundId, wallet, network, calls, signature)?.let { return it }
            } catch (e: ApiException) {
                throw e
            } catch (e: IOException) {
                // The network can drop for a moment as the app comes back from the wallet: keep polling.
            }
            delay(2_000)
        }
        throw IOException("The transaction was sent but is not confirmed yet. Check the explorer: $signature")
    }

    fun resetSealError() = _ui.update { if (it.seal is SealStep.Failed) it.copy(seal = SealStep.Idle) else it }

    companion object {
        fun friendly(e: Throwable): String = when (e) {
            is ApiException -> when (e.code) {
                "closed" -> "This round has closed. Calls are taken only in its 3-minute window."
                "not-open" -> "This round has not opened yet."
                "already-sealed" -> "You already sealed this round."
                "practice-limit" -> "That is all the practice rounds for today. The daily round still counts."
                "sponsor-limit", "sponsor-budget" -> "Free devnet seals are used up for today. You can seal on mainnet instead (your wallet pays the fee)."
                "no-sponsor" -> "Free devnet seals are not available right now. You can seal on mainnet instead."
                "late" -> "The seal landed after the window closed, so it does not count."
                "not-signed-by-wallet", "memo-mismatch", "failed" -> "That transaction does not match your calls, so it was not counted."
                "needs-analyst" -> "Wallet PnL is not available on this server."
                else -> e.message ?: "Request failed"
            }
            is SeekerConnectException -> if (notSubmitted(e)) {
                "The wallet signed but the network did not take the transaction: it expired while the wallet was open. A Solana transaction is valid for under a minute, so tap Try again and approve right away."
            } else if (timedOut(e)) {
                "The wallet took too long to answer, so nothing was sealed. Tap Try again and approve in the wallet."
            } else when (e.code) {
                Code.NO_WALLET_FOUND -> "No Solana wallet found. Install a wallet that supports Mobile Wallet Adapter."
                Code.ASSOCIATION_FAILED -> "The wallet did not answer. Try again."
                Code.AUTHORIZATION_DECLINED -> "The wallet declined the connection."
                Code.REQUEST_DECLINED -> "The transaction was declined in the wallet."
                Code.SESSION_CLOSED, Code.CANCELLED -> "The wallet closed before it finished."
                Code.WALLET_ERROR -> "The wallet reported an error: ${e.message}"
            }
            is IllegalStateException -> e.message ?: "Something went wrong"
            is IOException -> e.message?.takeIf { it.startsWith("The transaction") } ?: "Cannot reach the Hunch server. Check your connection."
            else -> e.message ?: "Something went wrong"
        }

        /** The wallet adapter stopped waiting for the wallet's answer (it allows about a minute and a half). */
        private fun timedOut(e: Throwable): Boolean =
            generateSequence(e) { it.cause }.take(8).any { it is java.util.concurrent.TimeoutException }

        /** Mobile Wallet Adapter error -4: the wallet signed but could not submit (most often an expired blockhash). */
        private fun notSubmitted(e: Throwable): Boolean =
            generateSequence(e) { it.cause }.take(8).any { c ->
                c.message?.contains("not submitted", ignoreCase = true) == true || c.javaClass.simpleName.contains("NotSubmitted")
            }
    }
}
