# SourceChat — inventario de acoplamiento de plataforma

**Rama:** `audit/sourcechat-spigot-platform-boundary`  
**Base de código inspeccionada:** commit `1a390c9b746ed5e41ca9258e69e4868afe69170c`  
**Estado:** inventario estático; no es una corrección ni una certificación de compatibilidad.

## Resultado clave

El límite de plataforma actual es incompleto. `SourceChat.java` carga `PaperChatListener` reflectivamente, pero clases compartidas todavía enlazan directamente Adventure y APIs Paper. Además, el test `PlatformBoundaryTest` solo vigila imports Paper y permite explícitamente `Items.java`; no detecta firmas Bukkit que usan tipos Adventure ni llamadas a métodos Paper-only.

## Referencias verificadas en el código

| Clase | Acoplamiento observado | Riesgo |
|---|---|---|
| `Settings.java` | `Component`, `ClickEvent`, `HoverEvent`, `TextColor`, MiniMessage y resolvers; `Custom` contiene un `Component`. | La configuración y los tipos internos enlazan Adventure antes de iniciar los módulos. |
| `Text.java` | API pública de utilidades con `Component`, MiniMessage y TagResolver. | Es una dependencia transversal; cambiar solo el listener no evita la resolución de clases. |
| `Gui.java` | Constructor recibe `Component title` y llama `Bukkit.createInventory(holder, type, title)`. | La firma y sobrecarga no forman una frontera común segura para Spigot. |
| `PaperChatListener.java` | `AsyncChatEvent`, `ChatRenderer`, `SignedMessage`, `Audience` y componentes Adventure. | Debe seguir siendo un adaptador Paper aislado; hace falta un listener Spigot distinto. |
| `Items.java` | Imports `com.destroystokyo.paper.profile.PlayerProfile`, `ProfileProperty`, `Component`; usa `ItemMeta.displayName(Component)` y `ItemMeta.lore(List<Component>)`. | No está aislada: el test actual la incluye en una allowlist de excepciones, pero la clase común aún enlaza las APIs. |
| `Fx.java` | `BossBar`, `Title`, `Player.showTitle` y `Player.sendActionBar`. | Efectos visuales necesitan backend por plataforma y fallback explícito. |
| `SourceChatAPI.java` | La API pública expone `Component` y entrega con `viewer.sendMessage(message)`. | Integraciones de terceros pueden depender de Adventure; no se debe cambiar esta firma de forma incompatible. Requiere estrategia de versionado/compatibilidad. |
| `JoinListener.java` | Componentes Adventure enviados directamente a jugadores. | Mensajes de entrada/salida también pasan por el backend de mensajería. |
| `FilterListener.java` | Componentes Adventure en mensajes de denegación y avisos de moderación. | Moderación debe conservar formato y destinatarios al cambiar el transporte. |

## Correcciones necesarias al diseño

1. **Mensajería:** crear un contrato de salida que acepte un modelo interno de texto o un objeto de mensaje independiente de Adventure. Mantener un puente de compatibilidad para la API pública existente; no romper `SourceChatAPI` silenciosamente.
2. **Texto y formato:** separar el parser MiniMessage del modelo interno. Paper puede conservar componentes ricos; Spigot debe convertir con reglas explícitas a un formato soportado. Click/hover solo se deben ofrecer cuando el backend los soporte.
3. **Inventarios:** aislar título de inventario, nombre/lore de ítems y perfiles de cabeza en un servicio de plataforma. No dejar `Items.java` en la allowlist como si eso constituyera aislamiento.
4. **Efectos:** encapsular títulos, actionbar y bossbar con implementaciones Paper y Spigot. La ausencia de bossbar equivalente debe manejarse explícitamente.
5. **Chat entrante:** compartir el motor de reglas y destinatarios; separar únicamente los adaptadores de evento Paper y Spigot. En Spigot documentar que no se conserva la misma semántica de mensajes firmados ni renderer por destinatario de Paper.
6. **API externa:** conservar las firmas actuales durante una transición versionada, o añadir API neutral nueva y marcar la antigua como Paper/Adventure-specific. No retirar el método actual en un cambio interno.
7. **CI:** compilar la ruta compartida contra Spigot API, y probar en Paper/Purpur/Spigot el arranque, reload, chat público, filtros, canales restringidos, ignorados, mensajes privados, menús, títulos y shutdown.

## Orden de implementación recomendado

- Fase A: definir contratos neutrales y pruebas unitarias de conversión de texto; no cambiar aún consumidores.
- Fase B: implementar y probar backend Paper manteniendo comportamiento actual.
- Fase C: migrar consumidores compartidos por grupos pequeños (mensajes básicos, moderación, GUI/items, efectos), con tests de regresión por grupo.
- Fase D: introducir listener Spigot y probar reglas de privacidad/destinatarios con clientes automatizados.
- Fase E: quitar excepciones de `PlatformBoundaryTest`, ampliar el guard para firmas y llamadas, y ejecutar la matriz completa.

## No hacer

- No añadir Adventure sombreado como solución global sin probar identidad de clases y firmas Paper-only.
- No quitar Spigot de la matriz para hacer verde CI.
- No afirmar soporte Spigot basándose solo en que el JAR compila o habilita.
- No modificar SourceGames ni introducir Velocity, BungeeCord o MySQL en este trabajo.

**Conclusión:** el primer aislamiento del listener Paper es útil, pero el camino común sigue contaminado por Adventure/Paper en configuración, utilidades, inventarios, efectos, listeners y API pública. El port debe hacerse por capas y con compatibilidad de API explícita.
