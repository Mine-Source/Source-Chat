# Auditoría de compatibilidad Spigot 1.21.11

**Estado:** bloqueado; no declarar SourceChat compatible con Spigot todavía.  
**Rama auditada:** `feature/sourcemail-2h-stability-lab`  
**HEAD auditado:** `ea044c6721cb8c882b04f3f8b71d0088e45748e7`  
**Ejecución reproducible:** [Platform compatibility #49260682692](https://github.com/Mine-Source/Source-Chat/actions/runs/49260682692)

## Resultado verificado

| Plataforma | Resultado |
|---|---|
| Paper 1.21.11 | Inicio, `/sourcechat info` y `/sourcechat reload` correctos |
| Purpur 1.21.11 | Inicio, `/sourcechat info` y `/sourcechat reload` correctos |
| Spigot 1.21.11 | BuildTools compila el servidor; SourceChat falla durante `onEnable` |

El job de compilación y pruebas Maven también termina correctamente. El job Spigot termina con:

```
Error occurred while enabling SourceChat v4.1.1
java.lang.NoClassDefFoundError: net/kyori/adventure/text/event/HoverEventSource
Caused by: java.lang.ClassNotFoundException: net.kyori.adventure.text.event.HoverEventSource
```

El fallo ocurre cuando `SourceChat.onEnable()` construye `Settings` (`new Settings(this)`), antes de registrar los listeners.

## Causas estructurales confirmadas

1. `pom.xml` compila contra `io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT` con alcance `provided`. El JAR no incorpora una implementación de Adventure para servidores que no la suministran.
2. `Settings` usa tipos Adventure directamente: `Component`, `ClickEvent`, `HoverEvent`, `TextColor`, MiniMessage y resolvers.
3. Adventure está extendido por múltiples módulos; no es un import aislado. Entre los archivos revisados están `Text`, `Commands`, `AdminCommand`, `ChatListener`, `Menus`, `FilterListener`, `JoinListener`, `Names`, `Fx`, `Toast`, `Announcer`, `Motd` y `GameManager`.
4. `ChatListener` depende directamente de `io.papermc.paper.event.player.AsyncChatEvent`, `ChatRenderer`, `SignedMessage` y `Audience`. Ese listener no puede ser el listener común de Spigot.
5. `Fx` utiliza métodos Adventure de `Player` para títulos, action bars y boss bars. Empaquetar únicamente clases Adventure no garantiza que los métodos Paper invocados por bytecode existan en Spigot.
6. `Pics` importa `com.destroystokyo.paper.profile.ProfileProperty` y obtiene la skin mediante `Player.getPlayerProfile().getProperties()`. La extracción de texturas del perfil también debe ir detrás de un adaptador por plataforma; el fallback actual por nombre no elimina el enlace Paper de la clase común.
7. `Items` importa `com.destroystokyo.paper.profile.PlayerProfile` y `ProfileProperty`, crea perfiles mediante `Bukkit.createProfile(...)` y llama `SkullMeta.setPlayerProfile(...)`. Es otra dependencia Paper que debe aislarse detrás de una implementación por plataforma.
8. `Items` invoca `ItemMeta.displayName(Component)` y `ItemMeta.lore(List<Component>)`. Estas sobrecargas Adventure no forman parte del contrato Bukkit/Spigot clásico; el adaptador de ítems debe ofrecer una ruta compatible sin cargar ni enlazar esas firmas en Spigot.

## Plan técnico obligatorio antes de habilitar Spigot

### 1. Separar la salida de componentes

- Crear un servicio de mensajería que acepte `CommandSender` y `Component`.
- Implementar el envío mediante la plataforma Bukkit de Adventure, con ciclo de vida ligado al plugin y cierre en `onDisable`.
- Sustituir llamadas directas `sender.sendMessage(component)` y equivalentes Paper por el servicio.
- Mantener MiniMessage, placeholders, hover y click; no degradar silenciosamente los mensajes interactivos a texto plano.
- Empaquetar y verificar las dependencias de runtime necesarias sin duplicar clases de Adventure en Paper de forma conflictiva.

### 2. Separar el evento de chat por plataforma

- Mantener un listener Paper para `AsyncChatEvent`, renderer, signed message y viewers.
- Añadir un listener Spigot basado en `AsyncPlayerChatEvent`, sin referencias estáticas a clases Paper.
- Seleccionar el listener según la plataforma antes de cargar la clase concreta; no usar imports Paper en el camino común.
- Preservar filtros, cooldowns, canales, mensajes privados, menciones, logs y protección de seguridad. Documentar explícitamente las diferencias inevitables de metadatos de mensajes firmados en Spigot.

### 3. Aislar efectos, perfiles e ítems

- Crear adaptadores para title, action bar y boss bar.
- Extraer la creación de cabezas/texturas a un adaptador: perfil Paper (`PlayerProfile`/`ProfileProperty`) y alternativa Spigot compatible, sin referencias Paper en clases comunes.
- Crear un adaptador de metadatos de ítems para nombres y lore. En Spigot, usar el contrato Bukkit disponible y definir explícitamente cómo se representa el texto; conservar componentes enriquecidos donde la plataforma lo permita.
- Auditar inventarios, metadatos, comandos, eventos y métodos Paper usados en el resto del código.
- Si una función no tiene equivalente seguro en Spigot, desactivarla de forma explícita y explicar la limitación; no dejar que provoque un error de linkage.

### 4. CI y aceptación

- Compilar el artefacto común contra Spigot API cuando la separación lo permita.
- Ejecutar el mismo smoke de inicio, `/sourcechat info` y `/sourcechat reload` en Paper, Purpur y Spigot.
- Añadir pruebas de carga de clases para impedir referencias Paper en el camino Spigot.
- Probar filtros, chat, mensajes privados, menús, componentes interactivos y efectos en los tres servidores.
- Mantener el soporte Spigot como **no verificado** hasta que todas las pruebas anteriores pasen.

## Restricciones de alcance

- Plataformas objetivo: Paper, Spigot y Purpur.
- No añadir Velocity, BungeeCord ni MySQL.
- No modificar SourceGames.
- No fusionar PR sin autorización.
- Las pruebas CI son pruebas automatizadas; no equivalen a validación con jugadores reales.

## Decisión actual

No se aplicó un arreglo parcial de empaquetado porque solo podría ocultar el primer `NoClassDefFoundError` y exponer después llamadas de API Paper inexistentes. La corrección debe realizarse por capas y probarse en servidores reales de CI.
