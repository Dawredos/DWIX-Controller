package com.dwixlabs.remotecontroller.core.network

import android.content.Context
import com.dwixlabs.remotecontroller.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import okhttp3.Interceptor
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthTokenProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val isFirebaseReady: Boolean
        get() = BuildConfig.FIREBASE_CONFIGURED && FirebaseApp.getApps(context).isNotEmpty()

    suspend fun getIdToken(): String? {
        if (!isFirebaseReady) return null
        val user = FirebaseAuth.getInstance().currentUser ?: return null
        return runCatching { user.getIdToken(false).await().token }.getOrNull()
    }
}

@Singleton
class AuthInterceptor @Inject constructor(
    private val tokenProvider: AuthTokenProvider,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val token = runBlocking { tokenProvider.getIdToken() }
        val builder = original.newBuilder()
            .header("X-Dwix-Protocol", BuildConfig.PROTOCOL_VERSION)
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        return chain.proceed(builder.build())
    }
}
