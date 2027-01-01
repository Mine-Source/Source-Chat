# Auditoría de compatibilidad Spigot — 14 dic 2026

## Resultado reproducible

La matriz `.github/workflows/platform-compatibility.yml` compila el JAR contra Paper API y arranca el mismo artefacto en Paper, Purpur y Spigot 1.21.11.

Ejecución #49255499061, commit `0d9de78931bd4cf85b07aada4262517f29bf48ba`:

- Paper 1.21.11: smoke test correcto; SourceChat inicia, `/sourcechat info` y `/sourcechat reload` responden.
- Purpur 1.21.11: smoke test correcto; SourceChat inicia, `/sourcechat info` y `/sourcechat reload` responden.
- Spigot 1.21.11: fallo real al habilitar SourceChat. El log del servidor registra `NoClassDefFoundError: net/kyori/adventure/text/event/HoverEventSource` desde `SourceChat.onEnable`.

El artefacto de evidencia es `sourcechat-spigot-smoke` (run #49255499061, artifact 16735213309). El fallo no se debe a que Spigot no arranque: Spigot inicia correctamente, pero no proporciona la API Adventure que el plugin presupone.

## Revalidación posterior — run #49258655440

Commit probado: `b1e10290fce982748b941180c6a9c7c5f05c1804`.

- Paper 1.21.11: smoke test correcto.
- Purpur 1.21.11: smoke test correcto.
- Spigot 1.21.11: BuildTools terminó y el servidor arrancó, pero SourceChat volvió a fallar al habilitarse.
- El registro confirma de nuevo `NoClassDefFoundError: net/kyori/adventure/text/event/HoverEventSource`, antes de que los comandos del plugin puedan responder.
- Artifact de diagnóstico actualizado: [sourcechat-spigot-smoke — 16737092467](https://github.com/Mine-Source/Source-Chat/actions/runs/49258655440/artifacts/16737092467).

La mejora reciente de CI ya imprime el registro del servidor cuando falla una aserción, por lo que el diagnóstico dejó de depender de inferirlo a partir del código de salida. El problema de runtime sigue sin corregirse; no se ha cambiado el estado de aceptación de Spigot.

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

## Revalidación — run #49260682692 (commit c77fb097c4d5b39f7c4d1b8b3f8eae410aaef6e2)

La ejecución más reciente confirma que el reintento de BuildTools evita que un 429 transitorio de Maven Central sea el motivo inmediato del fallo: BuildTools llegó a producir Spigot y el servidor Spigot arrancó. El resultado de la matriz fue:

- Build y tests: correcto.
- Paper 1.21.11: smoke correcto.
- Purpur 1.21.11: smoke correcto.
- Spigot 1.21.11: fallo al habilitar SourceChat por `NoClassDefFoundError: net/kyori/adventure/text/event/HoverEventSource`.

Ejecución: [#49260682692](https://github.com/Mine-Source/Source-Chat/actions/runs/49260682692).

El reintento de BuildTools queda validado como resiliencia de CI, no como solución de compatibilidad. La siguiente implementación debe separar la capa común Bukkit de los adaptadores de chat/presentación por plataforma. No se debe añadir Adventure sombreado como parche aislado: el JAR también enlaza eventos Paper-only y métodos de presentación/inventario con tipos Adventure. Hasta que exista un backend Spigot completo y pase smoke de chat funcional, Spigot continúa no soportado.

## Inventario de acoplamiento — revisión de código posterior a c77fb097

La revisión estática del código confirma que el fallo no se resuelve únicamente empaquetando Adventure:

1. `ChatListener` importa `io.papermc.paper.event.player.AsyncChatEvent` y `io.papermc.paper.chat.ChatRenderer`. También consume `SignedMessage`, `Audience`, modifica `message`, `renderer` y los `viewers`. Este archivo concentra el acoplamiento del pipeline de chat al modelo Paper.
2. `Component` de Adventure cruza varias capas del plugin: API pública (`SourceChatAPI`), formato y utilidades (`Text`), GUI (`Gui`, `Menus`), objetos (`Items`) y comandos/moderación (`Commands`, `ModCommands`, `FilterListener`). Spigot no debe recibir llamadas Paper-only de envío de componentes a través de esas capas.
3. El pipeline de chat también usa metadatos de mensaje firmado y renderer por destinatario. Un reemplazo con `AsyncPlayerChatEvent` no puede prometer equivalencia de firma, decoración por viewer ni semántica de chat moderna. La implementación Spigot deberá documentar esta diferencia sin debilitar filtros, canales, privacidad ni restricciones de destinatarios.
4. La matriz actual solo verifica enable, `/sourcechat info` y `/sourcechat reload`; todavía no verifica envío, renderizado, filtros, canales ni mensajes privados con un cliente conectado. Por tanto, incluso un smoke verde de arranque no bastará para certificar compatibilidad funcional.

### Diseño requerido antes de declarar Spigot compatible

- Extraer un contrato pequeño de plataforma para registro/recepción de chat y envío de componentes.
- Mantener el adaptador Paper aislado en clases que no se carguen en Spigot (carga por nombre/reflexión o módulos separados); no basta con una rama `if` si el verificador de clases resuelve tipos Paper al cargar la clase.
- Implementar el adaptador Spigot con APIs Bukkit/Spigot presentes en el servidor y una serialización explícita de componentes compatible; definir con claridad qué capacidades visuales no existen en Spigot.
- Mantener el modelo interno de filtros, canales, destinatarios, ignorados, privacidad, Discord y registro independiente del evento de plataforma.
- Añadir pruebas unitarias del contrato y pruebas de integración con un cliente automatizado para chat público, canal restringido, mensaje bloqueado, jugador ignorado y mensaje privado.
- Añadir un guard de arquitectura que impida nuevas referencias Paper fuera del adaptador Paper una vez extraído.

**Estado:** este inventario es análisis estático, no implementación ni prueba de compatibilidad. Paper/Purpur siguen siendo los únicos targets confirmados. Spigot continúa experimental/no soportado hasta completar todas las fases y la matriz funcional.

## Primer aislamiento de API Paper — perfiles de skin

En la rama de laboratorio se ha extraído el acceso a ProfileProperty desde Pics hacia PaperSkinProfile:

- Pics ya no importa ni enlaza estáticamente com.destroystokyo.paper.profile.ProfileProperty.
- El puente PaperSkinProfile se carga por nombre y expone una entrada pública reflectiva. Si la clase/API no existe en el servidor, el renderizador de imágenes continúa con el proveedor de skin por nombre configurado.
- El guard arquitectónico mueve la excepción de Pics.java a PaperSkinProfile.java y comprueba que no queden excepciones obsoletas en la lista.
- Esto desacopla solamente la consulta opcional de skins. No corrige el evento Paper de ChatListener, las dependencias Adventure compartidas ni las llamadas de presentación/inventario descritas arriba.

**Validación pendiente:** el cambio está en CI; hasta que el mismo JAR pase arranque en Spigot y se pruebe el fallback de skins, esto es una mejora de aislamiento, no evidencia de soporte Spigot.

## Segundo aislamiento — carga reflectiva del adaptador de chat Paper

En la rama de laboratorio, el listener que consume `AsyncChatEvent` y `ChatRenderer` se movió a `PaperChatListener.java`. El punto de entrada `SourceChat` ya no instancia esa clase directamente: intenta cargarla por nombre y registra el objeto como `Listener` solo si el runtime puede resolver sus tipos.

- El guard de arquitectura ahora identifica `PaperChatListener.java` como la frontera del evento Paper.
- Una prueba verifica que `SourceChat` use carga reflectiva y no instanciación estática del adaptador.
- Si el adaptador Paper no puede cargarse, el plugin registra un error explícito y avisa que el chat de jugadores no estará disponible.
- **No existe todavía un adaptador Spigot de chat.** Este cambio evita que la clase principal resuelva anticipadamente el tipo Paper, pero no convierte el pipeline en compatible con Spigot ni sustituye Adventure, Items o las demás APIs Paper-only.

**Validación pendiente:** ejecutar Build & Release y la matriz Paper/Purpur/Spigot sobre este commit. Aunque el arranque Spigot superase esta frontera, seguiría siendo necesario implementar el backend Spigot y probar chat funcional antes de declarar soporte.


## Estado actualizado — 15 de diciembre de 2026

- HEAD de rama: `b09b037`; último commit con cambios de código: `b09b037`.

- HEAD actual: `94ae4d9`; último commit con cambios de código: `71066cc`.
- Build & Release de `b09b037`: correcto, 203 pruebas sin fallos, errores ni omitidas; smoke Paper correcto.
- La matriz de `b09b037` pasó Paper y Purpur; Spigot continúa en BuildTools. La matriz completa anterior de `71066cc` pasó el rechazo seguro preventivo.
- La matriz de `71066cc` terminó correctamente: Paper/Purpur funcionales en smoke y Spigot compila y pasa el rechazo seguro preventivo. La última matriz completa en `e27d75c` confirmó Paper/Purpur correctos y rechazo preventivo seguro en Spigot.
- **Spigot no está soportado funcionalmente.** El plugin todavía se desactiva cuando falta Adventure; no existe aún SpigotMessageService ni listener AsyncPlayerChatEvent funcional.
- Avances de frontera: MessageService, MessageRequest tipado, MessageDocument, SourceChatPlatformAPI v1 sin Adventure/Paper, ChannelDelivery compartido, contrato neutral de actionbar y 258 entregas neutrales en 18 clases. El inventario estático aún encuentra imports Adventure en 37 clases y usos de métodos Paper en renderer, chat, GUI, ítems, efectos y MOTD.
- Laboratorio prolongado completado en HEAD `2e627f2`, run [49481595639](https://github.com/Mine-Source/Source-Chat/actions/runs/49481595639): dos horas, ocho clientes offline, 10.290 mensajes, SourceMail escrow/reload/claim-once, LuckPerms, Vault/Economy, PlaceholderAPI y Discord Gateway/webhook. Muestra final: 20 TPS, mediana 2,7 ms, p95 3,8 ms. [Artefacto de evidencia](https://github.com/Mine-Source/Source-Chat/actions/runs/49481595639/artifacts/16860067648).
- El laboratorio del código más reciente está en cola. Los clientes offline no sustituyen aceptación con clientes autenticados; falta probar recuperación ante caída abrupta del proceso durante una reclamación de adjunto.
- PR #51 sigue Draft y sin fusionar: 729 commits por delante, 2 por detrás de main y 100 archivos modificados. No fusionar hasta acotar/rebasar el PR y completar compatibilidad funcional.

## Revisión de Bloque 3 — 1 de enero de 2027

Se continuó el trabajo de canales/formatos, entrega de mensajes y rendimiento en el código común:

- Se limitan canales y formatos a 128, se validan IDs y atajos, se desactivan atajos duplicados y se acotan radio, cooldown, permisos, mundos y longitud de formatos.
- Los cooldowns por canal ahora se indexan por UUID y se eliminan en O(1) al salir el jugador.
- Las menciones y avisos de espía ya no añaden un salto de scheduler adicional después de confirmar el chat.
- El modo de borrado solo por firma ya no marca un mensaje como eliminado cuando la operación de firma falla.

Estos cambios mejoran el código común y la ruta Paper; **no implementan un backend Spigot**. La entrada principal todavía exige Adventure, y varias clases compartidas usan componentes/métodos Paper. No se debe cambiar el estado de aceptación: Paper/Purpur son los únicos targets confirmados y Spigot continúa no soportado.

El siguiente trabajo necesario para cerrar compatibilidad Spigot sigue siendo el port de la capa de mensajería/presentación y el listener `AsyncPlayerChatEvent`, con aislamiento real de clases Paper y pruebas funcionales con cliente. La certificación de ese backend, como el resto de pruebas, queda para el bloque especial final.
