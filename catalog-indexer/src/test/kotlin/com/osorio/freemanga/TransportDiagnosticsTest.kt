package com.osorio.freemanga

import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class TransportDiagnosticsTest {
    private fun client(reply:(Request)->Triple<Int,Map<String,String>,String>)=OkHttpClient.Builder().addInterceptor{chain->
        val req=chain.request()
        val (code,headers,body)=reply(req)
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
            .apply{headers.forEach{(k,v)->header(k,v)}}.body(body.toResponseBody()).build()
    }.build()
    @Test fun followsSameHostRedirect()=runBlocking{
        val c=client{r->if(r.url.encodedPath=="/old")Triple(302,mapOf("Location" to "/new"),"") else Triple(200,emptyMap(),"ok")}
        val result=fetchPublic(c,"https://example.org/old","text/html",sameHostRedirects=true)
        assertEquals(Status.OK,result.status)
        assertEquals("https://example.org/new",result.finalUrl)
    }
    @Test fun stopsAtCloudflareChallengeEvenWith200()=runBlocking{
        var calls=0
        val c=client{calls++;Triple(200,mapOf("cf-mitigated" to "challenge"),"<html>challenge</html>")}
        val result=fetchPublic(c,"https://example.org/","text/html",sameHostRedirects=true)
        assertEquals(Status.BLOCKED,result.status)
        assertEquals(1,calls)
    }
    @Test fun rejectsExternalRedirectAnd403()=runBlocking{
        var calls=0
        val c=client{calls++;Triple(302,mapOf("Location" to "https://other.example.org/"),"")}
        assertEquals(Status.ERROR,fetchPublic(c,"https://example.org/","text/html",sameHostRedirects=true).status)
        assertEquals(1,calls)
        val d=client{Triple(403,mapOf("server" to "cloudflare"),"Forbidden")}
        assertEquals(Status.BLOCKED,fetchPublic(d,"https://example.org/","text/html").status)
    }
    @Test fun distinguishesDnsFailure()=runBlocking{
        val c=OkHttpClient.Builder().addInterceptor{throw java.net.UnknownHostException("fixture")}.build()
        assertEquals("DNS resolution failed",fetchPublic(c,"https://example.org/","text/html").reason)
    }
    @Test fun probePublicHomepagesOnly()=runBlocking{
        if(System.getenv("FREEMANGA_LIVE_PROBE")!="1")return@runBlocking
        val c=OkHttpClient.Builder().callTimeout(15,java.util.concurrent.TimeUnit.SECONDS).build()
        for(source in Sources.all.filter{it.name in setOf("LectorTMO","ZonaTMO")}){
            val result=fetchPublic(c,source.root,"text/html",sameHostRedirects=true)
            println("${source.name}: ${result.status} ${result.reason.orEmpty()}")
        }
        // This is an informational connectivity probe, not a chapter completeness test.
    }
}
