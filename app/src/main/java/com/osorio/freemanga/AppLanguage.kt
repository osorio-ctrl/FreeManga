package com.osorio.freemanga

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.material3.*
import java.util.Locale

internal val LocalAppLanguage=staticCompositionLocalOf{"es"}
internal fun languageCode(preference:String):String =
    (if(preference=="system")Locale.getDefault().language else preference).takeIf { it in ReadingLanguages.labels } ?: "es"
internal fun savedLanguage(context:Context)=context.getSharedPreferences("app-language",0).getString("choice","system")?:"system"
private val messages=mapOf(
    "Versión instalada" to ("Versão instalada" to "Installed version"),
    "Compilación instalada: %s" to ("Compilação instalada: %s" to "Installed build: %s"),
    "Todavía no se ha comprobado la versión publicada." to ("A versão publicada ainda não foi verificada." to "The published version has not been checked yet."),
    "No se encontraron archivos multimedia en el contenido editorial." to ("Nenhuma mídia encontrada no conteúdo editorial." to "No media files found in the editorial content."),
    "Populares por fuente" to ("Populares por fonte" to "Popular by source"),
    "No hay rankings disponibles todavía." to ("Ainda não há rankings disponíveis." to "Rankings are not available yet."),
    "Elegir fuente o capítulo" to ("Escolher fonte ou capítulo" to "Choose source or chapter"),
    "Leer noticia" to ("Ler notícia" to "Read news"),
    "Resumen de la publicación" to ("Resumo da publicação" to "Publisher summary"),
    "Multimedia" to ("Multimídia" to "Media"),
    "Abrir archivo" to ("Abrir arquivo" to "Open file"),
    "No se pudo cargar la multimedia adicional." to ("Não foi possível carregar a mídia adicional." to "Additional media could not be loaded."),
    "Texto completo disponible en la fuente original." to ("Texto completo disponível na fonte original." to "Full article available at the original source."),
    "Leer publicación original" to ("Ler publicação original" to "Read original article"),
    "No se pudo abrir el enlace." to ("Não foi possível abrir o link." to "Could not open the link."),
    "Vídeo externo" to ("Vídeo externo" to "External video"),
    "Abrir reproductor oficial" to ("Abrir reprodutor oficial" to "Open official player"),
    "Audio" to ("Áudio" to "Audio"),
    "Vídeo" to ("Vídeo" to "Video"),
    "Reproducir" to ("Reproduzir" to "Play"),
    "Cerrar reproductor" to ("Fechar reprodutor" to "Close player"),
    "No se pudo reproducir este archivo." to ("Não foi possível reproduzir este arquivo." to "This file could not be played."),
    "Cargando página" to ("Carregando página" to "Loading page"),
    "No hay páginas disponibles" to ("Nenhuma página disponível" to "No pages available"),
    "Buscar por título" to ("Buscar por título" to "Search by title"),
    "Más obras" to ("Mais obras" to "More works"),
    "Fuentes no disponibles" to ("Fontes indisponíveis" to "Unavailable sources"),
    "Límite temporal de esta sesión alcanzado" to ("Limite temporário desta sessão atingido" to "Temporary session limit reached"),
    "Feed" to ("Feed" to "Feed"),
    "Mangas" to ("Mangás" to "Manga"),
    "Perfil" to ("Perfil" to "Profile"),
    "Grupos" to ("Grupos" to "Groups"),
    "La publicación completa no está disponible en el visor." to ("A publicação completa não está disponível no visualizador." to "The complete publication is unavailable in the viewer."),
    "Inicio" to ("Início" to "Home"),
    "Biblioteca" to ("Biblioteca" to "Library"),
    "Cuenta" to ("Conta" to "Account"),
    "Clubs" to ("Clubes" to "Clubs"),
    "Noticias" to ("Notícias" to "News"),
    "Buscar" to ("Buscar" to "Search"),
    "Ajustes" to ("Configurações" to "Settings"),
    "Favoritos" to ("Favoritos" to "Favorites"),
    "Historial" to ("Histórico" to "History"),
    "Toca el corazón de una obra para guardarla." to ("Toque no coração de uma obra para salvá-la." to "Tap a work's heart to save it."),
    "Aquí aparecen las obras que vas leyendo." to ("Suas leituras aparecem aqui." to "Your reading history appears here."),
    "Géneros favoritos" to ("Gêneros favoritos" to "Favorite genres"),
    "Progreso de lectura" to ("Progresso de leitura" to "Reading progress"),
    "Actividad de lectura" to ("Atividade de leitura" to "Reading activity"),
    "Temas" to ("Temas" to "Themes"),
    "Idioma de la aplicación" to ("Idioma do aplicativo" to "App language"),
    "Buscando capítulos en otras fuentes…" to ("Buscando capítulos em outras fontes…" to "Looking for chapters from other sources…"),
    "No hay capítulos de esta obra en este idioma." to ("Não há capítulos desta obra neste idioma." to "No chapters of this work are available in this language."),
    "Capítulo anterior" to ("Capítulo anterior" to "Previous chapter"),
    "Capítulo siguiente" to ("Próximo capítulo" to "Next chapter"),
    "Idioma" to ("Idioma" to "Language"),
    "Sistema" to ("Sistema" to "System"),
    "Volver" to ("Voltar" to "Back"),
    "Ver todas" to ("Ver todas" to "View all"),
    "Todas las obras" to ("Todas as obras" to "All works"),
    "Sin género registrado" to ("Sem gênero registrado" to "No genre listed"),
    "Buscar por obra, género o artista" to ("Buscar por obra, gênero ou artista" to "Search by work, genre or artist"),
    "Buscando obras disponibles…" to ("Buscando obras disponíveis…" to "Searching for available works…"),
    "Sin obras disponibles en esta sección" to ("Nenhuma obra disponível nesta seção" to "No works available in this section"),
    "Actualizar catálogo" to ("Atualizar catálogo" to "Refresh catalog"),
    "Resultados" to ("Resultados" to "Results"),
    "Actualización disponible" to ("Atualização disponível" to "Update available"),
    "Instalar" to ("Instalar" to "Install"),
    "Más tarde" to ("Mais tarde" to "Later"),
    "Cerrar" to ("Fechar" to "Close"),
    "Nuevos capítulos de mi biblioteca" to ("Novos capítulos da minha biblioteca" to "New chapters in my library"),
    "Noticias sobre mis obras" to ("Notícias sobre minhas obras" to "News about my works"),
    "Permite las notificaciones de FreeManga en Android para activar los avisos." to ("Permita as notificações do FreeManga no Android para ativar os avisos." to "Allow FreeManga notifications in Android to enable alerts."),
    "Abrir imágenes locales" to ("Abrir imagens locais" to "Open local images"),
    "Actualizaciones de la APK" to ("Atualizações do APK" to "APK updates"),
    "Reintentar" to ("Tentar novamente" to "Retry"),
    "Salir" to ("Sair" to "Exit"),
    "Lectura local" to ("Leitura local" to "Local reading"),
    "Por página" to ("Por página" to "Paged"),
    "Todos" to ("Todos" to "All"),
    "Capítulos" to ("Capítulos" to "Chapters"),
    "Salir del lector" to ("Sair do leitor" to "Exit reader"),
    "Fuente" to ("Fonte" to "Source"),
    "Seguidos" to ("Seguidos" to "Following"),
    "Foro de ZonaTMO" to ("Fórum do ZonaTMO" to "ZonaTMO forum"),
    "Buscar grupo" to ("Buscar grupo" to "Search groups"),
    "Aún no sigues grupos." to ("Você ainda não segue grupos." to "You aren't following any groups yet."),
    "Sin grupos para esta búsqueda." to ("Nenhum grupo para esta busca." to "No groups match this search."),
    "Dejar de seguir" to ("Deixar de seguir" to "Unfollow"),
    "Seguir grupo" to ("Seguir grupo" to "Follow group"),
    "Más grupos" to ("Mais grupos" to "More groups"),
    "Mis obras" to ("Minhas obras" to "My works"),
    "Capítulos de tu biblioteca" to ("Capítulos da sua biblioteca" to "Chapters in your library"),
    "Abrir capítulo" to ("Abrir capítulo" to "Open chapter"),
    "Las noticias no están disponibles ahora." to ("As notícias não estão disponíveis agora." to "News is currently unavailable."),
    "Sin novedades para esta sección." to ("Sem novidades nesta seção." to "No updates in this section."),
    "Actualizar noticias" to ("Atualizar notícias" to "Refresh news"),
    "Mes anterior" to ("Mês anterior" to "Previous month"),
    "Mes siguiente" to ("Próximo mês" to "Next month"),
    "Insignias" to ("Emblemas" to "Badges"),
    "Primera página" to ("Primeira página" to "First page"),
    "Primer capítulo completo" to ("Primeiro capítulo completo" to "First completed chapter"),
    "100 páginas" to ("100 páginas" to "100 pages"),
    "Tres días seguidos" to ("Três dias seguidos" to "Three-day streak"),
    "Explora tres géneros" to ("Explore três gêneros" to "Explore three genres"),
    "Diez capítulos completos" to ("Dez capítulos completos" to "Ten completed chapters"),
    "Actividad de los últimos 7 días" to ("Atividade dos últimos 7 dias" to "Activity over the last 7 days"),
    "Páginas leídas" to ("Páginas lidas" to "Pages read"),
    "Capítulos completos" to ("Capítulos completos" to "Completed chapters"),
    "Obras iniciadas" to ("Obras iniciadas" to "Works started"),
    "Aún no hay lecturas con géneros registrados." to ("Ainda não há leituras com gêneros registrados." to "No reading with recorded genres yet."),
    "Actualizaciones de FreeManga" to ("Atualizações do FreeManga" to "FreeManga updates"),
    "Buscar y descargar automáticamente" to ("Buscar e baixar automaticamente" to "Check and download automatically"),
    "Consultando la versión publicada…" to ("Consultando a versão publicada…" to "Checking the published version…"),
    "Ya tienes la versión publicada más reciente." to ("Você já tem a versão publicada mais recente." to "You already have the latest published version."),
    "No se pudo comprobar o verificar la actualización. Puedes reintentar." to ("Não foi possível verificar a atualização. Você pode tentar novamente." to "Could not check or verify the update. You can retry."),
    "Comprobar" to ("Verificar" to "Check"),
    "Degradado" to ("Degradê" to "Gradient"),
    "Listo" to ("Pronto" to "Done"),
    "Página no disponible" to ("Página indisponível" to "Page unavailable"),
    "Esta edición solo está disponible en un lector externo." to ("Esta edição só está disponível em um leitor externo." to "This edition is only available in an external reader."),
    "Esta fuente ya no está disponible." to ("Esta fonte já não está disponível." to "This source is no longer available."),
    "No se encontraron capítulos accesibles." to ("Nenhum capítulo acessível encontrado." to "No accessible chapters found."),
    "Capítulo" to ("Capítulo" to "Chapter"),
    "Reintentar página" to ("Tentar página novamente" to "Retry page"),
    "Quitar de favoritos: " to ("Remover dos favoritos: " to "Remove from favorites: "),
    "Añadir a favoritos: " to ("Adicionar aos favoritos: " to "Add to favorites: "),
    "FreeManga %s está lista. Android te pedirá confirmar la instalación." to ("FreeManga %s está pronto. O Android solicitará a confirmação da instalação." to "FreeManga %s is ready. Android will ask you to confirm installation."),
    "Compilación %s lista para instalar." to ("Compilação %s pronta para instalar." to "Build %s is ready to install."),
    "Sin conexión al directorio de %s." to ("Sem conexão com o diretório de %s." to "Cannot connect to the %s directory."),
    "El tablón no respondió. Puedes abrir el grupo en %s." to ("O mural não respondeu. Você pode abrir o grupo em %s." to "The board did not respond. You can open the group on %s."),
    "Participar en %s" to ("Participar em %s" to "Join on %s"),
    "%s/%s · %s páginas · %s capítulos leídos" to ("%s/%s · %s páginas · %s capítulos lidos" to "%s/%s · %s pages · %s chapters read")
)
@Composable internal fun tr(text:String):String = when(LocalAppLanguage.current){
    "pt"->messages[text]?.first?:text
    "es"->text
    else->messages[text]?.second?:text
}
@Composable internal fun LanguageDialog(selected:String,onSelect:(String)->Unit,onClose:()->Unit){
    AlertDialog(onDismissRequest=onClose,title={Text(tr("Idioma de la aplicación"))},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            (listOf("system" to tr("Sistema")) + ReadingLanguages.labels.toList()).forEach { (id, label) ->
                TextButton(onClick={onSelect(id);onClose()}){Text((if(selected==id)"✓  " else "    ")+label)}
            }
        }
    },confirmButton={TextButton(onClick=onClose){Text(tr("Cerrar"))}})
}
