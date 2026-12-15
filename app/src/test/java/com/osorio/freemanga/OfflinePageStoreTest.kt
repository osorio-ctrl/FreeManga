package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Base64
class OfflinePageStoreTest {
    @Test fun duplicatePageAndContentHash(){
        val root=kotlin.io.path.createTempDirectory().toFile()
        try {
            val data=Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jR1sAAAAASUVORK5CYII=")
            val store=OfflinePageStore(root)
            val first=store.save("work","chapter",0,data.inputStream())
            val again=store.save("work","chapter",0,data.inputStream())
            assertFalse(first.reused);assertTrue(again.reused)
            assertEquals(first.sha256,again.sha256)
            assertArrayEquals(data,again.file.readBytes())
        }finally{root.deleteRecursively()}
    }
    @Test fun rejectsNonImages(){
        val root=kotlin.io.path.createTempDirectory().toFile()
        try {
            val data="this is not an image".toByteArray()
            assertThrows(IllegalArgumentException::class.java){OfflinePageStore(root).save("w","c",1,data.inputStream())}
            assertFalse(root.walkTopDown().any{it.isFile})
        }finally{root.deleteRecursively()}
    }
}
