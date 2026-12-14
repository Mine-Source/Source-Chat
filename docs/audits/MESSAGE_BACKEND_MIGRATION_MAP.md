# SourceChat — mapa de migración del backend de mensajes

**Rama:** `audit/sourcechat-spigot-platform-boundary`  
**Base:** `d7690ce938543acc9ed9d8106b2f6c6e557e36da`  
**Estado:** análisis de call sites; no afirma que exista ya un backend Spigot.

## Hallazgo operativo

No es seguro resolver el fallo actual limitándose a mover `new PaperMessages(this)` detrás de reflexión. El problema es de contrato: los consumidores esperan `Component` y `TagResolver`, y el getter de `SourceChat` devuelve la clase concreta `PaperMessages`. Un renderer legacy que devuelva `String` no puede sustituirlo sin migrar los consumidores.

El recorrido de los call sites confirma que los mensajes se envían mediante sobrecargas Adventure de `CommandSender`/Bukkit, y que algunos flujos mezclan contenido dinámico rico (componentes, click/hover) con mensajes localizados.

## Call sites revisados

| Área | Clases revisadas | Uso que debe preservarse |
|---|---|---|
| Comandos y administración | `AdminCommand`, `Commands`, `ModCommands` | Respuestas localizadas, placeholders, privados, avisos de mute/canal y broadcast. `Commands` inserta componentes de jugador dentro de mensajes privados. |
| Moderación | `FilterListener` | Mensajes de bloqueo, inspección y sanitización de libros/componentes; el serializer plain-text se usa para evaluar contenido, no para presentación. |
| Eventos de entrada/salida | `JoinListener` | Mensajes de entrada/salida con identidad y placeholders; los componentes cosméticos pueden prevalecer sobre los textos configurados. |
| GUI | `Menus` | Títulos, nombres, lore y listas de componentes; los menús usan resolvers y componentes también para navegación. |
| Funciones auxiliares | `Extras`, `Announcer` | Texto MiniMessage configurado, placeholders, paginación con acciones de click y mensajes temporales. |
| Discord | `DiscordGateway` | Respuestas localizadas al jugador y a consola. |
| Auditoría de chat | `ChatLog` | Registros de componentes y botón de eliminación con hover/click. |

Esta tabla es un mapa inicial de los archivos revisados, no un inventario exhaustivo de todas las referencias del repositorio.

## Contrato neutral propuesto

Crear una interfaz compartida sin referencias a Adventure, por ejemplo `MessageService`, con responsabilidades explícitas:

- Resolver idioma y texto configurado desde `Settings.raw(...)`.
- Aceptar argumentos tipados neutrales (texto literal, texto confiable con formato, nombre de jugador y contenido de usuario).
- Entregar mensajes a `CommandSender` mediante la API común de Bukkit.
- Ofrecer una operación separada para mensajes interactivos. Si Spigot no soporta una capacidad, degradarla de forma documentada sin perder el texto principal.
- No exponer `Component`, `TagResolver`, `MiniMessage`, `Audience` ni clases Paper en campos, parámetros o retornos del contrato compartido.

Implementaciones:

- `PaperMessageService`: conserva MiniMessage, componentes, click/hover y el comportamiento actual de Paper/Purpur.
- `SpigotMessageService`: convierte el modelo neutral a texto legacy compatible con Bukkit; click/hover y efectos sin equivalente quedan explícitamente degradados.
- La selección de implementación se realiza en una factoría neutral que inspecciona capacidades sin enlazar clases Paper desde la clase principal.

## Secuencia segura de migración

1. Añadir el contrato neutral y pruebas unitarias de sus argumentos/serialización sin migrar consumidores todavía.
2. Crear el backend Paper y verificar que reproduce exactamente el comportamiento actual.
3. Migrar primero respuestas simples de comandos (sin placeholders de componentes) y ejecutar regresión.
4. Migrar placeholders y mensajes privados, incluyendo el caso de componentes dinámicos de jugador.
5. Migrar moderación, Join/Quit, Discord y anuncios.
6. Migrar GUI, títulos, ítems, perfiles y efectos con degradaciones explícitas para Spigot.
7. Mantener la API pública Adventure actual como puente de compatibilidad versionado; introducir una API neutral nueva sin retirar silenciosamente la anterior.
8. Añadir listener de chat Spigot basado en `AsyncPlayerChatEvent`, conservando motor de reglas, privacidad, destinatarios, canales, ignorados, Discord y logging.
9. Añadir pruebas runtime de enable, comandos, reload, chat público, filtros, privados, menús y shutdown en Paper, Purpur y Spigot.

## Criterios de no-regresión

- No usar `Object` como sustituto del contrato neutral.
- No sombrear Adventure para esconder las referencias Paper.
- No convertir indiscriminadamente componentes a texto plano en Paper/Purpur.
- No perder placeholders escapados, contenido de usuario sin confianza, permisos, destinatarios ni reglas de privacidad.
- No afirmar soporte Spigot hasta que la matriz de runtime esté verde.

## Bloqueo actual

El primer paso de código debe ser el contrato neutral y su prueba, no un cambio aislado en `onEnable`. Mientras los consumidores y la API pública sigan dependiendo de Adventure, evitar la construcción de `PaperMessages` solo desplazaría el error a la primera ruta que use `plugin.messages()`.
