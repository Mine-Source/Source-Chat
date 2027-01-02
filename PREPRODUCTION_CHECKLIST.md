# SourceChat — lista de verificación de preproducción

## Endurecimiento adicional del Bloque 3 — 2 de enero de 2027

- [x] La recuperación de `claim-added` con marcador ausente ahora falla cerrada como estado ambiguo; no vuelve a ofrecer el adjunto, evitando una posible duplicación si el inventario quedó guardado pero el marcador se perdió.
- [x] Regresión añadida a `ProductionSafeguardsTest`; CI funcional del commit `1c3e1a076fa09af4a6f3825b25198ed58f99c204`: [run 53290277210](https://github.com/Mine-Source/Source-Chat/actions/runs/53290277210).
- [x] Matriz de terminación abrupta E1–E5/C1–C6 aprobada en Paper y Purpur con `SIGKILL`, mismo directorio, inventarios reales y `mail.yml`: E1–E5 [run 53295494703](https://github.com/Mine-Source/Source-Chat/actions/runs/53295494703); C1–C6 [run 53296196399](https://github.com/Mine-Source/Source-Chat/actions/runs/53296196399).
- [x] Replay y segundo reinicio idempotente: E1–E5 10/10 y C1–C6 12/12; ejecución combinada **22/22 escenarios Paper/Purpur** [run 53297788352](https://github.com/Mine-Source/Source-Chat/actions/runs/53297788352).

## Estado del desarrollo — Bloques 1 y 2 (2 de enero de 2027)

**Bloque 1:** completado y certificado.  
**Bloque 2:** completado y certificado en el commit `a6839ada46d4584d5d6f6aa90c35c88d1d9109aa`.

- [x] Maven/JUnit en la certificación previa: **310 pruebas, 0 fallos, 0 errores, 0 omitidas**.
- [x] Paper 1.21.11, Purpur 1.21.11 y Spigot 1.21.11: certificación funcional aprobada.
- [x] SourceMail: escrow, reclamación única y replay bloqueado.
- [x] Playerdata read-back con nonce, validación NBT del inventario y confirmación de marcador/cantidad antes de avanzar transacciones.
- [x] Paper: `players.disable-saving: true`, playerdata no regular/ilegible y directorio `playerdata` sin escritura; en cada caso el objeto se conserva y el escrow permanece en `prepared`.
- [x] Paper/Purpur: 16 probes de protección de objetos marcados, incluyendo inventario, hotbar, drag, ender chest, hopper, drops, intercambio, interacción, daño, consumo, muerte y respawn.
- [x] JAR de producción separado del companion temporal de test; el companion no está dentro de `SourceChat-4.2.0-rc.1.jar`.
- [x] **Bloque 3 — crash recovery de SourceMail:** E1–E5/C1–C6 y sus pruebas de replay/segundo reinicio aprobadas en Paper y Purpur. El helper de crash se inyecta solo en el JAR desechable del laboratorio y no forma parte del JAR distribuible.
- [ ] No publicar 4.2.0 hasta completar la matriz funcional final con la regresión de `/chatmute`, el soak actual de dos horas y la auditoría final del JAR. Autenticación online-mode real y Discord real requieren credenciales/staging del operador; el soak multidiario y la pérdida física de energía siguen siendo límites externos.

Evidencia: [Functional certification — run 53288860368](https://github.com/Mine-Source/Source-Chat/actions/runs/53288860368). Artefacto JAR de producción: SHA-256 `3c2e9c818db8cf0e5fdac091d84cf97851299db9aa68e4462879c1acaf2cb21a`.

---


> Esta lista contiene evidencias históricas y criterios de aceptación. La certificación final se realizará en un laboratorio aislado controlado por Mine Source, después de terminar los tres bloques de desarrollo. No se requiere instalar SourceChat en el servidor del usuario ni depender de un servidor externo de staging. Los resultados históricos de GitHub Actions son antecedentes, no sustituyen la certificación del commit final en el entorno propio.

## Validación automatizada registrada

- [x] CI del commit `a8438f8c650e931bfb6b7b8f75c92f0ef4fd1538`: 146 tests, 0 fallos, 0 errores y 0 omitidos; smoke test en Paper 1.21.11 build 132 con arranque, `/sourcechat info`, `/sourcechat reload` y apagado limpio. JAR generado como artefacto [16616064383](https://github.com/Mine-Source/Source-Chat/actions/runs/48974339086/artifacts/16616064383); [ejecución #1682](https://github.com/Mine-Source/Source-Chat/actions/runs/48974339086).
- [x] `mvn verify` en Java 21: 144 tests, 0 fallos, 0 errores y 0 omitidos (commit `33c7823c76812c4809d0d834765cbf5e0d3f8693`, Actions run [48945494778](https://github.com/Mine-Source/Source-Chat/actions/runs/48945494778)).
- [x] Smoke test en Paper 1.21.11 build 132: arranque, habilitación de SourceChat 4.1.1, `/sourcechat info`, `/sourcechat reload` y apagado limpio.
- [x] JAR de CI generado y conservado como artefacto [16604601346](https://github.com/Mine-Source/Source-Chat/actions/runs/48945494778/artifacts/16604601346).
- [x] Laboratorio de integraciones y carga extendido completado correctamente sobre el commit actual; ejecución [48945497532](https://github.com/Mine-Source/Source-Chat/actions/runs/48945497532), artefacto de evidencias [16605396434](https://github.com/Mine-Source/Source-Chat/actions/runs/48945497532/artifacts/16605396434).
- [ ] Esta validación no sustituye la certificación del commit final en el laboratorio aislado propio ni una prueba prolongada de estabilidad; no se dependerá del servidor del usuario.



## Resultados adicionales del laboratorio SourceMail (PR #50)

- [x] Build de la rama con prueba de doble clic: 152 tests sin fallos, Maven `BUILD SUCCESS` y smoke test Paper 1.21.11 build 133; JAR [16672905204](https://github.com/Mine-Source/Source-Chat/actions/runs/49105160914/artifacts/16672905204). [Run #49105160914](https://github.com/Mine-Source/Source-Chat/actions/runs/49105160914).

- [x] Build del commit `26eabd04c9f89150f06914900a717e62a7538c32`: 152 tests, 0 fallos, 0 errores y 0 omitidos; Paper 1.21.11 build 133 arrancó y completó `/sourcechat info` y `/sourcechat reload`. [Run #49103395291](https://github.com/Mine-Source/Source-Chat/actions/runs/49103395291), JAR [16671956388](https://github.com/Mine-Source/Source-Chat/actions/runs/49103395291/artifacts/16671956388).
- [x] SourceMail GUI E2E básico: remitente adjuntó un diamante, el escrow lo retiró del inventario y destinatario lo reclamó desde la GUI. Ocho clientes, 1.290 mensajes benignos durante 15 minutos, LuckPerms/Vault/PlaceholderAPI y Discord Gateway/webhook verificados. [Run #49101987214](https://github.com/Mine-Source/Source-Chat/actions/runs/49101987214), evidencias [16671054214](https://github.com/Mine-Source/Source-Chat/actions/runs/49101987214/artifacts/16671054214).
- [x] E2E de entrega exacta: el detalle GUI mostró un diamante y el destinatario recibió exactamente uno; ocho clientes, 1.290 mensajes/15 minutos, integraciones y Discord Gateway/webhook HTTP 2xx. [Run #49102851671](https://github.com/Mine-Source/Source-Chat/actions/runs/49102851671), evidencias [16671703171](https://github.com/Mine-Source/Source-Chat/actions/runs/49102851671/artifacts/16671703171).
- [x] Repetición del mismo clic de reclamación: tras recibir el diamante, Mineflayer volvió a pulsar la ranura 16 y el inventario permaneció en exactamente una unidad (`sourceMailDuplicateClaimBlocked: true`). Ocho clientes, 1.290 mensajes/15 minutos; Discord Gateway y webhook HTTP 2xx. [E2E #49105160915](https://github.com/Mine-Source/Source-Chat/actions/runs/49105160915), evidencias [16673097312](https://github.com/Mine-Source/Source-Chat/actions/runs/49105160915/artifacts/16673097312).
- [x] E2E de `/sourcechat reload` con un adjunto `committed` esperando en el buzón: recarga confirmada, mensaje y adjunto visibles de nuevo en GUI, reclamación exacta y replay del clic bloqueado. El artefacto registra `sourceMailReloadRecoveryPreservedCommittedAttachment: true`. [Laboratorio #49174071516](https://github.com/Mine-Source/Source-Chat/actions/runs/49174071516), evidencias [16702182316](https://github.com/Mine-Source/Source-Chat/actions/runs/49174071516/artifacts/16702182316).
- [x] Persistencia/crash de transacciones de inventario: terminación abrupta real E1–E5/C1–C6 en Paper/Purpur, reinicio del mismo directorio, inventarios y mailbox verificados; replay y segundo reinicio aprobados. Ver `docs/SOURCEMAIL_CRASH_RECOVERY.md`.
- [x] Persistencia del adjunto `committed` después de detener y volver a iniciar Paper: el workflow completo [#49177910943](https://github.com/Mine-Source/Source-Chat/actions/runs/49177910943) terminó en success. El resumen de artefacto [16703744801](https://github.com/Mine-Source/Source-Chat/actions/runs/49177910943/artifacts/16703744801) registra los cinco flags de reinicio/reclamación en `true`; el log confirma apagado limpio, nuevo arranque con el mismo directorio, remitente sin diamante reaparecido, reclamación exacta y replay bloqueado. Esto no sustituye crash abrupto ni pérdida de energía.

## 0. Laboratorio automatizado de integraciones y carga

El workflow `.github/workflows/preproduction-integration.yml` construye un Paper 1.21.11 temporal con LuckPerms, Vault 1.7.3, EssentialsX como proveedor económico, PlaceholderAPI y SourceChat. Incluye clientes Minecraft simulados, permisos efectivos, operaciones económicas y carga sintética. Ver [docs/PREPRODUCTION_LAB.md](docs/PREPRODUCTION_LAB.md).

- [x] Ejecutar el laboratorio y revisar el artefacto `sourcechat-preproduction-lab` de la ejecución [48945497532](https://github.com/Mine-Source/Source-Chat/actions/runs/48945497532).
- [x] Permisos efectivos: el usuario sin permiso no obtuvo estadísticas y el usuario autorizado sí.
- [x] `/coins` y `/pay` consultaron y transfirieron saldo mediante EssentialsX/Vault.
- [x] PlaceholderAPI resolvió `%sourcechat_language%` como `es`.
- [x] Ocho clientes conectados; 1.290 mensajes benignos ES/EN en 15 minutos; 31 muestras de heap. TPS observado: 20,0; heap usado entre ~428 y ~937 MB y ~650 MB en la muestra final; sin OOM ni `Can't keep up`.
- [x] Discord saliente: 59 entregas registradas por SourceChat con HTTP 204; además, el usuario confirmó la recepción de los mensajes en Discord.
- [x] Discord Gateway entrante: autenticación y conexión verificadas en el laboratorio #104 y en la ronda extendida #49218908969. Esto valida la conexión, no la moderación ni la entrega segura a jugadores.
- [x] Barrera fail-closed: las rutas requieren `trusted: true`; si Filters está disponible, los mensajes se moderan siempre y `allow-unmoderated` no lo omite. Si Filters no está disponible, el fallback solo retransmite con `allow-unmoderated: true` explícito (false por defecto). Se ignoran bots/webhooks, contenido vacío y se limita el flujo a 5 mensajes por ventana deslizante de 10 segundos.
- [x] Pipeline Discord → Filters: los mensajes entrantes de autores humanos en rutas confiables se moderan con los módulos globales activos; reglas que requieren mundo/permisos fallan cerradas. No se atribuyen sanciones ni historial a los jugadores receptores. La E2E con el transporte WebSocket simulado local se reserva para la certificación del bloque especial.
- [x] La prueba de 15 minutos es sintética; no certifica estabilidad de horas/días ni tasas reales de falsos positivos/negativos.

## 1. Entorno y respaldo

- [ ] Java 21.
- [ ] Paper 1.21.11 (misma build que se usará en producción).
- [ ] Instancia Paper local desechable, con directorio de datos aislado y sin conexión con el servidor del usuario.
- [ ] Copia de seguridad de `plugins/SourceChat/`, datos de jugadores y configuración.
- [ ] Registrar versión de Paper, Java, SourceChat y plugins complementarios.
- [ ] Para Spigot, no basta con que el servidor arranque: SourceChat debe habilitarse y un cliente debe probar chat público, canales con permisos/mundo/radio, filtros, ignorados, menciones, spy, comandos y mensajes interactivos degradados de forma segura.
- [ ] No instalar proxies ni Redis: no forman parte del alcance.

## 2. Primer arranque

- [ ] Instalar el JAR generado por el workflow de GitHub Actions para el commit aprobado.
- [ ] Arrancar con consola limpia y revisar errores/warnings de configuración.
- [ ] Confirmar que se generan los paquetes `filters/languages/` y `filters/default-tlds.yml`.
- [ ] Confirmar que las configuraciones antiguas siguen cargando y que las claves nuevas usan sus valores predeterminados. Probar `config.yml` con YAML inválido tanto en arranque como en `/sourcechat reload`: debe conservarse intacto y no sustituirse por valores predeterminados.
- [ ] Confirmar que no se requiere Vault ni PlaceholderAPI para arrancar si no están instalados.
- [ ] Con PlaceholderAPI instalado, probar `/papi reload` y después reiniciar/recargar SourceChat: `%sourcechat_*%` debe seguir resolviendo y no debe quedar una expansión duplicada ni una instancia antigua del plugin.
- [ ] Confirmar que los módulos desactivados no registran listeners ni ejecutan trabajo innecesario.
- [ ] Recargar config con jugadores conectados y alternar anti-bot/newbie: los jugadores ya verificados no deben volver a bloquearse por un reload, los nuevos deben recibir su baseline y desactivar newbie debe limpiar sus temporizadores.
- [ ] Forzar un fallo de inicialización/procesamiento del módulo tokens: solo tokens debe desactivarse y el mensaje normal debe continuar sin romper el evento de chat.

## 3. Pruebas funcionales de filtros

- [ ] Conversación normal en español e inglés; verificar expresiones de varias palabras y falsos positivos en contexto benigno.
- [ ] Palabras ofensivas directas y variantes con mayúsculas/minúsculas.
- [ ] Verificar los diez paquetes disponibles (es/en/de/fr/pt/ru/it/nl/pl/tr), activar solo los idiomas de la comunidad y comprobar que el límite configurable `filters/offense.yml → max-words` no descarta silenciosamente entradas antes de llegar a 6000.
- [ ] Probar diccionarios de 500, 2000 y 6000 entradas: confirmar compilación en bloques acotados, detección de una palabra situada en el último bloque, whitelist exacta en todos los bloques y ausencia de pérdida de entradas.
- [ ] Medir tiempo de arranque, memoria y coste por mensaje con cada tamaño de diccionario; el límite de 6000 es capacidad máxima, no una recomendación de activar vocabulario irrelevante para el servidor.
- [ ] Evasiones con números, símbolos, separadores, caracteres invisibles y homoglifos.
- [ ] Enviar un mensaje con más de 128 coincidencias no permitidas en una regla de reemplazo: debe bloquearse por seguridad, nunca censurar solo las primeras coincidencias.
- [ ] Confirmar que la censura de ligaduras, `ß/ss`, homoglifos y texto con marcas combinantes reemplaza el tramo original correcto sin alterar caracteres vecinos.
- [ ] Revisar falsos positivos con nombres, palabras comunes, URLs legítimas y mensajes técnicos.
- [ ] Spam repetido, flood, similitud y alternancia A-B-A-B.
- [ ] Ciclos A-B-C-A-B-C con el máximo de repeticiones configurado.
- [ ] AntiCaps y límites de longitud.
- [ ] Publicidad con dominios, TLDs actuales, ccTLD regionales (incluido .pa), puntos escritos como palabras y dominios camuflados.
- [ ] IPv4/IPv6 válidas e inválidas, puertos válidos/inválidos y direcciones incrustadas en palabras.
- [ ] En allowlists de dominios, validar cualquier puerto cuando no se especifica uno, coincidencia exacta cuando se configura `dominio:puerto`, y rechazo de user-info (`dominio@host`).
- [ ] Whitelist por dominio y por ruta específica de invitación.
- [ ] Whitelist de ofensas: comprobar excepciones exactas para palabras y frases completas, coincidencias parciales no permitidas y normalización de leetspeak/separadores.
- [ ] Filtro de clientes modificados: comprobar catálogo `client-names` editable en YAML, promociones de clientes conocidos, entradas inválidas/duplicadas y que mencionar nombres aislados no bloquee mensajes normales.
- [ ] Filtro MiniMessage: comprobar que se eliminan etiquetas interactivas/dinámicas como click, hover e insertion, sin bloquear formato inocuo como bold o gradient.
- [ ] Reglas explícitas de amenazas/autolesión en ES/EN/PT/FR/DE/RU/IT/NL/PL/TR: confirmar alertas al staff, cero puntos y ausencia de bloqueo por defecto; cubrir acentos/normalización y falsos positivos.
- [ ] Verificar que el modo de simulación informa acciones sin sancionar.
- [ ] Abrir `/sourcechat filter gui`; comprobar acceso por permisos, toggles de módulos, reglas builtin/custom, paginación y persistencia atómica tras reiniciar.

## 4. Command Guard

- [ ] Probar grupos default, VIP y staff con LuckPerms.
- [ ] Probar un comando personalizado con `override: true`, recargar SourceChat y confirmar que el comando original se restaura; verificar que los comandos protegidos de SourceChat y del ecosistema nunca se reemplazan.
- [ ] Probar prioridad, herencia, grupos inexistentes y ciclos.
- [ ] Probar reglas exactas y comodines de prefijo.
- [ ] Confirmar que las listas globales y por grupo normalizan aliases y namespaces al mismo comando raíz (`minecraft:op`, `plugin:op`, `/op`).
- [ ] Probar `allowlist` y `blocklist`: `unblocked/allowed` deben abrir excepciones solo en blocklist; `blocked/denied` deben retirarlas solo en allowlist.
- [ ] Verificar resolución dinámica de aliases desde `commands.yml` y `plugin.yml`, incluidos aliases con namespace y conflictos entre plugins.
- [ ] Probar `blocked-subcommands`, `allowed-subcommands` y sus excepciones por grupo; confirmar que el bloqueo de una ruta no altera otras.
- [ ] Probar TAB dinámico: ocultar rutas raíz y primer subcomando sin confundir ocultación con bloqueo de ejecución; probar `sourcechat.bypass.tab`.
- [ ] Probar comandos vanilla, aliases y namespaces como `minecraft:op`.
- [ ] Probar bloqueo de ejecución separado de ocultación TAB.
- [ ] Probar `sourcechat.bypass.commands` y `sourcechat.bypass.tab`.
- [ ] Probar mensajes, sonidos Adventure, títulos, subtítulos, alertas y comandos de consola.
- [ ] Recargar filtros y confirmar que el árbol de comandos se actualiza sin reconectar.

## 5. SocialSpy y contenido

- [ ] Verificar que Content SocialSpy está desactivado por defecto.
- [ ] Activarlo y probar carteles, libros y renombrado de yunques.
- [ ] Confirmar que el preview del yunque no genera alertas repetidas.
- [ ] Probar permisos de visualización y bypass de privacidad.
- [ ] Confirmar que comandos de autenticación no aparecen en CommandSpy.
- [ ] Confirmar que mensajes privados no aparecen en archivos commands-*.log ni en los registros de comandos enviados a Discord, incluso con logs.commands y discord.command-logs.enabled activos.
- [ ] Confirmar que los mensajes de canales restringidos no aparecen en chat-*.log por defecto; verificar que solo se registran si logs.chat-restricted=true.
- [ ] Verificar que /sourcechat chatlog y /sourcechat delmsg no revelan ni eliminan mensajes de canales restringidos sin sourcechat.logs.restricted / sourcechat.delete.restricted.
- [ ] Confirmar que el botón [✖] tampoco aparece a personal sin sourcechat.delete.restricted cuando el mensaje pertenece a un canal restringido.
- [ ] Confirmar que /msg, /reply, /conv y sus alias no aparecen en CommandSpy; los mensajes privados solo se auditan mediante SocialSpy explícito.
- [ ] Probar desconexión/reconexión de staff y limpieza de sus estados.
- [ ] Confirmar que menciones y avisos de ChatSpy se entregan en el mismo commit del chat sin un tick extra y conservan el orden.
- [ ] Con muchos jugadores/canales, verificar que el cooldown se limpia por jugador al salir y no recorre el mapa global de claves.
- [ ] En modo de borrado `signature`, simular un servidor sin firma compatible o un fallo de eliminación: el mensaje no debe quedar marcado como eliminado si sigue visible.
- [ ] Confirmar que `/helpop` y `/staffchat` no están registrados por SourceChat porque pertenecen a SourceAdmin; `/mute` y `/unmute` pertenecen al proveedor externo de sanciones elegido por el servidor. `/chatmute` y `/chatunmute` son silencios locales de SourceChat.

## 6. Persistencia, concurrencia y recuperación

- [ ] Generar infracciones, reiniciar y verificar que los puntos se restauran con el decaimiento correcto.
- [ ] Generar más infracciones que el límite individual y confirmar que el snapshot mantiene los puntos.
- [ ] Probar el límite agregado de 250.000 entradas y 50.000 jugadores: el preflight debe rechazar la carga completa sin publicar un historial parcial ni modificar el archivo original.
- [ ] Alcanzar los límites agregados durante la ejecución: la persistencia debe pausarse, el archivo anterior debe conservarse y las rutas de puntos/log recientes deben seguir operativas dentro de sus límites.
- [ ] Verificar que la poda por retención, el límite individual y `/sourcechat filter clear` mantienen exacto el contador agregado tras reinicio y recarga.
- [ ] Probar recarga y apagado mientras hay escrituras pendientes.
- [ ] Probar varios jugadores enviando chat/comandos simultáneamente.
- [ ] Confirmar que no hay excepciones de concurrencia ni pérdida de historial.
- [ ] Probar YAML inválido y registros parciales en `data.yml` e `infractions.yml`: los archivos dañados deben conservarse sin sobrescritura; perfiles deben impedir escrituras y el historial de filtros debe desactivar solo su persistencia. Verificar también el límite de tamaño del archivo de historial y que snapshots/entradas corruptos no se descarten silenciosamente al guardar. Probar Regex inválida, idioma desconocido y sonido mal formado.
- [ ] Probar Regex personalizadas con entradas adversariales largas; recordar que el límite de accesos no es un timeout de CPU.

## 6.4 ChatBots

- [ ] Confirmar que cada respuesta FAQ se envía solo al jugador que activó la regla.
- [ ] Probar modos exact, contains y starts-with, permisos y cooldown por jugador/regla.
- [ ] Probar botones configurados: solo ejecutan al hacer clic y como el jugador.
- [ ] Rechazar botones con raíces fuera de allowed-click-commands, namespaces, separadores, saltos de línea y comandos administrativos.
- [ ] Actualizar desde un chat-bots.yml antiguo: se incorporan valores predeterminados nuevos en memoria sin sobrescribir las personalizaciones ni reescribir un YAML dañado; un YAML inválido debe dejar los bots desactivados.
- [ ] Confirmar que sourcechat solo se permite sin argumentos y chatgame solo con stats; probar que una allowlist exacta no permite otros subcomandos ni argumentos.
- [ ] Confirmar límites de reglas/frases y que una configuración excesiva no dispara un recorrido ilimitado por mensaje.
- [ ] Enviar mensajes simultáneos desde varios jugadores y confirmar que los cooldowns no generan excepciones ni respuestas duplicadas.

## 6.5 Discord

- [ ] Confirmar que el webhook se obtiene solo desde `SOURCECHAT_DISCORD_WEBHOOK` y el token solo desde `SOURCECHAT_DISCORD_TOKEN`; los campos de configuración heredados se ignoran.
- [ ] Probar Discord Gateway mediante un servidor WebSocket simulado local: handshake, heartbeat, desconexión, reconexión, cierre y frames malformados.
- [x] El Gateway aplica `Filters.checkExternalContent` dentro del hilo principal; no necesita pasar por `ChatListener` ni simula un jugador. La ruta requiere `trusted: true`; `allow-unmoderated` solo sirve como fallback explícito si Filters no está disponible, nunca omite Filters cuando sí existe. La E2E con el transporte WebSocket simulado local se reserva para la certificación del bloque especial.
- [x] Alertas de moderación externa: cuando una regla activa marca `alert: true`, se registra un incidente sin el texto original, se notifica a `sourcechat.alerts` y se envía un resumen al webhook Discord. La prueba de extremo a extremo con el transporte HTTP/WebSocket simulado local se reserva para la certificación del bloque especial.
- [ ] Simular canales staff/local y canales limitados por mundo con include-restricted=false: ningún mensaje restringido debe salir al transporte HTTP local.
- [ ] Configurar un canal entrante como ruta con label, permission y console: false: solo los jugadores con permiso deben recibirlo; la consola no debe verlo.
- [x] Confirmar que las rutas antiguas de tipo cadena no retransmiten por defecto; requieren la estructura nueva y las dos banderas explícitas.
- [ ] Confirmar que discord.command-logs.enabled está desactivado por defecto; activarlo explícitamente solo tras revisar las exclusiones.
- [ ] Activar include-restricted=true solo en un entorno de prueba y confirmar que el envío es explícito y limitado a los canales seleccionados.
- [ ] Confirmar que la cola reintenta HTTP 429 (incluido Retry-After como fecha) /5xx y errores de red sin imprimir webhook ni token; respetar el límite de peticiones del webhook.
- [ ] Simular respuestas HTTP 401/403/404 del servidor local: el envío saliente debe desactivarse sin un ciclo de warnings/reintentos infinito.
- [ ] Probar embeds con muchos campos y textos largos contra el servidor HTTP simulado: el payload debe respetar los límites configurados.
- [ ] Cerrar o recargar el módulo con mensajes en cola: debe informar los eventos pendientes que no pudo conservar.
- [ ] Confirmar que el limitador entrante usa reloj monotónico y limita a cinco mensajes por cada ventana deslizante de diez segundos, incluso si cambia la hora del sistema.
- [ ] Confirmar que mensajes entrantes con menciones, formato o texto malicioso se muestran como texto plano y no ejecutan acciones.


## 6.6 SourceMail

> Estado de laboratorio: el recorrido GUI básico, la entrega exacta de una unidad y la repetición del clic para detectar doble reclamación ya pasaron históricamente en Paper + Mineflayer. Los puntos que requieren crash/reinicio e inventarios adversariales permanecen sin certificar y se reservan para el laboratorio aislado propio.

**Validación automatizada añadida:** [E2E #49171091085](https://github.com/Mine-Source/Source-Chat/actions/runs/49171091085) aprobó el caso concreto de adjunto `committed` esperando en el buzón durante `/sourcechat reload`: el correo siguió visible, el destinatario reclamó exactamente un diamante y repetir el clic no lo duplicó. Ocho clientes y 1.290 mensajes/15 min; artefacto [#16700364703](https://github.com/Mine-Source/Source-Chat/actions/runs/49171091085/artifacts/16700364703). Esto no marca como completados los casos de crash/reinicio real de la lista.


- [ ] Enviar correo a jugador conectado y desconectado; confirmar identidad UUID/nombre esperada.
- [ ] Adjuntar un objeto de mano principal, recogerlo en el buzón y verificar que el remitente ya no lo conserva y el destinatario recibe una sola copia.
- [ ] Repetir con stack completo, objeto con metadatos/PDC, inventario lleno y adjunto que excede 64 KiB.
- [ ] Con una transacción pendiente, probar shift-click, número/hotbar, drag, ender chest, hopper, drop, swap de mano, consumo, muerte y respawn; el marcador no debe poder escapar ni duplicar el ítem.
- [ ] Revisar bandeja, enviados, lectura, borrado solo por destinatario y navegación de páginas.
- [ ] Probar jugador que ignora al remitente, remitente silenciado, cooldown y permisos bypass.
- [ ] Probar límites de longitud, bandeja llena, límite global y YAML con mensajes dañados.
- [ ] Simular fallo de escritura/renombrado de mail.yml: no confirmar envío ni perder el mensaje anterior; confirmar que el servicio pasa a modo seguro.
- [ ] Probar API desde un plugin de integración y confirmar que todas las llamadas (mutaciones y consultas de bandeja/no leídos) fuera del hilo principal se rechazan.
- [ ] Verificar SourceMailReceivedEvent solo después de persistencia satisfactoria.
- [ ] Confirmar que `/mail`, `/correo` y `/mailbox` no filtran asunto/cuerpo a CommandSpy, archivos de comandos ni Discord.
- [ ] Probar módulo SourceMail desde `/sourcechat` → administración → módulos; al desactivarlo no debe aceptar comandos ni llamadas API.
- [ ] Simular `/sourcechat reload` y apagado/crash tras cada estado de escrow: `prepared`, `marked`, `committed`, `claim-prepared`, `claim-added`, `claimed` y `aborted`; verificar que el objeto se restaura o entrega exactamente una vez, que `committed` permanece disponible en el buzón del destinatario y que el marcador PDC se limpia.
- [ ] Forzar un fallo de escritura de `mail.yml` durante la recuperación después de detectar un marcador: la transacción debe conservar un estado terminal reintentable, no duplicar el objeto y no permitir borrar el correo hasta cerrar la limpieza del marcador.

## 7. Rendimiento y aceptación

- [ ] Medir MSPT/TPS y CPU con Spark antes y después de activar filtros.
- [ ] Medir con reglas por defecto y con el máximo catálogo de reglas que se usará.
- [ ] Probar carga sostenida y ráfagas de mensajes.
- [ ] Cargar 129 canales y 129 formatos: confirmar límites de 128, avisos y ausencia de expansión ilimitada del trabajo por mensaje.
- [ ] Probar IDs inválidos, atajos duplicados, atajos con espacios/controles/`/`, radio/cooldown fuera de rango y formatos mayores de 4096 caracteres.
- [ ] Confirmar que la prioridad de formatos queda limitada a -10000…10000 y que los mundos duplicados/no válidos no rompen la carga.
- [ ] Medir `/sourcechat metrics` antes/después de ráfagas; comparar p50/p95/p99 por etapa y workers de reglas.
- [ ] Revisar crecimiento de memoria y estados por jugador después de desconexiones.
- [ ] Revisar que las tareas asíncronas terminan al apagar el plugin.
- [ ] Confirmar que no hay warnings repetitivos ni errores en consola.
- [ ] Confirmar que los falsos positivos están dentro del umbral aceptado por el staff.

## 8. Despliegue y rollback

- [ ] Registrar el SHA del commit y SHA-256 del JAR probado.
- [ ] Conservar la configuración y datos anteriores.
- [ ] Aprobar primero la certificación del laboratorio aislado; no reemplazar directamente la versión estable.
- [ ] Si falla una prueba, volver al JAR anterior y restaurar la copia de seguridad.
- [ ] Promover a producción únicamente después de aprobar todas las pruebas reales.

## Estado

La compilación y las pruebas automatizadas del repositorio son necesarias, pero no sustituyen las pruebas de servidor. No marcar SourceChat como listo para producción hasta completar y registrar esta lista.


## Bloqueos de alcance antes de declarar preproducción

- [x] SourceMail pasó los escenarios de fallo de escritura, crash abrupto y recuperación E1–E5/C1–C6 en Paper/Purpur, con replay y segundo reinicio. El panel gráfico de filtros sigue sujeto a los escenarios de alcance documentados.
- [ ] La GUI permite activar/desactivar módulos y reglas. La creación de expresiones Regex complejas, condiciones encadenadas, grupos de comandos y acciones personalizadas sigue requiriendo YAML; no se debe prometer un editor visual para esas capacidades todavía.
- [ ] Ejecutar benchmarks reproducibles de latencia/CPU/memoria con tráfico sintético en el servidor Paper local del laboratorio; repetir exactamente las mismas condiciones al comparar versiones.
- [ ] Validar falsos positivos/negativos con un corpus multilingüe y casos adversariales, no solo pruebas unitarias de helpers.

- [ ] Probar flujos de `chat-bot-flows.yml`: Regex con presupuesto, condiciones, variables, rutas encadenadas y botones de sugerencia con allowlist exacta.
- [ ] Probar persistencia de `chat-bot-data.yml`, TTL, límites, archivo corrupto y apagado durante guardado pendiente.

- [ ] Verificar servicios Bukkit de SourceChatAPI/SourceMailAPI, límites de hilo y entrega de canal respetando permisos y privacidad.


## Diccionario multilingüe y normalización

- [ ] Revisar `/sourcechat filter stats`: términos únicos por paquete, duplicados, rechazados y límites.
- [ ] Revisar muestras legítimas y ofensivas de cada idioma habilitado.
- [ ] Medir evasiones con separadores, repetición, acentos, Unicode y leetspeak.
- [ ] Confirmar que las excepciones de `word-whitelist` no anulan coincidencias parciales.
- [ ] Confirmar que el número de términos fuente no se presenta como número de variantes detectadas.


## Módulo de toxicidad

- [ ] Verificar permisos independientes `sourcechat.bypass.filter.toxicity`.
- [ ] Verificar que amenazas e intimidación solo generen alertas por defecto.
- [ ] Verificar cobertura en chat, mensajes privados, libros, carteles y yunques.

- [ ] Probar añadir/eliminar términos desde la GUI con permisos y formato `idioma:término`.
- [ ] Con listas `words`, `languages` y `word-whitelist` por encima de sus límites, confirmar que la GUI rechaza la edición sin truncar ni sobrescribir el YAML original.
- [ ] Confirmar que un paquete YAML dañado no se sobrescribe al editar el diccionario.
- [ ] Confirmar que no se pueden añadir términos inválidos, duplicados ni superar `max-words`.
- [ ] Cargar YAML sobredimensionados de diccionario, excepciones y reglas: comprobar que se aplican los límites documentados y se informa qué entradas se ignoran.
- [ ] Cargar listas sobredimensionadas de comandos globales, listas por grupo, subcomandos, exclusiones de CommandSpy, nombres de clientes y TLD: comprobar topes y avisos; confirmar que las primeras entradas válidas conservan su comportamiento.

- [ ] Confirmar que `/helpop`, mensajes privados y SourceMail aplican los módulos de moderación correspondientes.
- [ ] Confirmar que los filtros censuran contenido privado sin reenviarlo a logs/Discord ni exponerlo a otros jugadores.

- [ ] Revisar falsos positivos de reglas de amenazas e intimidación en ES/EN/PT/FR/DE/RU/IT/NL/PL/TR con contexto conversacional real.
- [ ] Comprobar normalización de homoglifos, ligaduras de compatibilidad NFKD y caracteres suplementarios Unicode sin dividir pares sustitutos.

- [ ] Probar desde GUI añadir/eliminar excepciones exactas; confirmar que una excepción parcial no anula una palabra o frase más larga.
- [ ] Confirmar que una whitelist de frase acepta sus separadores visuales pero no exime la misma secuencia concatenada como una sola palabra.
- [ ] Cambiar el permiso `sourcechat.bypass.filter.toxicity` con un nombre de yunque sin modificar y confirmar que el resultado cacheado se invalida correctamente.
- [ ] Recargar filtros con un nombre de yunque previamente evaluado y confirmar que la decisión usa las reglas nuevas.
- [ ] Confirmar que la lista de excepciones respeta el límite de 500 entradas y no sobrescribe YAML dañado.


## Laboratorio extendido de dos horas — ejecución 49218908969

- [x] El job `paper-integrations-and-load` terminó con `success` en Paper 1.21.11 y Java 21.
- [x] Maven: 152 pruebas, 0 fallos, 0 errores y 0 omitidas; `BUILD SUCCESS`.
- [x] Ocho clientes Mineflayer completaron 7.200 segundos de carga sintética y enviaron 10.290 mensajes benignos ES/EN.
- [x] El mismo recorrido verificó SourceMail GUI, escrow, retirada del objeto del remitente, reclamación exacta, bloqueo de reclamación duplicada y recuperación tras `/sourcechat reload`.
- [x] LuckPerms, Vault/Economy, PlaceholderAPI y Discord Gateway entrante autenticaron/conectaron; Discord saliente confirmó respuesta HTTP 2xx.
- [x] Se subió el artefacto `sourcechat-preproduction-lab` con logs, resumen de clientes, heap, memoria nativa y señales de estabilidad: [artefacto 16726363213](https://github.com/Mine-Source/Source-Chat/actions/runs/49218908969/artifacts/16726363213).
- [x] Esta ejecución acredita carga sintética de dos horas en laboratorio, no uso real de jugadores ni prueba multidiaria. La terminación abrupta de Paper durante cada frontera de persistencia de inventario quedó certificada posteriormente en las matrices E1–E5/C1–C6; no demuestra pérdida física de energía.


## Revalidación de seguridad Discord — commit c602911fa04ec26901e4cd20afa0bf5c80adb49e

- [x] Build & Release #1738 terminó con éxito: compilación, suite de pruebas, smoke test Paper 1.21.11 y subida del JAR. [Ejecución #49250295132](https://github.com/Mine-Source/Source-Chat/actions/runs/49250295132).
- [x] La suite incluye pruebas de fail-closed para rutas sin confianza, sin autorización explícita de retransmisión, autores bot y contenido vacío; también cubre el límite de cinco mensajes por diez segundos y su concurrencia.
- [ ] La ejecución de integración #159 ([#49249941479](https://github.com/Mine-Source/Source-Chat/actions/runs/49249941479)) fue cancelada; no cuenta como validación superada. Debe repetirse.
- [x] La integración de moderación externa con Filters está implementada y tiene pruebas unitarias deterministas. [ ] La E2E con el transporte simulado HTTP/WebSocket local y el crash abrupto de SourceMail continúan pendientes para el bloque especial de certificación.

## Revalidación final de seguridad Discord — 14 dic 2026

- [x] Build & Release #1744 terminó correctamente en el commit `ee30eb386f4fd2d831f4ce73dffef624c18a1bce`: 154 pruebas, 0 fallos, 0 errores y 0 omitidas; `BUILD SUCCESS`.
- [x] Smoke test real de arranque en Paper 1.21.11 build 133: SourceChat 4.1.1 habilitó correctamente y completó `/sourcechat info` y `/sourcechat reload`.
- [x] El JAR se conservó como artefacto de CI [SourceChat #16734147724](https://github.com/Mine-Source/Source-Chat/actions/runs/49252831860).
- [x] La suite incluye 15 pruebas de `DiscordGatewayTest`, incluidas las guardas de retransmisión a consola opt-in explícita.
- [x] La moderación externa Discord → Filters está integrada y tiene pruebas unitarias; esta ejecución histórica no valida el transporte E2E contra el simulador HTTP/WebSocket local que se usará en la certificación. [ ] Spigot sigue sin soporte confirmado; Purpur tiene smoke positivo. [ ] El crash abrupto de Paper durante transacciones de inventario de SourceMail sigue pendiente.

## Integración de moderación externa Discord — 14 dic 2026

- [x] Se añadió `Filters.checkExternalContent`: análisis en hilo principal, sin crear jugador ficticio ni atribuir puntos, historial, comandos, alertas o sanciones a los receptores.
- [x] Los módulos globales activos `security`, `client`, `advertisement`, `offense` y `toxicity` aplican sus regex, normalización, whitelist y presupuesto. `BLOCK` y `WARN` bloquean; `REPLACE` transforma el texto.
- [x] Si una regla activa requiere mundo o `except-permission`, la entrada externa se bloquea preventivamente porque Discord no aporta ese contexto. El módulo `user` y su historial de spam por jugador no se ejecutan.
- [x] El Gateway resuelve la instancia de Filters dentro del hilo principal para evitar lectura concurrente de la referencia del módulo. Sin Filters, solo se permite el fallback si `trusted: true` y `allow-unmoderated: true` están configurados explícitamente.
- [x] Build & Release #1753 terminó correctamente en el commit `6388fd9c1671158cf803f15a41ea92d5b4a3b98b`: 158 pruebas, 0 fallos, 0 errores, 0 omitidas; Paper 1.21.11 build 133 inició SourceChat 4.1.1, ejecutó `/sourcechat info` y `/sourcechat reload`; JAR [artefacto 16735450967](https://github.com/Mine-Source/Source-Chat/actions/runs/49254556035).
- [ ] Aún falta la prueba E2E completa contra el simulador local de Gateway/HTTP que verifique bloqueo y reemplazo; no se utilizarán cuentas ni canales externos de Discord.
- [ ] La compatibilidad Spigot y la terminación abrupta de Paper en cada frontera de persistencia de SourceMail siguen pendientes; Purpur ya pasó el smoke test básico.

## Matriz de compatibilidad de plataformas — 14 dic 2026

- [x] Se añadió `.github/workflows/platform-compatibility.yml` para compilar una vez y probar el mismo JAR en tres servidores separados: Paper 1.21.11, Purpur 1.21.11 y Spigot 1.21.11 construido con BuildTools.
- [x] Cada servidor debe iniciar SourceChat 4.1.1, responder `/sourcechat info`, completar `/sourcechat reload` y no registrar errores de enlace como `NoClassDefFoundError` o `NoSuchMethodError`.
- [x] Primera ejecución de matriz #49255499061: Paper 1.21.11 y Purpur 1.21.11 completaron correctamente arranque, `/sourcechat info` y `/sourcechat reload`.
- [x] Spigot 1.21.11 construido mediante BuildTools y arrancado, pero SourceChat **falló al habilitarse** con `NoClassDefFoundError: net/kyori/adventure/text/event/HoverEventSource`. Evidencia: [artifact sourcechat-spigot-smoke](https://github.com/Mine-Source/Source-Chat/actions/runs/49255499061).
- [x] Revalidación #49258655440 en commit `b1e10290fce982748b941180c6a9c7c5f05c1804`: Paper y Purpur volvieron a pasar; Spigot volvió a fallar al habilitar SourceChat con el mismo `NoClassDefFoundError: net/kyori/adventure/text/event/HoverEventSource`. El artefacto [16737092467](https://github.com/Mine-Source/Source-Chat/actions/runs/49258655440/artifacts/16737092467) conserva el log. La nueva aserción de CI ahora imprime el registro completo al fallar.
- [x] Se documentó la causa y el plan de portabilidad en `docs/SPIGOT_COMPATIBILITY_AUDIT.md`. El soporte Spigot no se declara hasta separar el listener Paper `AsyncChatEvent`, crear backend de mensajería multiplataforma y auditar las demás APIs Paper-only.
- [x] Se configuró `cancel-in-progress: false` para que los nuevos commits no cancelen una matriz que ya está ejecutando pruebas.
- [x] Build & Release #49256508967, commit `3c7119dd4cba54cab101048e22f4cc4bd74de953`: build, suite Maven y smoke test Paper 1.21.11 completados correctamente; publicación de release omitida por tratarse de rama de trabajo.
- [ ] Esta matriz valida arranque y comandos básicos, no todas las funciones en cada fork.

## Moderación externa Discord — pruebas deterministas

- [x] Se extrajo el motor de moderación de contenido externo a `Filters.evaluateExternalContent`, una ruta pura que reutiliza normalización, límites regex, allowlists, reglas y sustitución sin crear un jugador Bukkit ni ejecutar sanciones.
- [x] El adaptador real `checkExternalContent` exige hilo principal y pasa únicamente los módulos realmente habilitados en la configuración. Se añadió prueba de selección de módulos para evitar moderar categorías desactivadas.
- [x] Pruebas añadidas para BLOCK, WARN, REPLACE de todas las coincidencias, reglas dependientes de mundo (fail-closed), REPLACE de anuncios (sigue bloqueando), módulos desactivados y entrada nula.
- [x] CI #49257417302, commit `a542a1e564966163c00d8e0ae457588d2f1dd963`: `mvn verify` completó con **164 pruebas, 0 fallos, 0 errores y 0 omitidas**; Paper 1.21.11 build 133 habilitó SourceChat 4.1.1 y completó `/sourcechat info` y `/sourcechat reload`.
- [x] La prueba explícita de agotamiento del presupuesto regex también pasó dentro de las 53 pruebas de `FiltersRegexTest`.
- [x] Revalidación posterior, commit `b1e10290fce982748b941180c6a9c7c5f05c1804`, Build & Release #49258655564: **165 pruebas, 0 fallos, 0 errores y 0 omitidas**; incluye sustitución externa con Unicode expandido (`ß → ss`) conservando emoji y límites UTF-16. Paper 1.21.11 build 133 inició SourceChat 4.1.1 y completó `/sourcechat info` y `/sourcechat reload`.
- [ ] La E2E con un mensaje real de Discord desde un autor no-bot sigue pendiente.


## Evidencia del laboratorio prolongado — 15 de diciembre de 2026

**Validación automatizada completada**

- Run: [49481595639](https://github.com/Mine-Source/Source-Chat/actions/runs/49481595639), HEAD `2e627f2`, duración de dos horas, Paper 1.21.11.
- Ocho clientes Mineflayer offline (dos roles de prueba y seis generadores), 10.290 mensajes.
- SourceMail: adjunto real desde GUI, escrow, retiro del inventario del emisor, persistencia del adjunto tras reload, reclamación única y rechazo de reclamación duplicada.
- LuckPerms: grupos/permisos, denegación sin permiso y autorización administrativa.
- Vault/Economy: saldo, pago y recepción. PlaceholderAPI verificado.
- Filtros: mensajes benignos permitidos; regla de toxicidad configurada en alerta-only.
- Discord: Gateway entrante conectado y webhook saliente respondió HTTP 204.
- Muestra final: 20 TPS, tick mediano 2,7 ms y p95 3,8 ms en ventana de un minuto. No se detectaron OutOfMemoryError, excepciones ni `Can't keep up`.
- Se archivaron 241 muestras de heap y Native Memory Tracking. Estos datos describen esta corrida sintética, no garantizan ausencia universal de fugas.
- Artefacto: [sourcechat-preproduction-lab](https://github.com/Mine-Source/Source-Chat/actions/runs/49481595639/artifacts/16860067648), disponible hasta el 29 de diciembre de 2026.

- Laboratorio del HEAD `b09b037`: run pendiente/en cola. La ejecución prolongada completada arriba corresponde a `2e627f2`; no se atribuyen sus resultados al código más reciente.

**Límites aún abiertos:** los clientes usaron modo offline y no sustituyen aceptación manual con cuentas autenticadas reales. No se ejecutó una caída abrupta del proceso durante una reclamación de adjunto; la persistencia se verificó mediante reload controlado. Spigot sigue validando solo el rechazo preventivo por falta de Adventure, no el funcionamiento del plugin.


## Independencia respecto a otros plugins Source

- [ ] Arrancar SourceChat solo, sin SourceAdmin ni SourceCore; probar chat público, canales, `/msg`, `/reply`, `/conv`, SourceMail, filtros y moderación local.
- [ ] Confirmar que `plugin.yml` no declara SourceAdmin como `depend` ni `softdepend`.
- [ ] Confirmar que SourceChat no consulta el permiso `sourceadmin.muted` ni importa clases o APIs de SourceAdmin.
- [ ] Instalar SourceAdmin junto a SourceChat y comprobar que ambos arrancan sin registrar comandos duplicados.
- [ ] Retirar SourceAdmin y confirmar que SourceChat continúa funcionando sin errores.
- [ ] Probar `/chatmute` y `/chatunmute`: deben bloquear/restaurar chat público, mensajes privados y SourceMail según la configuración local, sin afectar el estado de otros plugins.
- [ ] Confirmar que SourceChat no registra `/mute`, `/unmute`, `/helpop` ni `/staffchat`; esas herramientas administrativas no son responsabilidad de SourceChat.
- [ ] Instalar un proveedor externo de sanciones y verificar únicamente sus propias funciones. No afirmar que SourceChat sincroniza sanciones globales con mensajes privados/SourceMail hasta disponer de un adaptador probado.


### Evidencia funcional consolidada — 2 de enero de 2027

- [x] Run 53290277210: build + Paper + Purpur + Spigot, todos completados con éxito.
- [x] 310 pruebas Maven: 0 fallos, 0 errores, 0 omitidas.
- [x] Paper: guardado deshabilitado, playerdata corrupto y directorio no escribible; SourceMail falla cerrado y conserva el objeto.
- [x] Matriz de terminación forzada del proceso Paper/Purpur E1–E5/C1–C6 con reinicio del mismo directorio, auditoría de inventarios/mailbox, replay bloqueado y segundo reinicio idempotente: aprobada, 22/22 en [run 53297788352](https://github.com/Mine-Source/Source-Chat/actions/runs/53297788352).


## Reconciliación vigente — aceptación final 4.9 (2 de enero de 2027)

Esta sección es la referencia de estado más reciente y **prevalece sobre los pendientes históricos anteriores** cuando existe evidencia posterior. El detalle está en [BLOCK_4_9_FINAL_ACCEPTANCE.md](docs/audits/BLOCK_4_9_FINAL_ACCEPTANCE.md).

- [x] SourceMail E1–E5/C1–C6, SIGKILL real Paper/Purpur, mismo directorio, inventarios/mailbox y recuperación: aprobado.
- [x] Replay y segundo reinicio de E1–E5/C1–C6: 22/22 Paper/Purpur, [run 53297788352](https://github.com/Mine-Source/Source-Chat/actions/runs/53297788352). No queda pendiente el crash recovery de SourceMail.
- [x] Corpus adversarial de normalización extendido con NFD/NFC, sharp-s, fullwidth, homógrafos cirílicos/griegos, caracteres de formato invisibles, leetspeak y separadores. Esto refuerza regresiones; no equivale a un corpus lingüístico independiente/exhaustivo.
- [x] Hallazgo de despacho `/chatmute`/`/chatunmute` corregido en ejecución y TAB; prueba unitaria añadida. La E2E actual para silencio público en las tres plataformas, privados/SourceMail en Paper/Purpur y auditoría de acciones está en [run 53302757538](https://github.com/Mine-Source/Source-Chat/actions/runs/53302757538).
- [x] Nueva suite: **312 pruebas, 0 fallos, 0 errores, 0 omitidas** en el job build de [run 53302757538](https://github.com/Mine-Source/Source-Chat/actions/runs/53302757538).
- [x] Matriz funcional anterior al hallazgo de mute, run 53299867641: **success**; queda supersedida para aceptación final por la siguiente ejecución.
- [x] Matriz funcional corregida con E2E de mute/unmute en Paper/Purpur/Spigot: **success**, [run 53302757538](https://github.com/Mine-Source/Source-Chat/actions/runs/53302757538). Paper/Purpur bloquean chat público, privados y SourceMail; Spigot bloquea chat público; las tres auditan mute/unmute.
- [ ] Soak de dos horas con ocho clientes en la candidata corregida: [run 53302304270](https://github.com/Mine-Source/Source-Chat/actions/runs/53302304270); revisar logs, JSON, heap, memoria nativa y métricas antes de marcar aprobado.
- [x] Separación de SourceAdmin/SourceCore/SourceEconomy a nivel de descriptor y propiedad de comandos; la matriz funcional ejecuta SourceChat sin instalar SourceAdmin. No se afirma una prueba específica de coinstalación/retirada de SourceAdmin; el E2E actual valida silencio público en las tres plataformas y privados/SourceMail en Paper/Purpur.
- [x] Bootstrap online-mode=true en Paper/Purpur/Spigot, sin jugadores autenticados: [run 53302304258](https://github.com/Mine-Source/Source-Chat/actions/runs/53302304258).
- [ ] Sesión online-mode autenticada con cuenta real: no se ha ejecutado; requiere staging y cuenta de prueba del operador.
- [ ] Discord Gateway/webhook real: no se ha ejecutado; requiere `SOURCECHAT_DISCORD_TOKEN` y/o `SOURCECHAT_DISCORD_WEBHOOK` del operador. Discord continúa siendo opt-in.
- [ ] Soak multidiario/comunidad real: no se ha ejecutado; la prueba sintética de dos horas no lo sustituye.
- [ ] Pérdida física de energía/fallo de almacenamiento: fuera del alcance del runner; SIGKILL no prueba fsync físico.
- [x] Build, 312 pruebas, auditoría de dependencias/artefacto y SHA-256 del JAR candidato corregido: `839fd8b1147823404ea409a5a9e20b76484b34c8f01f0e3c8f14ed0de55bee19` en run 53302757538.
- [x] Compatibilidad bootstrap online-mode=true Paper/Purpur/Spigot: [run 53302304258](https://github.com/Mine-Source/Source-Chat/actions/runs/53302304258).
- [ ] Esperar la matriz funcional corregida y el soak de dos horas antes de declarar listo para publicar.

**Decisión registrada antes del cierre:** la matriz funcional, el build y la compatibilidad de plataformas ya estaban en verde. La sección siguiente actualiza el estado tras revisar el soak; prevalece sobre los pendientes históricos.


## Cierre de aceptación final 4.9 — 2 de enero de 2027

- [x] Soak Paper 1.21.11 completado en [run 53302304270](https://github.com/Mine-Source/Source-Chat/actions/runs/53302304270), HEAD `acb4529373a43a66abe379d2109fe19fd9713be9`, conclusión `success`.
- [x] Ocho clientes Mineflayer conectados y 10.248 mensajes benignos sintéticos ES/EN durante 7.200 segundos.
- [x] SourceMail GUI: escrow retiró el objeto al remitente; el destinatario reclamó exactamente un diamante; el segundo clic no duplicó; reload conservó el adjunto comprometido.
- [x] LuckPerms, Vault, EssentialsX y PlaceholderAPI; permisos admin/guest y regresiones benignas/warn-only verificadas.
- [x] Observabilidad revisada: 241 muestras heap en 2 h 00 min 35 s; 24 muestras de presión executor; 360 filas pipeline. TPS observado 19,7–20,0. Heap final 423 MiB (rango muestreado 413–966 MiB); Metaspace final ~189 MiB; memoria nativa comprometida en captura final 1.523.930 KiB.
- [x] Estabilidad: cero OutOfMemoryError, cero `Can't keep up`, cero excepciones y cero errores [ERROR]; executor final 0/2 workers, cola 0/128, 0 rechazos y 0 timeouts; apagado limpio.
- [x] Build del mismo HEAD: 312 pruebas, 0 fallos, 0 errores, 0 omitidas; `BUILD SUCCESS`.
- [x] Artefacto revisado: [sourcechat-preproduction-lab, ID 18473091425](https://github.com/Mine-Source/Source-Chat/actions/runs/53302304270/artifacts/18473091425), SHA-256 `7ad1520b6f058255b28fffe6d2a46452199f59aa37c5c344b672ad12edafc9b2`.
- [x] Aceptación automatizada de preproducción cerrada; detalle y límites en [BLOCK_4_9_FINAL_ACCEPTANCE.md](docs/audits/BLOCK_4_9_FINAL_ACCEPTANCE.md).
- [ ] No marcar como realizados: autenticación real Microsoft/Mojang, Discord real con secretos del operador, soak multidiario/comunidad y pérdida física de energía/fallo de dispositivo. Son validaciones externas posteriores.
- [x] Estable 4.1.1 / build-1275 preservada; no se publicó una nueva release ni se hizo limpieza de releases.

**Decisión:** certificación automatizada de preproducción aprobada. La publicación de 4.2.0 queda como decisión separada; este cierre no publica una release automáticamente.\n