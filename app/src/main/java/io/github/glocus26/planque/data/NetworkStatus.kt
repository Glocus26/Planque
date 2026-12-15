package io.github.glocus26.planque.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

interface NetworkStatus {
    fun isOnline(): Boolean

    /** Vrai en données mobiles ou sur un partage de connexion. */
    fun isMetered(): Boolean
}

class AndroidNetworkStatus @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : NetworkStatus {

    private val manager get() = context.getSystemService<ConnectivityManager>()

    override fun isOnline(): Boolean {
        val capabilities = manager?.run { getNetworkCapabilities(activeNetwork) } ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    override fun isMetered(): Boolean = manager?.isActiveNetworkMetered ?: true
}
