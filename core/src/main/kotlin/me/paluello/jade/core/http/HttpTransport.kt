package me.paluello.jade.core.http

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers.Companion.toHeaders
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One HTTP call, as the clients build it. */
data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val timeoutSeconds: Long = 15,
)

data class HttpResponse(val status: Int, val body: ByteArray, val headers: Map<String, String> = emptyMap()) {
    val text: String get() = body.decodeToString()
}

/** The network went wrong before an answer arrived. */
open class TransportException(message: String, cause: Throwable? = null) : IOException(message, cause)
class TransportTimeout(cause: Throwable? = null) : TransportException("timed out", cause)

/** The one seam between the clients and the network, so tests can script answers. */
fun interface HttpTransport {
    suspend fun send(request: HttpRequest): HttpResponse
}

class OkHttpTransport(private val client: OkHttpClient = sharedClient) : HttpTransport {
    override suspend fun send(request: HttpRequest): HttpResponse {
        val body = request.body?.toRequestBody((request.headers["Content-Type"] ?: "application/json").toMediaType())
        val call = client.newBuilder()
            .callTimeout(request.timeoutSeconds, TimeUnit.SECONDS)
            .build()
            .newCall(
                Request.Builder()
                    .url(request.url)
                    .headers(request.headers.toHeaders())
                    .method(request.method, body ?: if (request.method == "POST") ByteArray(0).toRequestBody() else null)
                    .build()
            )
        return call.await()
    }

    companion object {
        val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()
        }
    }
}

private suspend fun Call.await(): HttpResponse = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isCancelled) return
            val error = if (e is SocketTimeoutException || (e is InterruptedIOException && e.message == "timeout")) {
                TransportTimeout(e)
            } else {
                TransportException(e.message ?: "network error", e)
            }
            continuation.resumeWithException(error)
        }

        override fun onResponse(call: Call, response: Response) {
            val result = try {
                response.use { HttpResponse(it.code, it.body?.bytes() ?: ByteArray(0), it.headers.toMap()) }
            } catch (e: IOException) {
                continuation.resumeWithException(TransportException(e.message ?: "network error", e))
                return
            }
            continuation.resume(result)
        }
    })
}
