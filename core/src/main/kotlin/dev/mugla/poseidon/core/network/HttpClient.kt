package dev.mugla.poseidon.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

object HttpClient {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        coerceInputValues = true
    }

    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val noRedirectClient: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    data class RawResponse(val code: Int, val body: String)

    suspend fun getText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutSeconds: Long = 15
    ): String = withContext(Dispatchers.IO) {
        val client = if (timeoutSeconds == 15L) {
            baseClient
        } else {
            baseClient.newBuilder()
                .connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .build()
        }
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} for $url")
            resp.body?.string() ?: throw IOException("Empty response for $url")
        }
    }

    suspend fun postJsonNoRedirect(
        url: String,
        bodyJson: String,
        headers: Map<String, String> = emptyMap(),
        timeoutSeconds: Long = 90
    ): RawResponse = withContext(Dispatchers.IO) {
        val client = if (timeoutSeconds == 90L) {
            noRedirectClient
        } else {
            noRedirectClient.newBuilder()
                .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .build()
        }
        val body = bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType())
        val reqBuilder = Request.Builder()
            .url(url)
            .post(body)
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            RawResponse(resp.code, resp.body?.string().orEmpty())
        }
    }
}
