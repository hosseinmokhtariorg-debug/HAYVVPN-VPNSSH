package com.hayv.vpn.data.remote

import com.hayv.vpn.data.security.DiagnosticLogStore
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.ConnectionSpec
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

object ApiClientFactory {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val okHttpClient: OkHttpClient by lazy {
        val logger = HttpLoggingInterceptor { message ->
            DiagnosticLogStore.info("HTTP", message)
        }.apply {
            level = HttpLoggingInterceptor.Level.BASIC
            redactHeader("Authorization")
            redactHeader("X-App-Enrollment-Key")
            redactHeader("Cookie")
        }

        OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(logger)
            .build()
    }

    fun isValidHttpsUrl(rawUrl: String): Boolean {
        val normalized = rawUrl.trim()
        if (!normalized.startsWith("https://", ignoreCase = true)) return false
        val parsed = normalized.toHttpUrlOrNull() ?: return false
        return parsed.isHttps && parsed.host.isNotBlank()
    }

    fun create(baseUrl: String): HayvApiService? {
        if (!isValidHttpsUrl(baseUrl)) return null
        val sanitizedBase = baseUrl.trim().trimEnd('/') + "/"
        return Retrofit.Builder()
            .baseUrl(sanitizedBase)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(HayvApiService::class.java)
    }
}
