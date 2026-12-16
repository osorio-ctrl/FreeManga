package com.osorio.freemanga

/** One ordered sequence for screen swipes; the menu bubble jumps between menu groups. */
internal object NavigationPages {
    val starts=listOf(0,3,5)
    val labels=listOf(listOf("Feed","Mangas","Noticias"),listOf("Favoritos","Historial"),listOf("Perfil","Grupos","Ajustes"))
    const val count=8
    fun menu(page:Int)=when(page.coerceIn(0,count-1)){in 0..2->0;in 3..4->1;else->2}
    fun nextMenu(page:Int,delta:Int)=starts[(menu(page)+delta).coerceIn(0,starts.lastIndex)]
}

/** Back follows visited destinations rather than numerical page order. */
internal object NavigationHistory {
    fun visit(history:List<Int>,from:Int,to:Int):List<Int> =
        if(from==to)history else (history+from).takeLast(100)
    fun back(history:List<Int>,current:Int):Pair<Int,List<Int>> {
        val remaining=history.dropLastWhile{it==current}
        return if(remaining.isEmpty()) 0 to emptyList()
            else remaining.last() to remaining.dropLast(1)
    }
}
