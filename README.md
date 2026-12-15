# FreeManga

## 📲 Descargar FreeManga para Android

[![Descargar APK firmada](https://img.shields.io/badge/DESCARGAR_APK-FreeManga_Android-39754F?style=for-the-badge&logo=android&logoColor=white)](https://github.com/osorio-ctrl/FreeManga/releases/latest/download/FreeManga.apk)

Instala la APK firmada sobre tu versión actual de FreeManga para conservar la biblioteca y el historial.

[Ver versiones publicadas](https://github.com/osorio-ctrl/FreeManga/releases) · [Ver compilaciones](https://github.com/osorio-ctrl/FreeManga/actions)

Experimento personal de biblioteca universal Android para manga, manhua, manhwa y libros.

## UI
Inicio conserva seis obras con carátula incluida para el primer arranque. El catálogo importado se amplía por lotes y se puede recorrer por tipo, género, artista o popularidad. Desliza el encabezado para cambiar de grupo y las portadas para ver las obras del grupo. Cada clasificación conserva el orden publicado por su fuente.

La biblioteca tiene estanterías de Favoritos e Historial. El corazón guarda una obra. El historial se alimenta cuando una página cargada permanece visible. Sus gráficos muestran géneros, progreso y actividad. Cuenta incluye calendario, insignias con metas y un selector por deslizamiento con las paletas de Move!Chess-Move!.

Clubs muestra el directorio y tablón públicos de LectorTMO y ZonaTMO cuando están disponibles y guarda los grupos seguidos en el dispositivo. Las publicaciones y la participación abren el sitio de origen. Noticias combina Anime News Network con los últimos capítulos disponibles de la biblioteca. En Cuenta > Ajustes se pueden activar los avisos de capítulos y noticias. Android decide cuándo ejecutar la comprobación en segundo plano.

## Extracción
LectorTMO y ZonaTMO son las fuentes prioritarias. LectorTMO publica un catálogo JSON paginado y el índice de episodios en los datos de cada ficha. ZonaTMO publica páginas de biblioteca y enlaces de capítulo en HTML. MangaDex usa su API y las demás fuentes usan enlaces públicos de catálogo y paginación cuando los publican. El importador comprueba que la ficha tenga título y un capítulo con imágenes. Cuando la portada falla, intenta usar una página temprana o cercana al final cuya proporción sirva como carátula antes de incorporarla a Inicio. Las fuentes que restringen el acceso o entregan datos incompletos pueden dejar obras fuera del catálogo.

## Sincronización y lectura
SQLite conserva metadatos de catálogo y enlaces publicados de episodios. La importación continúa desde la página guardada mientras la app está abierta y en ventanas periódicas de WorkManager. La velocidad depende del tamaño de cada catálogo, la conexión y la disponibilidad de las fuentes. Noticias muestra el último capítulo disponible de cada obra registrada. Los idiomas y variantes se conservan, con agrupación de capítulos de una misma obra por volumen, número e idioma. Las obras de diferentes sitios no se fusionan automáticamente sin identidad verificada. El lector nativo muestra los paneles publicados por WEBTOON, MangaDex y páginas HTML con imágenes de capítulo identificables. También admite imágenes locales.

FreeManga busca actualizaciones al abrirse y cada 15 minutos mientras está activa. Descarga la APK desde GitHub Releases y valida el paquete, la versión, el SHA-256 y el certificado de la instalación antes de mostrar el botón de instalación. Android pide confirmación. Puedes cambiar la búsqueda automática o comprobar manualmente desde Cuenta > Ajustes > Actualizaciones de la APK.

## Build
JDK 17, Android SDK 35, Gradle 8.9: `gradle :app:assembleDebug :app:testDebugUnitTest`. El workflow CI ejecuta pruebas, compila la versión release, verifica su firma permanente y publica la APK junto a su manifiesto en GitHub Releases. Estado: prototipo, todavía sin validación en teléfono ni pruebas en vivo de todos los sitios.

## Lector nativo
Los capítulos de MangaDex usan su API pública de lectura (solo servidores HTTPS propios de MangaDex en esta primera versión), con créditos y sin acceder a episodios externos o restringidos. Para las fuentes HTML, se leen las imágenes publicadas dentro del contenedor del capítulo. El modo vertical ajusta la decodificación al ancho de la pantalla y ofrece reintentar cada imagen si falla su carga. Los sitios dinámicos o restringidos pueden no entregar páginas. Tocar la carátula abre el último capítulo leído o el primero disponible en pantalla completa. Deslizar hacia la derecha desde el borde izquierdo abre el menú de vista, capítulo, idioma y fuente según las ediciones disponibles. El progreso se conserva por capítulo. El calendario cuenta las páginas cargadas y visibles durante la lectura. No se descargan capítulos protegidos.
