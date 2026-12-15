package com.osorio.freemanga

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Local import of images the caller owns or is authorized to store.
 * Does not retrieve network images or bypass any platform restriction.
 */
class OfflinePageStore(private val root:File) {
    data class Saved(val file:File,val sha256:String,val reused:Boolean)
    @Synchronized fun save(workId:String, chapterId:String, page:Int, input:InputStream):Saved {
        require(page>=0)
        val dir=File(File(root,key(workId)),key(chapterId))
        check(dir.isDirectory||dir.mkdirs())
        val temp=File.createTempFile("page-", ".part",dir)
        try {
            val digest=MessageDigest.getInstance("SHA-256")
            val header=ByteArray(12)
            var count=0
            input.use { source -> temp.outputStream().use { out ->
                val buffer=ByteArray(65536)
                while(true){
                    val n=source.read(buffer)
                    if(n<0)break
                    if(n==0)continue
                    val copy=minOf(n,maxOf(0,header.size-count))
                    if(copy>0)buffer.copyInto(header,count,0,copy)
                    count+=n
                    require(count<=32*1024*1024){"Image too large"}
                    digest.update(buffer,0,n);out.write(buffer,0,n)
                }
            } }
            require(count>=12){"Invalid image"}
            val ext=when {
                header[0]==0xff.toByte()&&header[1]==0xd8.toByte()&&header[2]==0xff.toByte()->"jpg"
                header.sliceArray(0..7).contentEquals(byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a))->"png"
                String(header,0,4,Charsets.US_ASCII)=="RIFF"&&String(header,8,4,Charsets.US_ASCII)=="WEBP"->"webp"
                else -> throw IllegalArgumentException("Unsupported image format")
            }
            val sha=digest.digest().joinToString(""){"%02x".format(it)}
            val target=File(dir,"${page.toString().padStart(5,'0')}-$sha.$ext")
            if(target.isFile && hashFile(target)==sha)return Saved(target,sha,true)
            if(target.exists())check(target.delete())
            check(temp.renameTo(target)){"Could not commit image"}
            return Saved(target,sha,false)
        }finally{temp.delete()}
    }
    private fun key(value:String)=MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString(""){"%02x".format(it)}
    private fun hashFile(file:File):String {
        val digest=MessageDigest.getInstance("SHA-256")
        file.inputStream().use{input->val buffer=ByteArray(65536);while(true){val n=input.read(buffer);if(n<0)break;digest.update(buffer,0,n)}}
        return digest.digest().joinToString(""){"%02x".format(it)}
    }
}
