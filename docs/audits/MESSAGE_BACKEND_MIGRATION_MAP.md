# SourceChat — mapa de migración del backend de mensajes

**Rama:** `audit/sourcechat-spigot-platform-boundary`  
**HEAD auditado:** `1db9f84d3cfb0cf3025b73ca32167da9ec1b19fc`  
**Estado:** contrato neutral inicial implementado y conectado al bootstrap Paper, pero todavía no adoptado por los consumidores. El plugin aún no ofrece compatibilidad funcional Spigot.

## Estado verificado

- `MessageRequest`: request inmutable con argumentos tipados `LITERAL`, `TRUSTED_MARKUP` y `UNTRUSTED_TEXT`.
- `MessageService`: contrato Bukkit común sin tipos Adventure/Paper en sus firmas; soporta envío, texto plano y una interacción por mensaje.
- `PaperMessageService`: backend inicial Paper que usa MiniMessage y conserva texto no confiable como texto literal.
- `SourceChat`: instancia `PaperMessageService` después del guard de Adventure y conserva `PaperMessages` para los consumidores heredados.
- Pruebas unitarias y de arquitectura cubren inmutabilidad, nombres/duplicados, clasificación de argumentos, neutralidad de firmas y validación de URLs HTTP(S).
- `PlatformRuntime`: comprueba Adventure antes de efectos secundarios del bootstrap.

## Lo que NO está implementado

- Los consumidores principales siguen usando `plugin.messages()`; el renderer heredado expone `Component` y `TagResolver`.
- `PaperMessageService` todavía no sustituye esos call sites y no tiene equivalencia demostrada para todos los formatos existentes.
- El contrato aún no representa segmentos ordenados con acciones asociadas a cada segmento ni componentes dinámicos de jugador.
- No existe `SpigotMessageService` ni listener de chat Spigot funcional.
- GUI, metadatos de ítems, perfiles, títulos, actionbar, bossbar y la API pública Adventure requieren fronteras propias.

## Evidencia CI para HEAD actual

- [Build & Release #1925](https://github.com/Mine-Source/Source-Chat/actions/runs/49315442567): **success**; build, tests y smoke Paper.
- [Platform compatibility #130](https://github.com/Mine-Source/Source-Chat/actions/runs/49315442417): **success**; build y smoke Paper, Purpur y Spigot.
  - En Spigot, el resultado exitoso valida el rechazo temprano y limpio por falta de Adventure; **no** valida enable ni comandos funcionales.
- [Preproduction integration lab #230](https://github.com/Mine-Source/Source-Chat/actions/runs/49315442518): **success**; job `paper-integrations-and-load`.
  - Este laboratorio no sustituye pruebas manuales con clientes reales ni certifica compatibilidad Spigot.

## Call sites y comportamiento que debe preservarse

| Área | Clases / superficies | Requisitos |
|---|---|---|
| Comandos y administración | `AdminCommand`, `Commands`, `ModCommands` | Mensajes localizados, placeholders, privados, mute/canal, broadcast y destinatarios correctos. |
| Moderación | `FilterListener`, filtros | Bloqueos, inspección/sanitización de libros y componentes; separar serialización de moderación de presentación. |
| Entrada/salida | `JoinListener` | Identidad, placeholders, cosméticos y visibilidad configurada. |
| GUI | `Menus`, `Gui` | Títulos, nombres, lore, navegación y acciones; fallback explícito en Spigot. |
| Auxiliares | `Extras`, `Announcer` | MiniMessage, placeholders, paginación, click/hover y mensajes temporales. |
| Discord y auditoría | `DiscordGateway`, `ChatLog` | Rutas a jugador/consola, logs y acciones de moderación. |
| API externa | `SourceChatAPI` | Mantener compatibilidad de las firmas Adventure actuales; cualquier API neutral debe ser nueva y versionada. |
| Otros acoplamientos | `Items`, `Fx`, perfiles | Adaptadores de plataforma para metadatos, perfiles, títulos, actionbar y bossbar. |

## Diseño objetivo

1. Modelo neutral compuesto por segmentos tipados: texto literal/no confiable, markup confiable, placeholders y contenido dinámico de jugador representado sin exponer Adventure.
2. Acciones interactivas asociadas a segmentos concretos, con resultado explícito cuando un backend no soporte click/hover.
3. Backend Paper/Purpur que preserve MiniMessage y el comportamiento rico actual.
4. Backend Spigot basado en Bukkit/legacy que degrade solo las capacidades no disponibles, sin descartar el mensaje base.
5. Selección de adaptador sin resolver clases Paper en el arranque compartido.
6. Puente compatible para `SourceChatAPI`; no retirar ni cambiar silenciosamente métodos públicos.

## Secuencia segura

1. Diseñar el modelo de segmentos y acciones; añadir pruebas puras de validación, orden, límites y datos no confiables.
2. Implementar renderizado Paper del nuevo modelo y pruebas de equivalencia frente a `PaperMessages`.
3. Migrar mensajes sencillos de comandos en grupos pequeños, manteniendo el renderer antiguo disponible.
4. Migrar placeholders, privados y nombres/componentes dinámicos de jugadores.
5. Migrar moderación, Join/Quit, Discord, anuncios y logs con pruebas de permisos, privacidad y destinatarios.
6. Separar GUI, ítems, perfiles y efectos mediante adaptadores Paper/Spigot.
7. Implementar listener Spigot con `AsyncPlayerChatEvent`, compartiendo reglas y política de destinatarios; documentar diferencias de chat firmado/renderizado.
8. Ejecutar la matriz funcional completa en Paper, Purpur y Spigot antes de declarar soporte.

## No regresiones obligatorias

- No usar `Object` como sustituto del modelo neutral.
- No sombrear Adventure indiscriminadamente ni esconder fallos con capturas generales de `LinkageError`.
- No convertir todo a texto plano en Paper/Purpur.
- No perder escape de placeholders, seguridad del texto de usuario, permisos, privacidad, destinatarios o comportamiento de consola.
- No quitar Spigot de CI ni llamar “compatibilidad” a un rechazo seguro.
- No modificar SourceGames ni introducir Velocity, BungeeCord o MySQL en esta tarea.

## Aceptación pendiente

El CI actual prueba build, tests, arranque Paper/Purpur, rechazo temprano Spigot y un laboratorio Paper. No prueba todavía el flujo completo de mensajes con jugadores reales ni un SourceChat habilitado en Spigot. El PR debe permanecer Draft hasta que los adaptadores y pruebas funcionales estén implementados.
