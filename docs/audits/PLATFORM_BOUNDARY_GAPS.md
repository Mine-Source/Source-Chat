# SourceChat — inventario de acoplamiento de plataforma

**Rama:** `audit/sourcechat-spigot-platform-boundary`  
**Base de código inspeccionada:** commit `50480d7c90580454cc98bb379de2fe9bb5cbb018`  
**Estado:** inventario estático complementado con prueba runtime; no es una corrección ni una certificación de compatibilidad.

## Resultado clave

El límite de plataforma actual es incompleto. `SourceChat.java` carga `PaperChatListener` reflectivamente, pero clases compartidas todavía enlazan directamente Adventure y APIs Paper. La extracción del renderizado desde `Settings` a `PaperMessages` no elimina el acoplamiento: `SourceChat.onEnable()` construye directamente ese renderer.

La prueba runtime del commit indicado confirma el bloqueo: Spigot 1.21.11 compila y arranca el servidor, pero SourceChat falla al habilitarse con `NoClassDefFoundError: net/kyori/adventure/text/ComponentLike` en `SourceChat.onEnable` línea 77, al ejecutar `new PaperMessages(this)`. Paper y Purpur pasan su smoke test en el mismo workflow. El build Maven informa 183 pruebas correctas.

## Referencias verificadas en el código

| Clase | Acoplamiento observado | Riesgo |
|---|---|---|
| `Settings.java` | Se eliminaron los tipos Adventure del runtime contract de la clase; conserva texto crudo mediante `raw(...)`. | Progreso real, pero no neutraliza a sus consumidores ni al renderer. |
| `PaperMessages.java` | Métodos retornan `Component` y aceptan `TagResolver`; usa `Text.MM`. | La clase no puede ser parte del arranque común en Spigot sin una frontera real; su creación directa ya reproduce el error. |
| `SourceChat.java` | Campo y getter concretos `PaperMessages`; inicialización directa en `onEnable`. | El tipo y la construcción del renderer Paper siguen expuestos a la clase principal. |
| `PaperMessageService.java` | Implementa el contrato neutral, pero aún no se conecta ni se instancia desde `SourceChat`. | No es todavía un backend operativo ni sustituye a `PaperMessages`. |
| `MessageService.java` / `MessageRequest.java` | Contrato y datos neutrales sin tipos Adventure/Paper. | Buen primer corte; ningún consumidor principal se ha migrado aún al contrato. |
| `Text.java` | API de utilidades con `Component`, MiniMessage y TagResolver. | Dependencia transversal; cambiar solo el listener no evita la resolución de clases. |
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

**Conclusión:** el contrato neutral ya está escrito y probado, pero todavía no está conectado al plugin. El próximo cambio de código debe empezar por separar el arranque y migrar los call sites en grupos pequeños; no se debe ocultar el fallo de Spigot mediante una captura de `LinkageError` ni por sombreado indiscriminado de Adventure.

## Nueva evidencia del guard de runtime (HEAD f5a4619)

El arranque ahora comprueba `net.kyori.adventure.text.ComponentLike` antes de inicializar módulos, registrar servicios o listeners. En Spigot 1.21.11 el plugin se desactiva explícitamente y no produce el error de enlace original. El smoke sigue correctamente en **fallo** porque `sourcechat info` no puede ejecutarse con el plugin desactivado. Paper y Purpur pasan; Build & Release pasa. Esto solo evita un estado parcialmente inicializado: no aporta backend de mensajería, listener ni compatibilidad funcional Spigot. No retirar la plataforma de CI ni cambiar el resultado a éxito hasta completar los adaptadores y pruebas funcionales.


## Actualización de validación — HEAD bc96035

Se extrajo la detección del runtime a `PlatformRuntime`, con pruebas para presencia, ausencia y enlace roto de Adventure. Build & Release [49298444030](https://github.com/Mine-Source/Source-Chat/actions/runs/49298444030) pasa, incluyendo Maven verify. La matriz [49298444037](https://github.com/Mine-Source/Source-Chat/actions/runs/49298444037) confirma Paper y Purpur correctos y Spigot fallido por desactivación preventiva. La integración/preproducción [49298443943](https://github.com/Mine-Source/Source-Chat/actions/runs/49298443943) continúa ejecutando la prueba larga de estabilidad Paper. El límite de plataforma sigue incompleto; no hay soporte Spigot funcional.


## Evidencia de CI — HEAD d249f1a (14-12-2026)

- Build & Release [49306743024](https://github.com/Mine-Source/Source-Chat/actions/runs/49306743024): correcto; incluye la prueba de regresión que exige ejecutar el guard antes de efectos secundarios y de construir el renderer Paper.
- Platform compatibility [49306743036](https://github.com/Mine-Source/Source-Chat/actions/runs/49306743036): Paper y Purpur correctos; Spigot sigue fallando deliberadamente en el smoke de comandos. El log muestra que el guard detecta que falta Adventure, emite el mensaje de requisito Paper/Purpur y desactiva SourceChat; el comando falla después porque el plugin está desactivado. No reaparece el NoClassDefFoundError original durante el bootstrap.
- Preproduction lab [49298443943](https://github.com/Mine-Source/Source-Chat/actions/runs/49298443943) continúa en ejecución; no se considera aceptado hasta que finalice.

La frontera sigue incompleta: el guard evita un arranque parcial, pero no implementa mensajería, listener ni funciones compartidas en Spigot.
