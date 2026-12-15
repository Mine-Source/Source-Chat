# SourceChat — mapa de migración del backend de mensajes

**Rama:** `audit/sourcechat-spigot-platform-boundary`  
**HEAD de código revisado:** `3daa147fcea6deb6c79d51c6bde872b0c04e2d99`  
**Estado:** modelo neutral inicial y renderer Paper implementados. Se migraron 105 respuestas sencillas de comandos; los mensajes complejos y los consumidores Paper restantes todavía requieren migración. No existe soporte funcional Spigot.

## Implementado

- `MessageRequest`: request inmutable con argumentos `LITERAL`, `TRUSTED_MARKUP` y `UNTRUSTED_TEXT`.
- `MessageService`: contrato común Bukkit sin tipos Adventure/Paper en firmas.
- `MessageDocument` y `MessageSegment`: segmentos inmutables y ordenados para texto literal, placeholders tipados, identidad de jugador y acciones asociadas al segmento concreto.
- `PaperMessageService`: renderiza documentos neutrales, interpreta solo markup explícitamente confiable y aplica click/hover al segmento correspondiente.
- Pruebas unitarias para inmutabilidad, confianza, identidad, acciones y renderizado Paper sin servidor activo.
- Migración de 105 respuestas sencillas en `AdminCommand` (37), `Commands` (22), `ModCommands` (26), `Announcer` (14) y `Extras` (6) al contrato neutral.
- Guard previo al bootstrap que rechaza Spigot sin Adventure de forma limpia.

## Pendiente

- Las rutas con placeholders complejos, componentes dinámicos, paginación y acciones todavía usan `PaperMessages`, `Component` y `TagResolver`.
- No se ha demostrado equivalencia del renderer neutral con todos los mensajes heredados.
- No hay `SpigotMessageService` ni listener Spigot funcional.
- GUI, títulos, actionbar, bossbar, perfiles, metadatos de ítems y API pública Adventure requieren adaptadores/versionado.
- No hay aceptación manual con clientes reales.

## Validación del código

- HEAD `342f03d`: Build & Release #49465486317 pasó build, pruebas y smoke Paper.
- HEAD `3daa147`: Build & Release #49465808365 pasó build y pruebas; smoke Paper estaba en ejecución al redactar esta revisión.
- La matriz multiplataforma y el laboratorio de preproducción del HEAD actual están pendientes/en cola. No se atribuyen al HEAD actual los resultados de commits anteriores.
- Los smoke Spigot anteriores validan rechazo seguro por falta de Adventure, no enable ni comandos funcionales.

## Call sites por migrar

| Área | Clases / superficies | Requisitos |
|---|---|---|
| Comandos | Rutas complejas en `AdminCommand`, `Commands`, `ModCommands`, `Announcer`, `Extras` | Placeholders tipados, identidad visual, mensajes privados y componentes dinámicos. |
| Moderación | `FilterListener`, filtros | Bloqueos, inspección/sanitización; separar análisis de presentación. |
| Entrada/salida | `JoinListener` | Identidad, placeholders, cosméticos y evento público. |
| GUI | `Menus`, `Gui` | Títulos, nombres, lore, navegación y acciones. |
| Discord/logs | `DiscordGateway`, `ChatLog` | Enrutamiento jugador/consola, logs y acciones. |
| API externa | `SourceChatAPI` | Mantener firmas Adventure actuales y añadir API neutral versionada. |
| Otros | `Items`, `Fx` | Adaptadores de perfiles, ítems, títulos, actionbar y bossbar. |

## Secuencia segura

1. Extender el modelo neutral con segmentos y acciones por segmento — primera versión completada.
2. Implementar renderer Paper y pruebas puras — primera versión completada; equivalencia global pendiente.
3. Migrar respuestas sencillas de comandos — 105 call sites migrados.
4. Migrar placeholders, mensajes privados y nombres dinámicos.
5. Migrar moderación, Join/Quit, Discord, anuncios y logs preservando permisos, privacidad y destinatarios.
6. Aislar GUI, ítems, perfiles y efectos.
7. Implementar listener Spigot con `AsyncPlayerChatEvent`, compartiendo reglas y destinatarios.
8. Validar enable, comandos, reload, chat, filtros, privados, GUI y shutdown en Paper, Purpur y Spigot.

## No regresiones

- No usar `Object` como sustituto del contrato neutral.
- No sombrear Adventure indiscriminadamente ni capturar `LinkageError` general.
- No degradar todo a texto plano en Paper/Purpur.
- No interpretar texto de jugador como markup.
- No perder permisos, privacidad, destinatarios ni rutas a consola.
- No quitar Spigot de CI ni confundir rechazo seguro con soporte.
- No tocar SourceGames ni introducir Velocity, BungeeCord o MySQL.

**Decisión:** mantener PR #51 en Draft. El siguiente hito es migrar los mensajes complejos y demostrar equivalencia Paper/Purpur antes de implementar el backend y listener Spigot.
