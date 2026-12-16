package io.github.glocus26.planque.di

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.glocus26.planque.data.AndroidCurrentLocation
import io.github.glocus26.planque.data.NetworkStatus
import io.github.glocus26.planque.data.map.OpenFreeMapServer
import io.github.glocus26.planque.data.map.StoredOfflineMaps
import io.github.glocus26.planque.data.map.StoredTiles
import io.github.glocus26.planque.data.map.StreetPlaces
import io.github.glocus26.planque.data.map.TileStore
import io.github.glocus26.planque.domain.CurrentLocation
import io.github.glocus26.planque.domain.ItemPlaces
import io.github.glocus26.planque.domain.OfflineMaps
import io.github.glocus26.planque.ui.map.MapEngine
import java.io.File
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
abstract class MapModule {

    @Binds
    abstract fun currentLocation(impl: AndroidCurrentLocation): CurrentLocation

    companion object {
        @Provides
        @Singleton
        fun tileStore(@ApplicationContext context: Context) = TileStore(File(context.filesDir, "map"))

        @Provides
        @Singleton
        fun offlineMaps(store: TileStore, networkStatus: NetworkStatus): OfflineMaps =
            StoredOfflineMaps(store, OpenFreeMapServer(OkHttpClient()), networkStatus, Dispatchers.IO)

        @Provides
        fun itemPlaces(store: TileStore): ItemPlaces = StreetPlaces(store, Dispatchers.IO)

        @Provides
        @Singleton
        fun mapEngine(@ApplicationContext context: Context, store: TileStore) =
            MapEngine(context, OkHttpClient.Builder().addInterceptor(StoredTiles(store)).build())
    }
}
