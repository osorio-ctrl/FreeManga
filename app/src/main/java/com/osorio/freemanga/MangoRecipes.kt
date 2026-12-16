package com.osorio.freemanga

import kotlin.math.pow

internal const val PagesPerMango = 12

internal enum class ReadingGoal(val label: String) {
    Pages("Páginas únicas"), Chapters("Capítulos completos"), Days("Días de lectura"),
    Streak("Días seguidos"), Genres("Géneros explorados"), Series("Obras iniciadas");

    fun measure(stats: ReadingStats): Int = when (this) {
        Pages -> stats.uniquePages
        Chapters -> stats.completed
        Days -> stats.days.size
        Streak -> stats.longestStreak
        Genres -> stats.genres.size
        Series -> stats.works.size
    }
}

internal data class MangoRecipe(val id: Int, val title: String, val method: String,
    val goal: ReadingGoal, val baseGoal: Int, val baseCost: Int) {
    fun target(tier: Int) = if (goal == ReadingGoal.Genres) baseGoal + tier - 1
        else kotlin.math.ceil(baseGoal * 1.37.pow(tier - 1)).toInt() + tier - 1
    fun cost(tier: Int) = baseCost + (tier - 1) * (tier + 2) / 4
}

internal object MangoRecipes {
    const val maxTier = 13
    val tiers = listOf("Sin borde", "Marrón", "Verde", "Azul", "Amarillo", "Bronce", "Plata", "Oro",
        "Oro con escarcha", "Diamante", "Diamante con escarcha", "Obsidiana", "Cósmico")

    val all = listOf(
        Triple("Parfait de mango", "Alterna capas de yogur, mango en cubos y granola. Sirve frío.", ReadingGoal.Pages to 12),
        Triple("Cupcake de mango", "Hornea la masa de vainilla con puré de mango. Decora con crema y mango fresco.", ReadingGoal.Chapters to 1),
        Triple("Cheesecake de mango", "Cubre una base de galleta con queso crema y mango. Refrigera y añade coulis.", ReadingGoal.Days to 2),
        Triple("Smoothie de mango", "Licúa mango congelado, plátano y yogur hasta que quede cremoso.", ReadingGoal.Series to 2),
        Triple("Helado de mango", "Mezcla mango triturado, crema y leche condensada. Congela y deja templar antes de servir.", ReadingGoal.Genres to 2),
        Triple("Sagú de mango", "Cuece tapioca pequeña y enfríala. Mezcla con leche de coco, mango y un poco de azúcar.", ReadingGoal.Pages to 60),
        Triple("Arroz pegajoso con mango", "Cuece arroz glutinoso al vapor, empápalo con leche de coco y sírvelo con mango.", ReadingGoal.Streak to 3),
        Triple("Tartaleta de mango", "Hornea una base quebrada. Rellénala con crema pastelera y cubre con cubos de mango.", ReadingGoal.Chapters to 5),
        Triple("Pudín de mango", "Mezcla puré de mango con leche y gelatina disuelta. Cuaja en frío.", ReadingGoal.Days to 5),
        Triple("Lassi de mango", "Licúa mango, yogur natural, leche y una pizca de cardamomo.", ReadingGoal.Series to 4),
        Triple("Mousse de mango", "Incorpora puré de mango y gelatina disuelta a crema batida. Refrigera.", ReadingGoal.Genres to 4),
        Triple("Flan de mango", "Mezcla huevo, leche y puré de mango. Hornea a baño maría sobre caramelo.", ReadingGoal.Pages to 100),
        Triple("Pay de mango", "Rellena una masa de pay con mango, limón y maicena. Cubre con tiras de masa y hornea.", ReadingGoal.Chapters to 8),
        Triple("Panqueques de mango", "Añade puré de mango a la masa de panqueques. Cocina y sirve con cubos frescos.", ReadingGoal.Days to 7),
        Triple("Crepes de mango", "Rellena crepes finos con crema batida y mango. Dobla y sirve.", ReadingGoal.Series to 7),
        Triple("Panna cotta de mango", "Cuaja crema, vainilla y gelatina en frío. Sirve con salsa de mango.", ReadingGoal.Streak to 5),
        Triple("Paleta de mango y coco", "Vierte puré de mango y leche de coco en moldes. Añade palitos y congela.", ReadingGoal.Pages to 180),
        Triple("Raspado de mango", "Sirve hielo raspado con puré de mango, leche condensada y coco rallado.", ReadingGoal.Chapters to 12),
        Triple("Sorbete de mango", "Licúa mango, agua, azúcar y lima. Congela y remueve para romper los cristales.", ReadingGoal.Genres to 6),
        Triple("Maki de mango", "Extiende arroz de sushi sobre nori. Rellena con mango y pepino, enrolla y corta.", ReadingGoal.Days to 10),
        Triple("Pudín de chía y mango", "Refrigera semillas de chía en leche de coco durante la noche. Añade mango.", ReadingGoal.Pages to 280),
        Triple("Avena fría de mango", "Deja avena, yogur y coco en frío durante la noche. Sirve con mango.", ReadingGoal.Streak to 7),
        Triple("Ensalada de mango y fresa", "Mezcla mango, fresas, menta y jugo de lima.", ReadingGoal.Series to 10),
        Triple("Salsa fresca de mango", "Mezcla mango, cebolla morada, cilantro, jalapeño, lima y sal.", ReadingGoal.Genres to 8),
        Triple("Chutney de mango", "Cocina mango, vinagre, azúcar, jengibre y especias a fuego bajo hasta espesar.", ReadingGoal.Chapters to 20),
        Triple("Dal con mango verde", "Cuece lentejas con cúrcuma y mango verde. Termina con mostaza tostada y comino.", ReadingGoal.Days to 15),
        Triple("Ceviche de mango", "Mezcla mango, pepino y cebolla morada con lima, cilantro, chile y sal.", ReadingGoal.Pages to 420),
        Triple("Agua fresca de mango", "Licúa mango con agua y lima. Cuela y sirve sobre hielo.", ReadingGoal.Series to 15),
        Triple("Margarita de mango", "Agita puré de mango, lima, tequila y licor de naranja. Sirve en una copa con sal.", ReadingGoal.Streak to 10),
        Triple("Batido de mango", "Licúa mango, leche y helado de vainilla. Termina con crema batida.", ReadingGoal.Chapters to 32)
    ).mapIndexed { index, (title, method, goal) ->
        MangoRecipe(index + 1, title, method, goal.first, goal.second, 1 + index / 5)
    }
}

internal data class MangoProgress(val harvested: Int = 0, val spent: Int = 0, val levels: Map<Int, Int> = emptyMap()) {
    val available get() = (harvested - spent).coerceAtLeast(0)

    fun afterReading(uniquePages: Int) = copy(harvested = maxOf(harvested, uniquePages / PagesPerMango))

    fun challengeComplete(recipe: MangoRecipe, progress: Int): Boolean {
        val tier = (levels[recipe.id] ?: 0) + 1
        return tier <= MangoRecipes.maxTier && progress >= recipe.target(tier)
    }

    fun canUnlock(recipe: MangoRecipe, progress: Int): Boolean =
        challengeComplete(recipe, progress) && available >= recipe.cost((levels[recipe.id] ?: 0) + 1)

    fun redeem(recipe: MangoRecipe, progress: Int): MangoProgress {
        val tier = (levels[recipe.id] ?: 0) + 1
        if (!canUnlock(recipe, progress)) return this
        return copy(spent = spent + recipe.cost(tier), levels = levels + (recipe.id to tier))
    }
}
