# FreeManga

Biblioteca digital para descubrir, organizar y leer manga, manhua, manhwa y libros desde fuentes autorizadas.

## Dirección visual

- Estética acogedora e ilustrada: crema, melocotón, verde natural y miel.
- Navegación principalmente mediante iconos (objetivo: 90 % de los controles sin texto visible), con etiquetas accesibles para lectores de pantalla.
- Cinco pantallas: Inicio, Biblioteca, Cuenta, Clubs y Noticias.
- Estantes virtuales, portadas ilustradas, indicadores de progreso y animaciones suaves.

## Arquitectura prevista

- Android: Kotlin y Jetpack Compose.
- Biblioteca y progreso local: Room.
- Búsqueda federada mediante un wrapper de extractores especializados, inspirado en FreeSong; NewPipeExtractor se evaluará únicamente para servicios multimedia compatibles.
- Funciones sociales y sincronización opcional: backend por definir.
- Compilación y distribución: GitHub Actions y Releases.

## Estado

Proyecto inicial. Este README documenta la dirección acordada; la aplicación y los extractores aún no están implementados en este repositorio.
