# Auditoría de compatibilidad Spigot — 14 dic 2026

## Resultado reproducible

La matriz `.github/workflows/platform-compatibility.yml` compila el JAR contra Paper API y arranca el mismo artefacto en Paper, Purpur y Spigot 1.21.11.

Ejecución #49255499061, commit `0d9de78931bd4cf85b07aada4262517f29bf48ba`:

- Paper 1.21.11: smoke test correcto; SourceChat inicia, `/sourcechat info` y `/sourcechat reload` responden.
- Purpur 1.21.11: smoke test correcto; SourceChat inicia, `/sourcechat info` y `/sourcechat reload` responden.
- Spigot 1.21.11: fallo real al habilitar SourceChat. El log del servidor registra `NoClassDefFoundError: net/kyori/adventure/text/event/HoverEventSource` desde `SourceChat.onEnable`.

El artefacto de evidencia es `sourcechat-spigot-smoke` (run #49255499061, artifact 16735213309). El fallo no se debe a que Spigot no arranque: Spigot inicia correctamente, pero no proporciona la API Adventure que el plugin presupone.

## Hallazgos de código

1. `pom.xml` compila contra `paper-api` con scope `provided`; por tanto, las clases de Paper/Adventure no se incluyen en el JAR.
2. `ChatListener` importa `io.papermc.paper.event.player.AsyncChatEvent`, evento que no forma parte de Spigot API.
3. El código usa `net.kyori.adventure.text.Component`, MiniMessage, `sendActionBar` y `showTitle` directamente en numerosas rutas. Añadir solamente `adventure-api` al JAR no resuelve el problema: también hay llamadas de API Paper-only y hay que evitar incompatibilidades de identidad de clases entre el Adventure incluido por el servidor Paper y el del plugin.

## Alcance real del port

La incompatibilidad no está aislada en el listener de chat. El inventario confirmado de imports y llamadas muestra que Adventure forma parte de varias capas compartidas:

| Área | Clases confirmadas | Motivo del desacople |
|---|---|---|
| Evento y renderizado del chat | `ChatListener` | `AsyncChatEvent`, `ChatRenderer`, `SignedMessage`, viewers y componentes. Requiere listener Paper separado y evento Spigot equivalente. |
| Moderación | `Filters` | Mensajes `Component`, ActionBar, títulos y pantallas GUI con lore Adventure. |
| Presentación y configuración | `Text`, `Settings` | MiniMessage, placeholders, colores, click/hover y componentes. |
| Inventarios y menús | `Items`, `Menus`, `MailService` | Títulos, nombres y lore de ítems en formato Component; las firmas de Bukkit/Paper no son intercambiables. |
| Eventos de jugador | `JoinListener` | Mensajes y placeholders Adventure durante conexión y desconexión. |

Por tanto, el port debe desacoplar también las firmas de métodos y los objetos de inventario, no limitarse a cambiar `AsyncChatEvent`. Un JAR que simplemente incluya Adventure podría superar la primera carga de clases y fallar después al invocar métodos Paper-only de Bukkit. No se debe intentar resolver esto sombreando librerías sin un backend de plataforma probado.

## Plan técnico requerido antes de declarar soporte Spigot

- Introducir una capa de mensajería interna que no exponga tipos Adventure en firmas públicas compartidas.
- Proveer backend Paper (Adventure/MiniMessage completo) y backend Spigot (conversión segura a legacy/Bungee components para chat, actionbar y títulos).
- Separar el listener de chat Paper (`AsyncChatEvent`) del listener Spigot (`AsyncPlayerChatEvent`) y registrar el adaptador adecuado mediante detección de plataforma, sin cargar clases Paper en Spigot.
- Auditar también APIs Paper-only restantes, incluyendo eventos, inventarios, componentes y scheduler.
- Añadir pruebas unitarias del adaptador y mantener smoke tests reales en Paper, Purpur y Spigot.

## Estado de aceptación

Paper y Purpur tienen evidencia positiva en la ejecución indicada. Spigot **no está soportado todavía** y permanece como bloqueo explícito. No se debe sombrear Adventure sin una capa de compatibilidad ni declarar soporte basándose únicamente en compilación.
