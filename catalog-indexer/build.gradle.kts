plugins {
    kotlin("jvm") version "2.0.21"
    application
}
repositories { mavenCentral() }
dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("org.json:json:20240303")
    testImplementation("junit:junit:4.13.2")
}
kotlin {
    jvmToolchain(17)
    sourceSets.named("main") {
        kotlin.srcDir("../app/src/main/java")
        kotlin.include("com/osorio/freemanga/GenreTags.kt", "com/osorio/freemanga/WebComics.kt", "com/osorio/freemanga/WebPublic.kt", "com/osorio/freemanga/Extractors.kt", "com/osorio/freemanga/TmoExtractor.kt",
            "com/osorio/freemanga/PublishedImages.kt", "com/osorio/freemanga/MangaDexSupport.kt", "com/osorio/freemanga/EpisodeIndex.kt", "com/osorio/freemanga/ChapterReader.kt",
            "com/osorio/freemanga/ReadingLanguages.kt", "com/osorio/freemanga/WorkReferences.kt",
            "com/osorio/freemanga/EditionCompatibility.kt", "com/osorio/freemanga/RegionalCatalog.kt", "com/osorio/freemanga/AnimeBbgExtractor.kt", "com/osorio/freemanga/PublishedTitleLookup.kt", "com/osorio/freemanga/CatalogSnapshotMain.kt")
    }
}
application { mainClass.set("com.osorio.freemanga.CatalogSnapshotMainKt") }
