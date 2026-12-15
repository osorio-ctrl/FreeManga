# FreeManga

Experimento personal de biblioteca universal Android para manga, manhua, manhwa y libros.

## UI
Cinco pantallas, en este orden: Inicio, Biblioteca, Cuenta, Clubs y Noticias. Crema, verde natural, melocotón, ilustraciones propias vectoriales, estantes y navegación por iconos accesibles. Transiciones suaves. Los datos de ilustración, clubs, perfil y noticias son de demostración; no representan actividad real.

## Extracción
El wrapper prueba las 15 raíces configuradas, sin almacenar los enlaces de capítulos facilitados. MangaDex usa su API de catálogo; los demás usan una extracción experimental de enlaces de catálogo en HTML público. No se resuelven CAPTCHA, paywalls ni desafíos de acceso. Los resultados abren la publicación en el sitio original. No se descarga contenido protegido. NewPipeExtractor tiene un puente HTTP separado para servicios multimedia que admite; no es un parser de manga. Inspirado en la arquitectura de FreeSong, no una copia de su extractor de YouTube.

## Sincronización y lectura
SQLite conserva metadatos de catálogo y enlaces publicados de episodios. WorkManager consulta catálogos y lotes rotativos de obras guardadas aproximadamente cada seis horas, sujeto al sistema Android y la conectividad. Noticias muestra episodios registrados localmente; no garantiza fecha de publicación. Los idiomas y variantes se conservan, con agrupación de capítulos de una misma obra por volumen, número e idioma. Las obras de diferentes sitios no se fusionan automáticamente sin identidad verificada. Los lectores oficiales se abren mediante Custom Tabs; el lector nativo permite imágenes locales autorizadas.

El actualizador comprueba las versiones de GitHub Releases al abrir la app y periódicamente mientras está activa. Verifica paquete, versión, hash y certificado antes de ofrecer instalación. No hay todavía un canal de publicación privado conectado, ni una compilación estable firmada verificada. No se publican APKs en Releases automáticamente.

## Build
JDK 17, Android SDK 35, Gradle 8.9: `gradle :app:assembleDebug :app:testDebugUnitTest`. El workflow CI compila y conserva el APK debug como artefacto. Estado: prototipo, todavía sin validación en teléfono ni pruebas en vivo de todos los sitios.
