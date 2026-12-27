package com.yolasistani.nav.data.remote

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/** Ek kütüphane gerektirmeyen, HttpURLConnection tabanlı küçük HTTP istemcisi. */
object HttpClient {

    data class Response(val code: Int, val body: String)

    fun get(url: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = ApiConfig.HTTP_TIMEOUT_MS): Response {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", ApiConfig.USER_AGENT)
            setRequestProperty("Accept", "application/json")
            headers.forEach { (key, value) -> setRequestProperty(key, value) }
        }
        return readResponse(connection)
    }

    fun postJson(
        url: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = ApiConfig.HTTP_TIMEOUT_MS
    ): Response {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", ApiConfig.USER_AGENT)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            headers.forEach { (key, value) -> setRequestProperty(key, value) }
        }
        connection.outputStream.use { out ->
            out.write(jsonBody.toByteArray(StandardCharsets.UTF_8))
            out.flush()
        }
        return readResponse(connection)
    }

    private fun readResponse(connection: HttpURLConnection): Response {
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
            return Response(code, body)
        } catch (e: IOException) {
            throw IOException("Ağ hatası: ${e.message}", e)
        } finally {
            connection.disconnect()
        }
    }
}
