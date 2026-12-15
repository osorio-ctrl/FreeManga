# FreeManga

## 📲 Descargar FreeManga para Android

[![Descargar APK firmada](https://img.shields.io/badge/DESCARGAR_APK-FreeManga_Android-39754F?style=for-the-badge&logo=android&logoColor=white)](https://github.com/osorio-ctrl/FreeManga/actions/runs/49659502687/artifacts/16935537204)

**Versión 0.1.0 · compilación 45 · APK firmada y verificada.**

Inicia sesión en GitHub, descarga el ZIP `FreeManga-signed`, extráelo e instala `FreeManga.apk`. El artefacto está disponible hasta el 16 de marzo de 2027 según GitHub.

[Ver compilación verificada](https://github.com/osorio-ctrl/FreeManga/actions/runs/49659502687) · [Ver compilaciones recientes](https://github.com/osorio-ctrl/FreeManga/actions)

Experimento personal de biblioteca universal Android para manga, manhua, manhwa y libros.

## UI
Inicio conserva seis obras con carátula incluida para el primer arranque. El catálogo importado se amplía por lotes y se puede recorrer por tipo, género, artista o popularidad. Desliza el encabezado para cambiar de grupo y las portadas para ver las obras del grupo. Cada clasificación conserva el orden publicado por su fuente.

Cinco pantallas, en este orden: Inicio, Biblioteca, Cuenta, Clubs y Noticias. Crema, verde natural, melocotón, ilustraciones propias vectoriales, estantes y navegación por iconos accesibles. Transiciones suaves. Los datos de ilustración, clubs, perfil y noticias son de demostración; no representan actividad real.

## Extracción
LectorTMO y ZonaTMO son las fuentes prioritarias. LectorTMO publica un catálogo JSON paginado y el índice de episodios en los datos de cada ficha. ZonaTMO publica páginas de biblioteca y enlaces de capítulo en HTML. MangaDex usa su API y las demás fuentes usan enlaces públicos de catálogo y paginación cuando los publican. El importador comprueba que la ficha tenga título, portada válida y un capítulo con imágenes antes de incorporarla a Inicio. Las fuentes que restringen el acceso o entregan datos incompletos pueden dejar obras fuera del catálogo.

## Sincronización y lectura
SQLite conserva metadatos de catálogo y enlaces publicados de episodios. La importación continúa desde la página guardada mientras la app está abierta y en ventanas periódicas de WorkManager. La velocidad depende del tamaño de cada catálogo, la conexión y la disponibilidad de las fuentes. Noticias muestra episodios registrados localmente; no garantiza fecha de publicación. Los idiomas y variantes se conservan, con agrupación de capítulos de una misma obra por volumen, número e idioma. Las obras de diferentes sitios no se fusionan automáticamente sin identidad verificada. El lector nativo muestra los paneles publicados por WEBTOON, MangaDex y páginas HTML con imágenes de capítulo identificables. También admite imágenes locales.

El actualizador comprueba las compilaciones exitosas de GitHub Actions al abrir la app y cada 15 minutos mientras está activa, cuando se configura una credencial de lectura según las instrucciones de abajo. Verifica paquete, versión, hash y certificado antes de ofrecer instalación. La compilación 45 generó una APK firmada y verificada con la clave permanente. La primera instalación de esta versión es manual; la actualización automática aún requiere configuración y validación en el teléfono. No se publican APKs en Releases automáticamente.

## Build
JDK 17, Android SDK 35, Gradle 8.9: `gradle :app:assembleDebug :app:testDebugUnitTest`. El workflow CI ejecuta pruebas, compila la versión release, verifica su firma permanente y conserva el APK y update.json como artefacto. Estado: prototipo, todavía sin validación en teléfono ni pruebas en vivo de todos los sitios.

## Lector nativo y actualizaciones privadas
Los capítulos de MangaDex usan su API pública de lectura (solo servidores HTTPS propios de MangaDex en esta primera versión), con créditos y sin acceder a episodios externos o restringidos. Para las fuentes HTML, se leen las imágenes publicadas dentro del contenedor del capítulo. El modo vertical ajusta la decodificación al ancho de la pantalla y ofrece reintentar cada imagen si falla su carga. Los sitios dinámicos o restringidos pueden no entregar páginas. Tocar la carátula abre el último capítulo leído de esa obra o el primero disponible. Al cerrar el lector aparece el índice. Las páginas se muestran en el lector vertical/paginado, con progreso guardado por capítulo. No se descargan capítulos protegidos.

Para actualizar desde Actions sin publicar releases públicos: crea un token fine-grained de GitHub limitado a FreeManga con permiso Actions: Read-only (Metadata read automático). Introdúcelo una vez en Cuenta > Ajustes. Se cifra con Android Keystore; la app consulta compilaciones exitosas de main, descarga el ZIP mediante la API oficial, comprueba SHA-256, versión y certificado de firma y ofrece instalar. Android exige confirmar la instalación. La primera actualización desde una versión antigua se instala manualmente, ya que esa versión no conoce el canal autenticado. No enviar el token por chat ni añadirlo al repo.
