package com.osorio.freemanga

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class AppUpdate(private val context: Context) {
    private val credential=UpdateCredential(context)
    private val lock=Mutex()
    private val client=OkHttpClient.Builder().callTimeout(120,TimeUnit.SECONDS).build()
    private val file=File(context.cacheDir,"updates/FreeManga.apk")
    private val pm=context.packageManager
    private val flag=if(Build.VERSION.SDK_INT>=28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    @Suppress("DEPRECATION") private fun installed()=pm.getPackageInfo(context.packageName,flag)
    @Suppress("DEPRECATION") private fun version(p:PackageInfo)=if(Build.VERSION.SDK_INT>=28)p.longVersionCode else p.versionCode.toLong()
    @Suppress("DEPRECATION") private fun signers(p:PackageInfo)=(if(Build.VERSION.SDK_INT>=28)p.signingInfo?.apkContentsSigners else p.signatures)?.map{it.toCharsString()}?.toSet().orEmpty()
    private fun valid(f:File,expected:Long?=null):Boolean {
        if(!f.isFile)return false
        @Suppress("DEPRECATION") val archive=pm.getPackageArchiveInfo(f.absolutePath,flag) ?: return false
        val current=installed()
        return archive.packageName==context.packageName && version(archive)>version(current) && (expected==null||version(archive)==expected) && signers(current).isNotEmpty() && signers(current)==signers(archive)
    }
    private fun json(url:String):JSONObject=client.newCall(Request.Builder().url(url).header("Accept","application/json").build()).execute().use { r->check(r.isSuccessful);JSONObject(r.peekBody(1_000_000L).string()) }
    suspend fun prepare():File?=lock.withLock { withContext(Dispatchers.IO) {
        try {
            if(valid(file))return@withContext file
            file.delete()
            credential.get()?.let{token->
                val artifact=ArtifactUpdater().fetch(token,version(installed()),file.parentFile!!)
                if(artifact!=null){
                    try{check(valid(artifact.file,artifact.version));check(artifact.file.renameTo(file));return@withContext file}
                    finally{artifact.file.delete()}
                }
                return@withContext null
            }
            val release=json("https://api.github.com/repos/osorio-ctrl/FreeManga/releases/latest")
            if(release.optBoolean("draft")||release.optBoolean("prerelease"))return@withContext null
            val assets=release.getJSONArray("assets")
            fun asset(name:String):String?=(0 until assets.length()).map{assets.getJSONObject(it)}.firstOrNull{it.optString("name")==name}?.optString("browser_download_url")?.takeIf{it.startsWith("https://github.com/osorio-ctrl/FreeManga/releases/download/")}
            val meta=json(asset("update.json") ?: return@withContext null)
            val expected=meta.getLong("versionCode")
            if(expected<=version(installed()))return@withContext null
            val url=asset("FreeManga.apk") ?: return@withContext null
            val sha=meta.getString("sha256").lowercase()
            if(!sha.matches(Regex("[a-f0-9]{64}")))return@withContext null
            file.parentFile?.mkdirs();val tmp=File(file.parentFile,"download.apk")
            try {
                val hash=MessageDigest.getInstance("SHA-256")
                client.newCall(Request.Builder().url(url).build()).execute().use{r->
                    check(r.isSuccessful);val body=r.body ?: error("empty")
                    var total=0L
                    body.byteStream().use{input->tmp.outputStream().use{output->
                        val buffer=ByteArray(65536)
                        while(true){val n=input.read(buffer);if(n<0)break;total+=n;check(total<=150L*1024*1024);hash.update(buffer,0,n);output.write(buffer,0,n)}
                    }}
                }
                check(hash.digest().joinToString(""){"%02x".format(it)}==sha)
                check(valid(tmp,expected));check(tmp.renameTo(file));file
            } finally {tmp.delete()}
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){null}
    } }
    fun install(apk:File):Boolean {
        if(!valid(apk))return false
        if(!pm.canRequestPackageInstalls()){
            context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return false
        }
        val uri=FileProvider.getUriForFile(context,context.packageName+".updates",apk)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }
}
