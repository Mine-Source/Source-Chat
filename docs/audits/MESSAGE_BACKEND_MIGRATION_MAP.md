# SourceChat — mapa de migración del backend de mensajes

**Rama:** `audit/sourcechat-spigot-platform-boundary`  
**Estado:** contrato neutral inicial y modelo de segmentos implementados. El backend Paper ya renderiza el nuevo documento neutral, pero los consumidores heredados todavía no se han migrado. No existe compatibilidad funcional Spigot.

## Implementado

- `MessageRequest`: request inmutable con argumentos `LITERAL`, `TRUSTED_MARKUP` y `UNTRUSTED_TEXT`.
- `MessageService`: contrato común Bukkit sin tipos Adventure/Paper en sus firmas.
- `MessageDocument`: secuencia inmutable y ordenada de segmentos.
- `MessageSegment`: segmentos de texto literal, placeholder tipado, identidad de jugador sin Bukkit/Adventure y contenido interactivo asociado a un segmento concreto.
- `PaperMessageService`: renderiza documentos neutrales conservando el orden; solo parsea markup declarado explícitamente confiable y aplica click/hover al segmento que lo solicita.
- Pruebas unitarias de inmutabilidad, orden, clasificación de confianza, identidad dinámica, acciones por segmento y renderizado Paper sin servidor activo.
- Guard de plataforma antes del bootstrap y rechazo seguro cuando falta Adventure.

## Pendiente

- Los consumidores principales siguen usando `plugin.messages()`, `PaperMessages`, `Component` y `TagResolver`.
- El renderer neutral Paper no ha sido comparado todavía contra todos los call sites heredados.
- No hay backend `SpigotMessageService` ni listener Spigot funcional.
- GUI, títulos, actionbar, bossbar, perfiles, metadatos de ítems y la API pública Adventure requieren adaptadores/versionado.
- No hay aceptación manual con clientes reales.

## Evidencia previa al último cambio

- [Build & Release #1925](https://github.com/Mine-Source/Source-Chat/actions/runs/49315442567): éxito en HEAD anterior.
- [Platform compatibility #130](https://github.com/Mine-Source/Source-Chat/actions/runs/49315442417): Paper/Purpur correctos; Spigot pasa únicamente la comprobación de rechazo temprano.
- [Preproduction integration lab #230](https://github.com/Mine-Source/Source-Chat/actions/runs/49315442518): laboratorio Paper completado correctamente.
- El commit que añade el renderer de documentos y sus pruebas debe validar nuevamente la matriz completa antes de considerarse aceptado.

## Call sites que deben preservarse

| Área | Clases / superficies | Requisitos |
|---|---|---|
| Comandos | `AdminCommand`, `Commands`, `ModCommands` | Localización, placeholders, mensajes privados, mute/canal y broadcast. |
| Moderación | `FilterListener`, filtros | Inspección/sanitización y mensajes de bloqueo; no confundir texto plano de análisis con presentación. |
| Entrada/salida | `JoinListener` | Identidad, placeholders y cosméticos. |
| GUI | `Menus`, `Gui` | Títulos, nombres, lore, navegación y acciones. |
| Auxiliares | `Extras`, `Announcer` | MiniMessage, placeholders, paginación, click/hover. |
| Discord/logs | `DiscordGateway`, `ChatLog` | Enrutamiento jugador/consola, logs y acciones de moderación. |
| API externa | `SourceChatAPI` | Mantener firmas Adventure actuales; API neutral nueva y versionada. |
| Otros | `Items`, `Fx` | Adaptadores para perfiles, ítems, títulos, actionbar y bossbar. |

## Diseño y secuencia

1. Extender el modelo neutral con segmentos tipados y acciones por segmento — completado en primera versión.
2. Implementar renderer Paper del documento neutral y pruebas puras — completado en primera versión; falta equivalencia global.
3. Migrar mensajes simples por grupos pequeños y conservar fallback heredado.
4. Migrar placeholders, privados y nombres dinámicos de jugadores.
5. Migrar moderación, Join/Quit, Discord, anuncios y logs preservando permisos, privacidad y destinatarios.
6. Aislar GUI, ítems, perfiles y efectos detrás de adaptadores.
7. Implementar listener Spigot basado en `AsyncPlayerChatEvent`, compartiendo motor de reglas y política de destinatarios.
8. Validar enable, comandos, reload, chat, filtros, privados, GUI y shutdown en Paper, Purpur y Spigot.

## No regresiones

- No usar `Object` como sustituto del contrato neutral.
- No sombrear Adventure indiscriminadamente ni capturar `LinkageError` general.
- No degradar todo a texto plano en Paper/Purpur.
- No interpretar texto de jugador como markup.
- No perder permisos, privacidad, destinatarios ni rutas a consola.
- No quitar Spigot de CI ni confundir rechazo seguro con soporte.
- No tocar SourceGames ni introducir Velocity, BungeeCord o MySQL.

**Decisión:** mantener PR #51 en Draft. La siguiente etapa debe migrar call sites reales en grupos pequeños; no declarar compatibilidad Spigot hasta tener backend, listener y matriz funcional completa.
