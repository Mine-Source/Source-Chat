# SourceChat — mapa de migración del backend de mensajes

**Rama:** audit/sourcechat-spigot-platform-boundary  
**Última revisión:** HEAD `0b10e73f450bba43cb60c187b36d7b6536e1814f` y validación runtime repetida el 14-12-2026 (run `49284155944`).  
**Estado:** contrato neutral implementado y probado; `PaperMessageService` ya se instancia y queda accesible desde `SourceChat` después del guard de plataforma. Los consumidores existentes todavía no han sido migrados; backend Spigot y listener Spigot aún no existen.

## Estado real del código

Ya existen:
- MessageRequest: request inmutable con argumentos tipados LITERAL, TRUSTED_MARKUP y UNTRUSTED_TEXT.
- MessageService: contrato Bukkit común sin tipos Adventure/Paper en firmas; declara envío normal, texto plano y envío interactivo con resultado explícito.
- PaperMessageService: implementación inicial Paper-only del contrato.
- Tests unitarios y de arquitectura para los contratos y sus validaciones.

Todavía falta:
- SourceChat instancia `PaperMessageService` tras crear el renderer Paper existente y expone el contrato mediante `messageService()`. La selección entre backends aún no existe porque no hay backend Spigot.
- Los consumidores principales siguen usando plugin.messages(), cuyo getter devuelve PaperMessages y cuyos métodos exponen Component y TagResolver.
- PaperMessageService solo maneja argumentos string y una interacción aplicada al mensaje completo; no cubre todos los componentes dinámicos, botones por segmento, menús y formatos ricos actuales.
- No existe SpigotMessageService ni listener de chat Spigot funcional.

## Hallazgo operativo

En HEAD `0b10e73f450bba43cb60c187b36d7b6536e1814f`, el smoke runtime de Spigot 1.21.11 vuelve a fallar en `SourceChat.onEnable(SourceChat.java:77)` con el mismo error. Evidencia más reciente: [Platform compatibility run #49284155944](https://github.com/Mine-Source/Source-Chat/actions/runs/49284155944).

```text
NoClassDefFoundError: net/kyori/adventure/text/ComponentLike
at dev.minesource.sourcechat.SourceChat.onEnable(SourceChat.java:77)
```

La línea que dispara el error es new PaperMessages(this). Paper y Purpur pasan sus smoke tests. Maven build/tests pasan (183 tests). Evidencia inicial: [run #49282325965](https://github.com/Mine-Source/Source-Chat/actions/runs/49282325965); reproducción en HEAD: [run #49284155944](https://github.com/Mine-Source/Source-Chat/actions/runs/49284155944).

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

La lista es un mapa de call sites revisados, no un inventario exhaustivo de cada referencia del repositorio. La inspección adicional confirma bloqueos fuera del backend de mensajes: `Gui` usa el título de inventario Adventure; `Items` depende de `com.destroystokyo.paper.profile` y metadatos de ítems con `Component`; `Fx` depende de bossbars/títulos/actionbar Adventure; y `SourceChatAPI` expone `Component` en su contrato público. Estas áreas requieren adaptadores separados y compatibilidad/versionado explícitos.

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

## Estado de CI en la última revisión

- Build & Release (`49284155873`): éxito.
- Platform compatibility (`49284155944`): fallo por el smoke runtime Spigot descrito arriba; Paper y Purpur pasan.
- Preproduction integration lab (`49284155908`): pendiente en el último sondeo. No se considera aceptación completada.

## Validación más reciente — HEAD f5a4619

El guard previo al bootstrap evita cargar `PaperMessages` en Spigot sin Adventure: el servidor registra el mensaje explícito de requisito Paper/Purpur y desactiva SourceChat antes de crear servicios o módulos. El job Spigot permanece **fallido** porque el plugin no queda habilitado y el comando de verificación no está disponible. Paper y Purpur pasan; build/tests y Paper smoke pasan. Este resultado confirma únicamente un cierre seguro del arranque incompatible, no la migración del backend ni la compatibilidad Spigot. La siguiente fase sigue siendo migrar consumidores al contrato neutral e implementar el renderer/listener Bukkit.


## Último cambio y validación — HEAD bc96035

`PlatformRuntime` separa la comprobación de Adventure del entrypoint y permite probar los casos de runtime disponible, ausente y con `LinkageError`. Build & Release [49298444030](https://github.com/Mine-Source/Source-Chat/actions/runs/49298444030) pasó. Platform compatibility [49298444037](https://github.com/Mine-Source/Source-Chat/actions/runs/49298444037): Paper/Purpur pasan; Spigot permanece fallido porque el plugin se desactiva intencionalmente antes de cargar componentes incompatibles. Preproduction lab [49298443943](https://github.com/Mine-Source/Source-Chat/actions/runs/49298443943) está ejecutando la carga larga sobre Paper. El backend neutral sigue sin estar conectado a los consumidores y no existe renderer/listener Spigot.


## Validación CI — HEAD d249f1a (14-12-2026)

- Build & Release [49306743024](https://github.com/Mine-Source/Source-Chat/actions/runs/49306743024): **success**.
- Platform compatibility [49306743036](https://github.com/Mine-Source/Source-Chat/actions/runs/49306743036): Paper/Purpur pasan; Spigot permanece en fallo esperado porque el guard desactiva el plugin al no encontrar Adventure. El comando de smoke no puede pasar hasta que exista un backend Spigot operativo. El log confirma que el error de enlace original se evita mediante rechazo temprano, no que se haya resuelto la compatibilidad.
- Preproduction lab [49298443943](https://github.com/Mine-Source/Source-Chat/actions/runs/49298443943) sigue en progreso con integraciones Paper y prueba de estabilidad de dos horas.

Siguiente fase técnica: ampliar el modelo neutral a segmentos con placeholders, contenido de jugador y acciones por segmento; completar equivalencia del backend Paper; migrar consumidores por grupos antes de añadir SpigotMessageService y el listener Bukkit. El contrato neutral inicial todavía no está conectado a los consumidores.


## Integración inicial del contrato neutral — HEAD posterior a 3c85ac2

- `SourceChat` ahora conserva un campo `MessageService` y crea `PaperMessageService` únicamente después del guard de Adventure y de la inicialización del renderer Paper existente.
- Se añadió el getter interno `messageService()` para permitir migraciones incrementales sin cambiar todavía los consumidores heredados.
- `PlatformBoundaryTest` protege el orden: guard primero, renderer heredado después y servicio neutral únicamente tras ese límite.
- Esta integración no migra todavía call sites ni demuestra Spigot. El guard sigue siendo necesario y Spigot debe ser rechazado limpiamente hasta que exista su backend.
