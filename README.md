# FreeManga

## 📲 Descargar FreeManga para Android

[![Descargar APK firmada](https://img.shields.io/badge/DESCARGAR_APK-FreeManga_Android-39754F?style=for-the-badge&logo=android&logoColor=white)](https://github.com/osorio-ctrl/FreeManga/actions/runs/49663229868/artifacts/16938205272)

**Versión 0.1.0 · compilación 47 · APK firmada y verificada.**

Inicia sesión en GitHub, descarga el ZIP `FreeManga-signed`, extráelo e instala `FreeManga.apk`. El artefacto está disponible hasta el 15 de marzo de 2027 según GitHub.

[Ver compilación verificada](https://github.com/osorio-ctrl/FreeManga/actions/runs/49663229868) · [Ver compilaciones recientes](https://github.com/osorio-ctrl/FreeManga/actions)

Experimento personal de biblioteca universal Android para manga, manhua, manhwa y libros.

## UI
Inicio conserva seis obras con carátula incluida para el primer arranque. El catálogo importado se amplía por lotes y se puede recorrer por tipo, género, artista o popularidad. Desliza el encabezado para cambiar de grupo y las portadas para ver las obras del grupo. Cada clasificación conserva el orden publicado por su fuente.

La biblioteca tiene estanterías de Favoritos e Historial. El corazón guarda una obra. El historial se alimenta cuando una página cargada permanece visible. Sus gráficos muestran géneros, progreso y actividad. Cuenta incluye calendario, insignias con metas y un selector por deslizamiento con las paletas de Move!Chess-Move!.

Clubs muestra el directorio y tablón públicos de LectorTMO y ZonaTMO cuando están disponibles y guarda los grupos seguidos en el dispositivo. Las publicaciones y la participación abren el sitio de origen. Noticias combina Anime News Network con los últimos capítulos disponibles de la biblioteca. En Cuenta > Ajustes se pueden activar los avisos de capítulos y noticias. Android decide cuándo ejecutar la comprobación en segundo plano.

## Extracción
LectorTMO y ZonaTMO son las fuentes prioritarias. LectorTMO publica un catálogo JSON paginado y el índice de episodios en los datos de cada ficha. ZonaTMO publica páginas de biblioteca y enlaces de capítulo en HTML. MangaDex usa su API y las demás fuentes usan enlaces públicos de catálogo y paginación cuando los publican. El importador comprueba que la ficha tenga título y un capítulo con imágenes. Cuando la portada falla, intenta usar una página temprana o cercana al final cuya proporción sirva como carátula antes de incorporarla a Inicio. Las fuentes que restringen el acceso o entregan datos incompletos pueden dejar obras fuera del catálogo.

## Sincronización y lectura
SQLite conserva metadatos de catálogo y enlaces publicados de episodios. La importación continúa desde la página guardada mientras la app está abierta y en ventanas periódicas de WorkManager. La velocidad depende del tamaño de cada catálogo, la conexión y la disponibilidad de las fuentes. Noticias muestra el último capítulo disponible de cada obra registrada. Los idiomas y variantes se conservan, con agrupación de capítulos de una misma obra por volumen, número e idioma. Las obras de diferentes sitios no se fusionan automáticamente sin identidad verificada. El lector nativo muestra los paneles publicados por WEBTOON, MangaDex y páginas HTML con imágenes de capítulo identificables. También admite imágenes locales.

El actualizador comprueba las compilaciones exitosas de GitHub Actions al abrir la app y cada 15 minutos mientras está activa, cuando se configura una credencial de lectura según las instrucciones de abajo. Verifica paquete, versión, hash y certificado antes de ofrecer instalación. La compilación 47 generó una APK firmada y verificada con la clave permanente. La primera instalación de esta versión es manual; la actualización automática aún requiere configuración y validación en el teléfono. No se publican APKs en Releases automáticamente.

## Build
JDK 17, Android SDK 35, Gradle 8.9: `gradle :app:assembleDebug :app:testDebugUnitTest`. El workflow CI ejecuta pruebas, compila la versión release, verifica su firma permanente y conserva el APK y update.json como artefacto. Estado: prototipo, todavía sin validación en teléfono ni pruebas en vivo de todos los sitios.

## Lector nativo y actualizaciones privadas
Los capítulos de MangaDex usan su API pública de lectura (solo servidores HTTPS propios de MangaDex en esta primera versión), con créditos y sin acceder a episodios externos o restringidos. Para las fuentes HTML, se leen las imágenes publicadas dentro del contenedor del capítulo. El modo vertical ajusta la decodificación al ancho de la pantalla y ofrece reintentar cada imagen si falla su carga. Los sitios dinámicos o restringidos pueden no entregar páginas. Tocar la carátula abre el último capítulo leído o el primero disponible en pantalla completa. Deslizar hacia la derecha desde el borde izquierdo abre el menú de vista, capítulo, idioma y fuente según las ediciones disponibles. El progreso se conserva por capítulo. El calendario cuenta las páginas cargadas y visibles durante la lectura. No se descargan capítulos protegidos.

Para actualizar desde Actions sin publicar releases públicos: crea un token fine-grained de GitHub limitado a FreeManga con permiso Actions: Read-only (Metadata read automático). Introdúcelo una vez en Cuenta > Ajustes. Se cifra con Android Keystore; la app consulta compilaciones exitosas de main, descarga el ZIP mediante la API oficial, comprueba SHA-256, versión y certificado de firma y ofrece instalar. Android exige confirmar la instalación. La primera actualización desde una versión antigua se instala manualmente, ya que esa versión no conoce el canal autenticado. No enviar el token por chat ni añadirlo al repo.
