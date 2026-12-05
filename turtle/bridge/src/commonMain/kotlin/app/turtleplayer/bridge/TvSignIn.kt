package app.turtleplayer.bridge

import com.metrolist.shared.auth.AuthManager
import com.metrolist.shared.auth.hasSupportedYouTubeAuthCookie
import com.metrolist.shared.state.SongLikeState
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Signing a TV in from a phone that is already signed in (the protocol is in TvPairing.kt). This is
 * where it meets upstream: the TV saves what it is sent through upstream's own [AuthManager], which
 * has YouTube confirm the session first, and the phone reads its session from the same place.
 */
object TvSignIn {
    /** The TV's side: a code to show and a listener behind it. */
    fun host(): TvSignInHost = TvSignInHost(::tvPairingAddresses, ::save)

    /** The account this device is signed in with, as its owner would name it; null when signed out. */
    fun account(): String? {
        val auth = AuthManager()
        if (!auth.isLoggedIn) return null
        return listOf(auth.accountName, auth.accountEmail).filter { it.isNotBlank() }.joinToString(" · ")
    }

    /** The phone's side: sends this device's session to the TV behind [link]. Null when this device is signed out. */
    suspend fun send(link: TvPairingLink): TvSendResult? {
        val auth = AuthManager()
        if (!auth.isLoggedIn) return null
        return tvSendSession(link, TvSession(auth.innerTubeCookie, auth.visitorData, auth.dataSyncId, auth.authUser))
    }

    /** Saves [session] as upstream's own sign-in does, once YouTube accepts it. The account's name, or null. */
    private suspend fun save(session: TvSession): String? {
        if (!hasSupportedYouTubeAuthCookie(session.cookie)) return null
        val auth = AuthManager()
        val accepted =
            withTimeoutOrNull(VALIDATE_TIMEOUT_MS) {
                auth.validateAndSaveCredentials(session.cookie, session.visitorData, session.dataSyncId, session.authUser)
            } == true
        if (!accepted) return null
        // Upstream's sign-in screen does the same once it has saved.
        SongLikeState.refreshLikesFromRemoteAsync()
        return auth.accountName.ifBlank { auth.accountEmail }
    }

    private const val VALIDATE_TIMEOUT_MS = 20_000L
}
