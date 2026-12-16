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
ZonaTMO es la fuente prioritaria del catálogo, junto con MangaDex, WEBTOON, Uchuujin Mangas y MGeko. MangaDex usa su API pública. Las demás fuentes usan sus páginas públicas de catálogo y lector. El importador comprueba que la ficha tenga título y un capítulo con imágenes. Cuando falta la portada, intenta usar una página del capítulo con proporciones adecuadas. Las fuentes que restringen el acceso o entregan datos incompletos pueden dejar obras fuera del catálogo.

## Sincronización y lectura
SQLite conserva metadatos de catálogo y enlaces publicados de episodios. La importación continúa desde la página guardada mientras la app está abierta y en ventanas periódicas de WorkManager. La velocidad depende del tamaño de cada catálogo, la conexión y la disponibilidad de las fuentes. Noticias muestra el último capítulo disponible de cada obra registrada. Los idiomas y variantes se conservan, con agrupación de capítulos de una misma obra por volumen, número e idioma. Las obras de diferentes sitios no se fusionan automáticamente sin identidad verificada. El lector nativo muestra los paneles publicados por WEBTOON, MangaDex y páginas HTML con imágenes de capítulo identificables. También admite imágenes locales.

FreeManga busca actualizaciones al abrirse y cada 15 minutos mientras está activa. Descarga la APK desde GitHub Releases y valida el paquete, la versión, el SHA-256 y el certificado de la instalación antes de mostrar el botón de instalación. Android pide confirmación. Puedes cambiar la búsqueda automática o comprobar manualmente desde Cuenta > Ajustes > Actualizaciones de la APK.

## Build
JDK 17, Android SDK 35, Gradle 8.9: `gradle :app:assembleDebug :app:testDebugUnitTest`. El workflow CI ejecuta pruebas, compila la versión release, verifica su firma permanente y publica la APK junto a su manifiesto en GitHub Releases. Estado: prototipo, todavía sin validación en teléfono ni pruebas en vivo de todos los sitios.

## Lector nativo
Los capítulos de MangaDex usan su API pública de lectura (solo servidores HTTPS propios de MangaDex en esta primera versión), con créditos y sin acceder a episodios externos o restringidos. Para las fuentes HTML, se leen las imágenes publicadas dentro del contenedor del capítulo. El modo vertical ajusta la decodificación al ancho de la pantalla y ofrece reintentar cada imagen si falla su carga. Los sitios dinámicos o restringidos pueden no entregar páginas. Tocar la carátula abre el último capítulo leído o el primero disponible en pantalla completa. Deslizar hacia la derecha desde el borde izquierdo abre el menú de vista, capítulo, idioma y fuente según las ediciones disponibles. El progreso se conserva por capítulo. El calendario cuenta las páginas cargadas y visibles durante la lectura. No se descargan capítulos protegidos.

## Catálogo local-first
Inicio y búsqueda consultan un índice normalizado en memoria a partir de SQLite. WorkManager refresca metadatos cada seis horas y al abrir la app si el último intento es antiguo. Los cambios se presentan como una instantánea, no por cada respuesta. La búsqueda de un título ausente conserva un respaldo remoto acotado a los adaptadores configurados. Las carátulas usan una caché de disco de 96 MiB y se precargan hasta 48 por lote. El lector no cambia.

El workflow independiente Catalog snapshots reutiliza los adaptadores de catálogo de la app en JVM, sin recuperar capítulos ni imágenes. Publica instantáneas de metadatos en el servicio freemanga-catalog de Supabase cada seis horas (hasta cinco páginas por fuente por ejecución, hasta 30 000 registros/8 MiB por fuente); la escritura requiere la identidad OIDC exacta del workflow main. La lectura entrega únicamente metadatos públicos de catálogo, sin credenciales en el teléfono. Las compilaciones empaquetan una semilla limitada de las instantáneas disponibles; si aún no existe ninguna, se conservan las seis obras iniciales y el respaldo de sincronización local. Las fuentes inaccesibles no se sustituyen por otros sitios ni se borran los registros anteriores. Los límites y los permisos de cada fuente impiden garantizar cobertura exhaustiva; el primer llenado, los resultados ausentes y las portadas no cacheadas pueden tardar.

## Idiomas, identidad y géneros
Cuenta > Ajustes > Idioma de la aplicación permite español, portugués de Brasil, inglés o seguir el idioma del sistema. Los nombres publicados y textos de terceros permanecen originales. El índice agrupa coincidencias de títulos y alias suficientemente distintivos, con comprobaciones de autores y portada; conserva las URL, capítulos e historial de cada edición. No garantiza resolver títulos sin alias común o distinguir todos los homónimos. Inicio muestra una fila por género normalizado; los tres puntos abren todas sus obras en cuadrícula vertical. Las obras sin género registrado se mantienen accesibles. No se modifica el extractor de capítulos ni el mecanismo de firma.

## Cobertura del catálogo
Cada fuente HTML tiene un perfil independiente de títulos, etiquetas y descubrimiento de directorios públicos. WEBTOON usa directorios por idioma, Naver su directorio oficial, MangaDex su API y TMO sus adaptadores existentes. Los perfiles HTML restantes son provisionales y requieren validación real. La indexación registra páginas, obras, géneros y causas de fallo; hasta 12 páginas y seis fichas de metadatos por fuente cada dos horas. La búsqueda complementa coincidencias locales en segundo plano. Las restricciones de acceso se respetan. El límite de 8 MiB/30.000 registros por instantánea continúa vigente; no se garantiza cobertura completa.

## Feed rotativo y exploración bajo demanda
El indexador conserva una ventana de hasta 125 registros por fuente (hasta 2.000 en total), sustituyendo la instantánea anterior solo después de una respuesta válida no vacía. SQLite mantiene la ventana en una tabla separada, sin borrar obras antiguas, favoritos, capítulos ni historial. Feed y búsqueda solicitan lotes por cursor al aproximarse al final de una fila o cuadrícula; los resultados nuevos se mantienen en memoria hasta la renovación o el cambio de consulta. Se consultan los 16 adaptadores con concurrencia limitada. MangaDex usa búsqueda nativa paginada; los demás adaptadores recorren directorios publicados y filtran título/alias, no se afirma que sus buscadores nativos estén implementados. Una página sin coincidencias no cierra un cursor que aún tiene continuación. Los errores/restricciones detienen esa fuente en la sesión; no se eluden. El límite de seguridad de memoria es 12.000 registros por sesión. No se descargan capítulos ni se consultan fichas para pintar tarjetas; se cargan solo las portadas visibles que ya tienen enlace. Los capítulos y detalles se obtienen al abrir la obra. No se suben resultados de búsqueda a Supabase.

## Visor nativo de noticias
El popup de noticias ya no usa WebView. Renderiza el título y resumen publicado por el RSS, fecha, atribución, portada y referencias multimedia públicas del área editorial. Coil reproduce GIF y formatos de imagen compatibles; Media3 reproduce archivos directos de vídeo/audio (incluidos HLS y DASH compatibles) únicamente al pulsar Play. YouTube y otros reproductores admitidos se abren oficialmente, sin extraer sus streams. PDF y otros adjuntos reconocidos son enlaces que el usuario abre expresamente, no descargas automáticas. El texto íntegro permanece en la fuente original salvo que esté suministrado en el resumen autorizado. No se almacenan cuerpos de artículos ni archivos multimedia en Supabase. La interfaz usa los temas e idiomas existentes; los enlaces y formatos incompatibles tienen estados de error. La detección de multimedia del sitio requiere pruebas reales y no garantiza reconocer todos los formatos ni recursos generados por scripts.

## Feed, navegación y lector editorial
El carrusel de populares se limita al Feed, hasta 20 obras con posiciones publicadas por las fuentes de rankings compatibles; no se rellenan rankings ausentes con obras arbitrarias. El efecto cover-flow usa la posición continua del swipe. La navegación anima pasos adyacentes y el encabezado cambia con crossfade. Los temas interpolan la paleta durante 380 ms. Los errores del lector muestran obra, fuente y causa técnica y permiten elegir una edición. El visor de noticias procesa en el dispositivo texto editorial visible públicamente y contenido completo entregado en el RSS, sin guardar cuerpos extraídos en Supabase, sin ejecutar scripts y sin eludir restricciones. Ante fallo, conserva el resumen y especifica el diagnóstico. Los redireccionamientos HTTPS del mismo medio se siguen de manera limitada; las páginas no reconocidas no se presentan como artículos sin multimedia. La cobertura real de artículos y rankings requiere verificación en dispositivo.

## Active source policy and performance
Nine active sources based on recent non-empty metadata snapshots, with ZonaTMO preferred. Stable snapshot IDs and historical user data are preserved. JVM fixtures test ordered image manifests for retained HTML profiles and a mocked MangaDex API; these do not certify live access. Genre grouping and ranking preparation run off the UI thread. Actual frame timing must be measured on a device.
