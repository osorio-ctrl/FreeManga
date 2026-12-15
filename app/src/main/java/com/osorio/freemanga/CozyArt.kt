package com.osorio.freemanga

import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

@Composable internal fun CozyArt(id: Int, modifier: Modifier = Modifier) {
    val image = when (id) {
        8 -> R.drawable.cozy_home
        9 -> R.drawable.cozy_profile
        10 -> R.drawable.cozy_shelf
        11 -> R.drawable.cozy_club
        12 -> R.drawable.cozy_camp
        13 -> R.drawable.cozy_news
        else -> R.drawable.cozy_shelf
    }
    Image(
        painterResource(image), contentDescription = null,
        modifier = modifier.clip(RoundedCornerShape(18.dp)),
        contentScale = if (id == 9) ContentScale.Fit else ContentScale.Crop
    )
}
