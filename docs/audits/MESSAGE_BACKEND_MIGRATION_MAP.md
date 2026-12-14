# SourceChat — mapa de migración del backend de mensajes

**Rama:** audit/sourcechat-spigot-platform-boundary  
**Última revisión:** commit 50480d7c90580454cc98bb379de2fe9bb5cbb018 más auditoría runtime del 14-12-2026.  
**Estado:** contrato neutral implementado y probado; backend Paper neutral y backend Spigot aún no están conectados al arranque ni a los consumidores existentes.

## Estado real del código

Ya existen:
- MessageRequest: request inmutable con argumentos tipados LITERAL, TRUSTED_MARKUP y UNTRUSTED_TEXT.
- MessageService: contrato Bukkit común sin tipos Adventure/Paper en firmas; declara envío normal, texto plano y envío interactivo con resultado explícito.
- PaperMessageService: implementación inicial Paper-only del contrato.
- Tests unitarios y de arquitectura para los contratos y sus validaciones.

Todavía falta:
- SourceChat no tiene un campo MessageService, no selecciona backend por plataforma y no instancia PaperMessageService.
- Los consumidores principales siguen usando plugin.messages(), cuyo getter devuelve PaperMessages y cuyos métodos exponen Component y TagResolver.
- PaperMessageService solo maneja argumentos string y una interacción aplicada al mensaje completo; no cubre todos los componentes dinámicos, botones por segmento, menús y formatos ricos actuales.
- No existe SpigotMessageService ni listener de chat Spigot funcional.

## Hallazgo operativo

En commit 50480d7c90580454cc98bb379de2fe9bb5cbb018, el smoke runtime de Spigot 1.21.11 falla en SourceChat.onEnable(SourceChat.java:77) con:

```text
NoClassDefFoundError: net/kyori/adventure/text/ComponentLike
at dev.minesource.sourcechat.SourceChat.onEnable(SourceChat.java:77)
```

La línea que dispara el error es new PaperMessages(this). Paper y Purpur pasan sus smoke tests. Maven build/tests pasan (183 tests). Evidencia: [Platform compatibility run #49282325965](https://github.com/Mine-Source/Source-Chat/actions/runs/49282325965).

No es seguro resolverlo moviendo esa construcción detrás de reflexión: el resto de consumidores siguen exigiendo Component/TagResolver, por lo que el fallo solo se desplazaría a la primera ruta que invoque plugin.messages().

## Call sites y comportamiento que debe preservarse

| Área | Clases revisadas | Uso que debe preservarse |
|---|---|---|
| Comandos y administración | AdminCommand, Commands, ModCommands | Respuestas localizadas, placeholders, privados, avisos de mute/canal y broadcast. Commands inserta componentes dinámicos de jugador dentro de mensajes privados. |
| Moderación | FilterListener | Mensajes de bloqueo, inspección y sanitización de libros/componentes; el serializer plain-text se usa para evaluar contenido, no para presentación. |
| Eventos de entrada/salida | JoinListener | Mensajes de entrada/salida con identidad y placeholders; los componentes cosméticos pueden prevalecer sobre los textos configurados. |
| GUI | Menus | Títulos, nombres, lore y listas de componentes; los menús usan resolvers y componentes también para navegación. |
| Funciones auxiliares | Extras, Announcer | Texto MiniMessage configurado, placeholders, paginación con acciones de click y mensajes temporales. |
| Discord | DiscordGateway | Respuestas localizadas al jugador y a consola. |
| Auditoría de chat | ChatLog | Registros de componentes y botón de eliminación con hover/click. |

La lista es un mapa de call sites revisados, no un inventario exhaustivo de cada referencia del repositorio.

## Diseño objetivo

- **Modelo neutral de mensaje:** segmentos tipados, no una única cadena. Debe representar texto no confiable, markup confiable, placeholders, componentes de jugador y acciones interactivas asociadas a segmentos concretos.
- **Backend Paper/Purpur:** conserva MiniMessage, componentes, click/hover y comportamiento actual.
- **Backend Spigot:** convierte el modelo neutral a texto legacy/Bukkit. Click/hover y capacidades sin equivalente deben degradarse explícitamente, sin perder el mensaje base.
- **Selección de plataforma:** factoría/bootstrap que no enlace clases Paper desde firmas ni inicialización compartida.
- **API externa:** mantener SourceChatAPI Adventure actual como puente compatible; introducir una API neutral versionada sin retirar silenciosamente la existente.

## Secuencia segura

1. Ampliar el modelo neutral para segmentos, placeholders y acciones por segmento; probarlo sin Bukkit runtime.
2. Completar el backend Paper hasta cubrir los casos existentes y comparar su salida con el renderer actual.
3. Migrar respuestas simples de comandos por grupos pequeños y reemplazar sus call sites con el contrato neutral.
4. Migrar placeholders, mensajes privados y componentes dinámicos de jugadores.
5. Migrar moderación, Join/Quit, Discord, anuncios y logs, preservando destinatarios y permisos.
6. Migrar GUI, ítems, perfiles y efectos con backends separados y fallbacks documentados.
7. Introducir el listener Spigot basado en AsyncPlayerChatEvent, compartiendo el motor de reglas y privacidad.
8. Mantener la API pública Adventure como puente de compatibilidad y probar integraciones.
9. Ejecutar enable, comandos, reload, chat público, filtros, privados, menús y shutdown en Paper, Purpur y Spigot.

## Criterios de no-regresión

- No usar Object como sustituto del contrato neutral.
- No sombrear Adventure para esconder las referencias Paper.
- No convertir indiscriminadamente componentes a texto plano en Paper/Purpur.
- No perder placeholders escapados, contenido de usuario sin confianza, permisos, destinatarios ni reglas de privacidad.
- No declarar soporte Spigot hasta que la matriz runtime completa esté verde.
- No tocar SourceGames ni introducir Velocity, BungeeCord o MySQL en este trabajo.