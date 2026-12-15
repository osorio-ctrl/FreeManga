package com.osorio.freemanga

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

/** Independent bridge following FreeSong's HTTP adapter pattern; media services only. */
class NewPipeBridge(private val client: OkHttpClient) : Downloader() {
    override fun execute(request: Request): Response {
        val builder = okhttp3.Request.Builder().url(request.url()).method(request.httpMethod(), request.dataToSend()?.toRequestBody())
        request.headers().forEach { (key, values) -> values.forEach { builder.addHeader(key, it) } }
        return client.newCall(builder.build()).execute().use { r ->
            if (r.code == 429) throw ReCaptchaException("Rate limited", request.url())
            Response(r.code, r.message, r.headers.toMultimap(), r.body?.string().orEmpty(), r.request.url.toString())
        }
    }
    companion object {
        @Synchronized fun install(client: OkHttpClient) { NewPipe.init(NewPipeBridge(client)) }
    }
}
