package com.osorio.freemanga

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Individual decorative illustrations from the user-approved concept, never a screenshot of UI. */
private object CozyAtlas {
    private var atlas: Bitmap? = null
    private val pieces = mutableMapOf<Int,Bitmap>()
    @Synchronized fun get(context:android.content.Context,id:Int):Bitmap? {
        val rect=when(id){
            8->intArrayOf(0,0,160,98)
            9->intArrayOf(0,98,116,94)
            11->intArrayOf(0,192,160,85)
            12->intArrayOf(0,277,160,65)
            13->intArrayOf(0,342,160,72)
            10->intArrayOf(0,414,160,65)
            else->return null
        }
        return pieces.getOrPut(id){
            val b=atlas?:context.assets.open("cozy_reference.webp").use{BitmapFactory.decodeStream(it)}?.also{atlas=it}
                ?:return null
            Bitmap.createBitmap(b,rect[0],rect[1],rect[2],rect[3])
        }
    }
}
@Composable internal fun CozyArt(id:Int,modifier:Modifier=Modifier) {
    val context=LocalContext.current
    val picture=remember(id,context){runCatching{CozyAtlas.get(context,id)?.asImageBitmap()}.getOrNull()}
    if(picture!=null)Image(picture,contentDescription=null,modifier=modifier.clip(RoundedCornerShape(18.dp)),contentScale=if(id==9)ContentScale.Fit else ContentScale.Crop)
    else Box(modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xFFDDE8C8)),contentAlignment=Alignment.Center){
        Icon(Icons.Outlined.MenuBook,null,tint=Color(0xFF39754F))
    }
}
