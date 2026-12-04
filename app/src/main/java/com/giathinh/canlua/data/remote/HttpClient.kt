package com.giathinh.canlua.data.remote

import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight HTTP client dùng OkHttp + Gson (đã có sẵn trong build.gradle).
 * Tránh thêm Retrofit để bundle không phình.
 */
@Singleton
class HttpClient @Inject constructor(
    @PublishedApi internal val client: OkHttpClient
) {
    @PublishedApi
    internal val gson = Gson()

    /** GET request → parse JSON về [T]. Throws nếu HTTP non-2xx hoặc parse fail. */
    inline fun <reified T> get(url: String, headers: Map<String, String> = emptyMap()): T {
        val request = Request.Builder().url(url).apply {
            headers.forEach { (k, v) -> addHeader(k, v) }
        }.get().build()
        return executeAndParse(request)
    }

    /** POST JSON body → parse response. Hỗ trợ tự follow redirect cho Google Apps Script. */
    inline fun <reified T> postJson(
        url: String,
        body: Any,
        headers: Map<String, String> = emptyMap()
    ): T = postJson(url = url, body = body, responseClass = T::class.java, headers = headers)

    fun <T> postJson(
        url: String,
        body: Any,
        responseClass: Class<T>,
        headers: Map<String, String> = emptyMap()
    ): T {
        val json = gson.toJson(body)
        val reqBody = json.toRequestBody("application/json".toMediaType())

        val noRedirectClient = client.newBuilder().followRedirects(false).build()
        val initialRequest = Request.Builder().url(url).apply {
            headers.forEach { (k, v) -> addHeader(k, v) }
        }.post(reqBody).build()

        val initialResponse = noRedirectClient.newCall(initialRequest).execute()
        val finalResponse = followRedirectIfNeeded(initialResponse, initialRequest, reqBody, headers)

        finalResponse.use { resp ->
            val raw = resp.body.string()
            if (!resp.isSuccessful) {
                throw HttpException(resp.code, raw.take(500))
            }
            return try {
                gson.fromJson(raw, responseClass)
            } catch (e: JsonSyntaxException) {
                throw HttpException(resp.code, "JSON parse error: ${e.message}")
            }
        }
    }

    @PublishedApi
    internal fun followRedirectIfNeeded(
        response: Response,
        originalRequest: Request,
        reqBody: RequestBody,
        headers: Map<String, String>
    ): Response {
        if (response.code !in REDIRECT_CODES) return response
        val location = response.header("Location") ?: return response
        val resolvedUrl = originalRequest.url.resolve(location) ?: return response
        val redirectCode = response.code
        response.close()

        val sameOrigin = resolvedUrl.scheme == originalRequest.url.scheme &&
            resolvedUrl.host.equals(originalRequest.url.host, ignoreCase = true) &&
            resolvedUrl.port == originalRequest.url.port
        val redirectBuilder = Request.Builder().url(resolvedUrl).apply {
            headers.forEach { (k, v) ->
                if (sameOrigin || k.lowercase() !in SENSITIVE_HEADERS) {
                    addHeader(k, v)
                }
            }
        }
        val redirectedRequest = if (redirectCode == 307 || redirectCode == 308) {
            redirectBuilder.post(reqBody).build()
        } else {
            redirectBuilder.get().build()
        }
        return client.newCall(redirectedRequest).execute()
    }

    companion object {
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val SENSITIVE_HEADERS = setOf("authorization", "cookie", "proxy-authorization")
    }

    @PublishedApi
    internal inline fun <reified T> executeAndParse(request: Request): T {
        client.newCall(request).execute().use { response ->
            val raw = response.body.string()
            if (!response.isSuccessful) {
                throw HttpException(response.code, raw.take(500))
            }
            return try {
                gson.fromJson(raw, T::class.java)
            } catch (e: JsonSyntaxException) {
                throw HttpException(response.code, "JSON parse error: ${e.message}")
            }
        }
    }
}

class HttpException(val code: Int, val errorBody: String) :
    RuntimeException("HTTP $code: $errorBody")
