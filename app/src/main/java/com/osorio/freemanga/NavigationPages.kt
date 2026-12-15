package com.osorio.freemanga

/** One ordered sequence for screen swipes; bottom navigation jumps between menu groups. */
internal object NavigationPages {
    val starts=listOf(0,3,5)
    val labels=listOf(listOf("Feed","Mangas","Noticias"),listOf("Favoritos","Historial"),listOf("Perfil","Grupos"))
    const val count=7
    fun menu(page:Int)=when(page.coerceIn(0,count-1)){in 0..2->0;in 3..4->1;else->2}
    fun nextMenu(page:Int,delta:Int)=starts[(menu(page)+delta).coerceIn(0,starts.lastIndex)]
}
