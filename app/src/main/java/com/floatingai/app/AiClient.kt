package com.floatingai.app

import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Klien ke backend Flask lokal di Termux. API key Groq TIDAK ada di sini. */
object AiClient {

    private const val ENDPOINT = "http://127.0.0.1:5000/ask"

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(70, TimeUnit.SECONDS)
        .build()

    /** onResult dipanggil dari thread OkHttp, bukan main thread. */
    fun ask(message: String, mode: String, onResult: (Result<String>) -> Unit) {
        val json = JSONObject().put("message", message).put("mode", mode).toString()
        val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url(ENDPOINT).post(body).build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                onResult(
                    Result.failure(
                        Exception(
                            "Backend tidak terjangkau. Pastikan Flask jalan di Termux " +
                                "(bash backend/run.sh). Detail: ${e.message}"
                        )
                    )
                )
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    val text = res.body?.string().orEmpty()
                    try {
                        val obj = JSONObject(text)
                        if (res.isSuccessful && obj.has("reply")) {
                            onResult(Result.success(obj.getString("reply")))
                        } else {
                            onResult(
                                Result.failure(
                                    Exception(obj.optString("error", "Error HTTP ${res.code}"))
                                )
                            )
                        }
                    } catch (e: Exception) {
                        onResult(Result.failure(Exception("Respons backend tidak valid (HTTP ${res.code})")))
                    }
                }
            }
        })
    }
}
