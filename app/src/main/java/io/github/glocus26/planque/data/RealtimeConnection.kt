package io.github.glocus26.planque.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Connexion temps réel partagée, ouverte au premier usage et fermée au dernier.
 *
 * supabase-kt 3.9.0 ne se reconnecte plus jamais si un canal s'abonne pendant une reconnexion : son
 * drapeau « en cours » reste levé. D'où un client neuf à chaque ouverture, une seule demande de
 * connexion par client, et des abonnements qui attendent qu'elle soit établie.
 */
class RealtimeConnection(
    private val tokens: Flow<String?>,
    private val createClient: () -> SupabaseClient,
) {
    private val access = Mutex()
    private var client: SupabaseClient? = null
    private var users = 0

    suspend fun use(action: suspend CoroutineScope.(SupabaseClient) -> Unit) {
        var opener = false
        val current = access.withLock {
            users++
            client ?: createClient().also {
                client = it
                opener = true
            }
        }
        try {
            coroutineScope {
                // Le serveur coupe les canaux dont le jeton a expiré, au bout d'une heure.
                launch { tokens.filterNotNull().collect { current.realtime.setAuth(it) } }
                if (opener) current.realtime.connect()
                current.realtime.status.first { it == Realtime.Status.CONNECTED }
                action(current)
            }
        } finally {
            withContext(NonCancellable) {
                access.withLock {
                    if (--users == 0) {
                        client = null
                        current.close()
                    }
                }
            }
        }
    }
}
