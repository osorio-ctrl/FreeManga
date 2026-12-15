package com.osorio.freemanga

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** Downloads the latest successful main artifact using an owner-provided Actions:read token.
 * The token is sent only to api.github.com. No automatic public release is created.
 */
class ArtifactUpdater{
    private val api="https://api.github.com/repos/osorio-ctrl/FreeManga"
    private val client=OkHttpClient.Builder().callTimeout(120,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private fun request(url:String,token:String)=Request.Builder().url(url).header("Authorization","Bearer "+token)
        .header("Accept","application/vnd.github+json").header("X-GitHub-Api-Version","2022-11-28").build()
    private fun json(url:String,token:String)=client.newCall(request(url,token)).execute().use{r->
        check(r.isSuccessful){"GitHub HTTP "+r.code};JSONObject(r.peekBody(2_000_000L).string())
    }
    data class Prepared(val file:File,val version:Long)
    fun fetch(token:String,current:Long,dir:File):Prepared?{
        val runs=json("$api/actions/workflows/android.yml/runs?branch=main&status=success&per_page=5",token).getJSONArray("workflow_runs")
        for(i in 0 until runs.length()){
            val run=runs.getJSONObject(i);val version=run.getLong("run_number")
            if(version<=current||run.optString("head_branch")!="main"||run.optString("conclusion")!="success")continue
            val runId=run.getLong("id")
            val artifacts=json("$api/actions/runs/$runId/artifacts?name=FreeManga-signed&per_page=20",token).getJSONArray("artifacts")
            val item=(0 until artifacts.length()).map{artifacts.getJSONObject(it)}.firstOrNull{
                it.optString("name")=="FreeManga-signed"&&!it.optBoolean("expired")&&it.optLong("size_in_bytes") in 1..157286400
            }?:continue
            val redirect=client.newCall(request("$api/actions/artifacts/"+item.getLong("id")+"/zip",token)).execute().use{r->
                check(r.code in 300..399);r.header("Location")?:error("Missing artifact URL")
            }
            val url=redirect.toHttpUrlOrNull()?:error("Invalid artifact URL")
            check(url.isHttps&&url.port==443&&url.username.isEmpty()&&url.password.isEmpty()&&
                (url.host.endsWith(".blob.core.windows.net")||url.host.endsWith(".githubusercontent.com")||url.host.endsWith(".actions.githubusercontent.com")))
            dir.mkdirs()
            val tmp=File(dir,"artifact-download.apk")
            var manifest:JSONObject?=null
            var apkSeen=false
            try{
                client.newCall(Request.Builder().url(url).build()).execute().use{r->
                    check(r.isSuccessful);val body=r.body?:error("Empty artifact")
                    ZipInputStream(body.byteStream()).use{zip->
                        var entries=0
                        while(true){
                            val entry=zip.nextEntry?:break
                            check(++entries<=10)
                            if(entry.isDirectory){zip.closeEntry();continue}
                            when(entry.name){
                                "FreeManga.apk"->{
                                    check(!apkSeen);apkSeen=true
                                    tmp.outputStream().use{out->
                                        val b=ByteArray(65536);var count=0L
                                        while(true){val n=zip.read(b);if(n<0)break;count+=n;check(count<=150L*1024*1024);out.write(b,0,n)}
                                    }
                                }
                                "update.json"->{
                                    check(manifest==null)
                                    val b=ByteArray(4096);val out=java.io.ByteArrayOutputStream()
                                    while(true){val n=zip.read(b);if(n<0)break;check(out.size()+n<=16384);out.write(b,0,n)}
                                    manifest=JSONObject(out.toString("UTF-8"))
                                }
                                else->error("Unexpected artifact entry")
                            }
                            zip.closeEntry()
                        }
                    }
                }
                val meta=manifest?:error("Missing manifest")
                check(apkSeen&&meta.getLong("versionCode")==version)
                val digest=MessageDigest.getInstance("SHA-256")
                tmp.inputStream().use{input->val b=ByteArray(65536);while(true){val n=input.read(b);if(n<0)break;digest.update(b,0,n)}}
                check(digest.digest().joinToString(""){"%02x".format(it)}==meta.getString("sha256").lowercase())
                return Prepared(tmp,version)
            }catch(e:Exception){tmp.delete();throw e}
        }
        return null
    }
}
