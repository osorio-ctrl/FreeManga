package com.osorio.freemanga

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Device-local credential, encrypted with Android Keystore. Never included in the APK or repository. */
class UpdateCredential(context:Context){
    private val prefs=context.getSharedPreferences("update-auth",0)
    private val alias="freemanga-update-v1"
    private fun key():SecretKey{
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (store.getKey(alias,null) as? SecretKey)?.let{return it}
        val generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }
    fun set(token:String):Boolean=runCatching{
        val t=token.trim()
        if(t.isEmpty()){prefs.edit().clear().apply();return@runCatching true}
        require(t.startsWith("github_pat_")&&t.length in 30..300)
        val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key())
        val encoded=Base64.encodeToString(c.doFinal(t.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)
        prefs.edit().putString("iv",Base64.encodeToString(c.iv,Base64.NO_WRAP)).putString("data",encoded).apply()
        true
    }.getOrDefault(false)
    fun get():String?=runCatching{
        val data=prefs.getString("data",null)?:return@runCatching null
        val iv=Base64.decode(prefs.getString("iv",""),Base64.NO_WRAP)
        val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,iv))
        String(c.doFinal(Base64.decode(data,Base64.NO_WRAP)),Charsets.UTF_8)
    }.getOrNull()
}
