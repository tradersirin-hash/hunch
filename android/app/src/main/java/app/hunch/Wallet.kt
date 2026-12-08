package app.hunch

import android.app.Application
import com.solanamobile.seekerconnect.DappIdentity
import com.solanamobile.seekerconnect.SeekerConnect
import com.solanamobile.seekerconnect.SeekerConnectConfig
import com.solanamobile.seekerconnect.SeekerConnectPresenter
import com.solanamobile.seekerconnect.android.MwaSeekerLink
import com.solanamobile.seekerconnect.android.SharedPreferencesAuthorizationCache

/**
 * One Seeker Connect client per chain. Devnet is the default: the Hunch proxy pays the fee, so a
 * seal costs the player nothing. Mainnet is opt-in, and the player's wallet pays the fee.
 * Seeker Connect opens the certified Seeker wallet when there is one, and any Mobile Wallet Adapter
 * wallet otherwise.
 */
class Wallet(private val application: Application, private val presenter: SeekerConnectPresenter) {
    private val identity = DappIdentity("Hunch", BuildConfig.HUNCH_IDENTITY_URI.trimEnd('/'), "icon.png")

    private fun client(chain: String, cache: String) = SeekerConnect(
        SeekerConnectConfig(identity = identity, chain = chain),
        MwaSeekerLink(application),
        SharedPreferencesAuthorizationCache(application, cache),
        presenter,
    )

    val devnet = client("solana:devnet", "hunch.auth.devnet")
    val mainnet = client("solana:mainnet", "hunch.auth.mainnet")

    fun of(network: String) = if (network == MAINNET) mainnet else devnet

    companion object {
        const val DEVNET = "devnet"
        const val MAINNET = "mainnet"
    }
}
