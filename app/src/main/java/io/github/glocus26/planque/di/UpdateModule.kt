package io.github.glocus26.planque.di

import android.content.Context
import android.os.SystemClock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.glocus26.planque.BuildConfig
import io.github.glocus26.planque.data.update.ApkInstaller
import io.github.glocus26.planque.data.update.GithubReleases
import io.github.glocus26.planque.domain.Updates
import javax.inject.Singleton
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object UpdateModule {

    @Provides
    @Singleton
    fun updates(@ApplicationContext context: Context): Updates {
        val client = OkHttpClient()
        return Updates(
            source = GithubReleases(client),
            installer = ApkInstaller(context, client),
            currentVersion = BuildConfig.VERSION_NAME,
            // Une version de développement n'a pas la signature des versions publiées.
            enabled = !BuildConfig.DEBUG,
            elapsed = SystemClock::elapsedRealtime,
        )
    }
}
