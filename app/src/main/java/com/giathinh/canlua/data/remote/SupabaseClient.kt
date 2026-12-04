package com.giathinh.canlua.data.remote

import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight Supabase REST API client using OkHttp + Gson.
 *
 * Supabase REST API: https://{ref}.supabase.co/rest/v1/{table}
 * Auth: apikey header (anon key for reads, service_role for writes).
 *
 * No extra dependencies — reuses the existing OkHttpClient singleton.
 */
@Singleton
class SupabaseClient @Inject constructor(
    private val client: OkHttpClient,
    private val gson: Gson
) {
    companion object {
        private const val TAG = "SupabaseClient"
    }

    /**
     * GET rows from a table with optional query params.
     * Returns parsed list — throws [SupabaseException] on HTTP error.
     */
    fun <T> getList(
        baseUrl: String,
        anonKey: String,
        table: String,
        params: Map<String, String> = emptyMap(),
        type: java.lang.reflect.Type
    ): List<T> {
        val parsedUrl = "${baseUrl.trimEnd('/')}/rest/v1/$table".toHttpUrlOrNull()
            ?: throw SupabaseException(400, "Invalid Supabase URL")
        val urlBuilder = parsedUrl.newBuilder()
        params.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }

        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("apikey", anonKey)
            .header("Authorization", "Bearer $anonKey")
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) {
                Log.w(TAG, "GET $table failed ${response.code}: ${body.take(200)}")
                throw SupabaseException(response.code, body.take(200))
            }
            return try {
                gson.fromJson(body, type) ?: emptyList()
            } catch (e: JsonSyntaxException) {
                Log.e(TAG, "JSON parse error for $table: ${e.message}")
                emptyList()
            }
        }
    }
}

class SupabaseException(val code: Int, val errorBody: String) :
    RuntimeException("Supabase $code: $errorBody")
