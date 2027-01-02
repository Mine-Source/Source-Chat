# Laboratorio de preproducción de SourceChat

El workflow `.github/workflows/preproduction-integration.yml` conserva la evidencia histórica de un servidor temporal Paper 1.21.11 en GitHub Actions. Esa evidencia no será el entorno de certificación final: el nuevo bloque de pruebas usará un laboratorio aislado controlado por Mine Source, sin instalar nada en el servidor del usuario ni depender de un servidor externo de staging.

## Dependencias descargadas

- Paper 1.21.11 (build estable publicada por PaperMC; SHA-256 verificado).
- LuckPerms (release compatible con Paper 1.21.11 desde Modrinth; SHA-1 verificado).
- Vault 1.7.3 (release oficial de MilkBowl/Vault).
- EssentialsX (release compatible con Paper 1.21.11; SHA-1 verificado) como proveedor real de economía para Vault.
- PlaceholderAPI (release compatible con Paper 1.21.11; SHA-1 verificado).
- SourceChat construido en el mismo job con Java 21.

Los plugins se descargan durante la ejecución, no se guardan ni redistribuyen dentro del repositorio. El workflow falla si no encuentra un release compatible o si un hash no coincide.

## Escenarios automatizados

1. Arranque y habilitación conjunta de las cinco piezas (Paper, LuckPerms, Vault, EssentialsX, PlaceholderAPI y SourceChat).
2. LuckPerms: creación de un grupo y asignación de permisos a un usuario real del servidor.
3. PlaceholderAPI: ejecución de `/papi parse` sobre la expansión `%sourcechat_language%`.
4. Vault + EssentialsX: entrega de saldo inicial, consulta desde `/coins`, pago con `/pay` y verificación del saldo recibido.
5. Multijugador: ocho clientes Minecraft offline-mode con Mineflayer, dos perfiles de permisos y seis emisores de chat.
6. Permisos de moderación: un jugador sin `sourcechat.filter.stats` no debe obtener estadísticas; el usuario al que LuckPerms concede el permiso sí debe poder consultarlas.
7. Carga: quince minutos de mensajes sintéticos benignos en español e inglés, con ocho clientes y una cadencia por cliente que respeta el cooldown configurado.
8. Evidencia: logs de Paper, señales de estabilidad, treinta y una muestras de heap Java espaciadas 30 segundos, muestras de TPS/MSPT de Paper y resumen de clientes/mensajes como artefacto descargable.

## Discord

La evidencia histórica de GitHub Actions incluyó ejecuciones antiguas que utilizaron webhook y Gateway reales. Ese transporte ya no forma parte del workflow histórico activo y no se requieren secretos de Discord para el desarrollo ni la certificación.

En el bloque especial, Discord se validó con simuladores locales del webhook HTTP y del Gateway WebSocket, sin conectarse a cuentas, servidores ni canales externos. Las pruebas cubren handshake, heartbeat, secuencias, reconexión, autenticación simulada, payloads válidos/malformados, rutas confiables, moderación, rate limits y errores HTTP. Esto acredita el contrato del transporte y las políticas de SourceChat, pero no la disponibilidad del servicio real de Discord.

En producción, las credenciales se proporcionarán exclusivamente mediante `SOURCECHAT_DISCORD_WEBHOOK` y `SOURCECHAT_DISCORD_TOKEN`. Los campos `discord.webhook-url` y `discord.inbound.bot-token` se ignoran; elimina los secretos antiguos de los archivos. Nunca subas tokens, webhooks ni logs que puedan contenerlos a commits, issues o artefactos.

## Límites y honestidad de resultados

- La carga sintética de quince minutos mejora la observación de estabilidad y tendencias de heap/MSPT, pero no reproduce el comportamiento de una comunidad real ni sustituye un benchmark de horas/días con Spark.
- El corpus benigno sirve para detectar fallos groseros y regresiones, no para aprobar falsos positivos/negativos de vocabularios multilingües. No se usan insultos ni amenazas reales en la prueba de carga.
- Las transiciones de escrow de SourceMail tienen pruebas deterministas de cada estado y ventana de recuperación. Los snapshots de mail.yml escriben el temporal mediante FileChannel y fuerzan su contenido antes del reemplazo; el fsync del directorio se intenta cuando la plataforma lo permite. Este laboratorio no mata la JVM exactamente entre cada escritura del inventario y cada fsync; para esa prueba destructiva se necesita un harness de inyección de fallos en la capa de persistencia, que no debe improvisarse manipulando el inventario de un servidor en ejecución.
- Las pruebas automatizadas también fuerzan un fallo antes del reemplazo (ruta temporal ocupada por un directorio) y verifican que el snapshot anterior permanece intacto; otra prueba comprueba que un payload UTF-8 con acentos, cirílico y emoji se escribe completo. Son pruebas de fallo de E/S en el límite del archivo, no equivalen a `SIGKILL`, pérdida de energía ni a una transacción real de inventario Bukkit.
- Se añadió un harness de proceso hijo que ejecuta `Runtime.halt` sin shutdown hooks en cuatro fronteras de persistencia: durante una escritura temporal parcial, después de completar el temporal pero antes de `force(true)`, después de forzar el temporal y antes del reemplazo, y después del reemplazo atómico y antes del fsync del directorio. La regresión verifica que una caída durante la escritura o antes del reemplazo conserva el snapshot anterior, y que una caída posterior al reemplazo deja el snapshot nuevo completo. Esto simula terminación abrupta de la JVM en esos puntos, pero no reproduce pérdida de energía, cachés del dispositivo, fallos del sistema de archivos ni cada ventana de mutación del inventario Bukkit.
- Las credenciales reales de Discord, la configuración exacta del servidor final y la evaluación humana del filtro siguen siendo datos externos que el repositorio no puede inventar.
- Un workflow verde demuestra únicamente los escenarios descritos aquí. No significa que SourceChat esté certificado para producción.

## SourceMail: recuperación tras /sourcechat reload — aprobada

Ejecución aislada exitosa [#49174071516](https://github.com/Mine-Source/Source-Chat/actions/runs/49174071516), commit `6fc20ae9a2ec0ba657213ad86f2c74217ba17095`; evidencia [sourcechat-preproduction-lab #16702182316](https://github.com/Mine-Source/Source-Chat/actions/runs/49174071516/artifacts/16702182316). El artefacto `client-test-summary.json` registra explícitamente `sourceMailReloadRecoveryPreservedCommittedAttachment: true`.

- Ocho clientes conectados; 1.290 mensajes sintéticos benignos ES/EN durante 900 segundos.
- El remitente adjuntó el diamante, el escrow lo retiró del inventario, se ejecutó `/sourcechat reload` con el mensaje comprometido aún sin reclamar y el destinatario pudo volver a abrirlo en la GUI.
- El destinatario reclamó el adjunto y la repetición del clic no produjo una segunda entrega (`sourceMailDuplicateClaimBlocked: true`).
- Build/test, Paper, integraciones, permisos, Vault/Economy, PlaceholderAPI y Discord Gateway/webhook completaron el escenario; webhook saliente HTTP 2xx.
- Se recogieron 31 muestras de heap a intervalos de 30 segundos; no se observó `OutOfMemoryError` ni `Can't keep up` en las señales archivadas. La prueba duró 15 minutos, no horas/días.
- El servidor del laboratorio usa `online-mode=false` para los clientes sintéticos y EssentialsX avisa que falta userdata; esto no valida autenticación online ni reemplaza staging. SourceChat también detecta el conflicto de `/info` con EssentialsX y conserva `/sourcechat:info`.

Esta prueba acredita recuperación tras el comando de recarga en un servidor vivo. **No acredita caída abrupta de JVM durante mutaciones reales del inventario ni pérdida de energía.**

## Ejecución

Se ejecuta automáticamente al subir commits a `feature/**` y puede lanzarse manualmente desde Actions. Cada ejecución conserva un artefacto `sourcechat-preproduction-lab` durante 14 días.


## Resultados registrados: laboratorio extendido #93

Ejecución exitosa [#93](https://github.com/Mine-Source/Source-Chat/actions/runs/48942337594), commit `64017099855bec60df2a675bb35a0fdffbbd1bcd`. El artefacto [sourcechat-preproduction-lab #16603871375](https://github.com/Mine-Source/Source-Chat/actions/runs/48942337594/artifacts/16603871375) contiene el log, resumen de clientes, 31 muestras de heap y memoria nativa.

- Ocho clientes conectados (dos perfiles de permisos y seis emisores); 1.290 mensajes sintéticos benignos ES/EN durante 900 segundos.
- LuckPerms: grupo de laboratorio y permisos creados; el perfil sin permiso no obtuvo estadísticas y el autorizado sí.
- Vault + EssentialsX: consulta de saldo y transferencia `/pay` verificadas desde los clientes.
- PlaceholderAPI: `%sourcechat_language%` resolvió `es`.
- Moderación: corpus benigno de regresión entregado; una regla de amenaza sintética se registró como `warn` y el mensaje siguió visible, conforme al comportamiento predeterminado.
- Discord saliente: 58 entregas HTTP 204 registradas en esta ejecución anterior. La ejecución #104 posterior sí verificó `Discord entrante conectado.` y recibió mensajes del canal configurado.
- TPS observado: 20,0. En las muestras de Paper, el p95 de tick de 10 s quedó entre 1,2 y 2,8 ms; el p95 de ventana de 1 min tuvo un máximo de 20,9 ms. Hubo picos máximos aislados de tick, por lo que estos datos no equivalen a un perfil de carga de producción.
- Heap usado en 31 muestras: 437.954–959.359 KB (~428–937 MB); muestra final tras la carga: 665.431 KB (~650 MB). Native Memory Tracking registró ~1,46 GB comprometidos al cierre. Sin `OutOfMemoryError` ni `Can't keep up`.
- El servidor temporal usó `online-mode=false` para permitir los clientes sintéticos; esto no prueba autenticación online ni seguridad de una instalación pública. EssentialsX informó que no había userdata y SourceChat avisó que `/info` ya estaba registrado, por lo que quedó disponible bajo `/sourcechat:info`; son advertencias del entorno de prueba, no fallos de arranque.

El resultado acredita los escenarios anteriores únicamente. No acredita pérdida de energía real, pruebas prolongadas de horas/días, calidad del filtro ante conversaciones reales ni compatibilidad con la configuración final del servidor.


## Resultados registrados: ejecución anterior #104

Ejecución exitosa [48945497532](https://github.com/Mine-Source/Source-Chat/actions/runs/48945497532), commit `33c7823c76812c4809d0d834765cbf5e0d3f8693`. Artefacto [sourcechat-preproduction-lab #16605396434](https://github.com/Mine-Source/Source-Chat/actions/runs/48945497532/artifacts/16605396434).

- Ocho clientes simultáneos y 1.290 mensajes benignos ES/EN durante 15 minutos.
- LuckPerms, Vault/EssentialsX y PlaceholderAPI completaron sus escenarios; `/coins`, `/pay` y `%sourcechat_language%` funcionaron.
- Una amenaza sintética produjo `warn` sin bloquear el mensaje.
- Discord saliente: 59 entregas HTTP 204; el usuario confirmó que recibió los mensajes en Discord. El Gateway entrante se verificó después en el laboratorio #104: autenticación correcta, conexión al canal y recepción de mensajes.
- TPS observado entre 19,8 y 20,0; 31 muestras de heap entre ~460 y ~965 MB y ~607 MB al final. p95 de tick de 10 s hasta 5,8 ms; ventana de 1 min hasta 27,5 ms. Sin OOM ni `Can't keep up`.
- La corrección Unicode del escape/truncado de Discord está incluida en este commit y tiene pruebas de regresión para el límite de 1.024 caracteres y UTF-16 malformado.

Esta ejecución tampoco certifica configuración real del servidor final, falsos positivos/negativos con conversaciones de comunidad ni estabilidad de horas/días.


## Validación de código más reciente — CI #1682

Ejecución exitosa [#1682](https://github.com/Mine-Source/Source-Chat/actions/runs/48974339086), commit `a8438f8c650e931bfb6b7b8f75c92f0ef4fd1538`.

- Maven/Java 21: 146 tests, 0 fallos, 0 errores y 0 omitidos.
- Smoke test real sobre Paper 1.21.11 build 132: SourceChat 4.1.1 arrancó, `/sourcechat info` y `/sourcechat reload` respondieron y el servidor apagó limpiamente.
- JAR generado como artefacto [SourceChat #16616064383](https://github.com/Mine-Source/Source-Chat/actions/runs/48974339086/artifacts/16616064383).
- Este CI valida el commit de código indicado. Los cambios posteriores a README y checklist son documentación; su propio commit debe pasar su nuevo build/laboratorio.


## SourceMail GUI / adjuntos

El laboratorio Mineflayer ejecuta un recorrido con dos jugadores: provisiona un diamante en el inventario del remitente, lo adjunta con `/mail attach`, verifica que el objeto sale del inventario tras el escrow, abre el buzón y el detalle desde la GUI del destinatario, pulsa el botón de reclamar y confirma que el diamante llega al inventario receptor. La prueba valida el camino normal end-to-end; no sustituye pruebas de caída abrupta entre cada escritura de inventario y cada fsync ni un reinicio de servidor entre cada fase.


El escenario inspecciona explícitamente la ranura 10 del buzón, la ranura 15 del adjunto en el detalle y la ranura 16 de la acción de reclamar; después comprueba que se reclama exactamente un diamante y que el inventario del destinatario contiene exactamente una unidad, detectando pérdidas o duplicaciones. Si la GUI cambia de layout, el test falla en vez de aceptar un recorrido incompleto.

La carga de `mail.yml` valida que cada elemento de `messages` sea un objeto y que tenga un UUID válido y único antes de aceptar el archivo. Una fila malformada, un UUID inválido o uno duplicado deja SourceMail en modo seguro para no sobrescribir datos que podrían recuperarse manualmente.


## Protección de integridad SourceMail — Build & Release #49102470029

Ejecución exitosa [#49102470029](https://github.com/Mine-Source/Source-Chat/actions/runs/49102470029), commit `232e04b833f5cecd1b4d7e0b02788cef7a214fd5`.

- Maven/Java 21: 150 tests, 0 fallos, 0 errores y 0 omitidos.
- Smoke test Paper 1.21.11 build 133: SourceChat 4.1.1 arrancó y completó las comprobaciones de información y recarga.
- JAR generado como artefacto [SourceChat #16671272843](https://github.com/Mine-Source/Source-Chat/actions/runs/49102470029/artifacts/16671272843).
- Las pruebas nuevas rechazan filas YAML que no sean objetos, UUID inválidos y UUID de mensaje duplicados antes de aceptar el buzón.
- El cambio no habilita escritura cuando la carga detecta corrupción; mantiene el modo seguro para evitar sobrescribir datos recuperables.

Este build valida el guard de integridad y el smoke test. No sustituye la ejecución Mineflayer de la GUI ni la prueba de persistencia/crash del inventario.


## Laboratorio extendido #49100678807

Ejecución exitosa [#49100678807](https://github.com/Mine-Source/Source-Chat/actions/runs/49100678807), commit `0e3257f7f649e8014dd97ced879979ffe4f3049e`. Artefacto [sourcechat-preproduction-lab #16671092773](https://github.com/Mine-Source/Source-Chat/actions/runs/49100678807/artifacts/16671092773).

- Ocho clientes Mineflayer conectados y 1.290 mensajes benignos sintéticos enviados durante el período de carga de 15 minutos.
- LuckPerms y PlaceholderAPI pasaron sus comprobaciones de configuración y permisos; el corpus benigno y la regresión de amenaza sintética finalizaron sin fallos.
- Discord Gateway autenticó y conectó el bot al canal configurado.
- Discord saliente registró entrega HTTP 2xx.
- La ejecución terminó correctamente y subió logs, resumen de clientes, muestras de heap y memoria nativa.

Esta ejecución precede al nuevo escenario de SourceMail GUI; no valida todavía el envío/reclamación de adjuntos. Tampoco acredita estabilidad de horas/días ni una instalación online-mode de producción.


Verificación repetida del código actual de PR #50: ejecución exitosa [#49102668716](https://github.com/Mine-Source/Source-Chat/actions/runs/49102668716), commit `2e3334f663bd6977796c5e6e2c9ad03743f5b7c3`. Repite los 150 tests sin fallos y el smoke test Paper 1.21.11 build 133. JAR: [SourceChat #16671062494](https://github.com/Mine-Source/Source-Chat/actions/runs/49102668716/artifacts/16671062494). La ejecución valida el código del plugin; los cambios posteriores del workflow Mineflayer se validarán con un laboratorio nuevo.


La carga también rechaza un `mail.yml` existente de cero bytes como posible truncación; un archivo ausente sigue representando una instalación nueva. Se valida el tamaño permitido (1 byte a 16 MiB) con pruebas de límites.


La deserialización de adjuntos rechaza payloads nulos o que representen un objeto AIR, tanto durante la carga como antes de la reclamación; los tests cubren null, AIR y un diamante válido.


## Protección contra snapshots vacíos — Build & Release #49102984824

Ejecución exitosa [#49102984824](https://github.com/Mine-Source/Source-Chat/actions/runs/49102984824), commit `e771de223b5578c983ee9332c402e15cf86d39cd`.

- Maven/Java 21: 151 tests, 0 fallos, 0 errores y 0 omitidos.
- Smoke test Paper 1.21.11 build 133 aprobado: SourceChat 4.1.1 arrancó y completó información/recarga.
- JAR: [SourceChat #16671154179](https://github.com/Mine-Source/Source-Chat/actions/runs/49102984824/artifacts/16671154179).
- La prueba nueva valida que un archivo existente de cero bytes no se confunda con una instalación nueva; los archivos ausentes siguen siendo válidos para instalaciones nuevas.



La validación unitaria de adjuntos usa el par material/cantidad como entrada pura, sin construir un ItemStack que requiere un servidor Bukkit; la integración real de Mineflayer sí comprueba el objeto dentro de Paper.


La validación de adjuntos se mantiene independiente de Bukkit en pruebas unitarias: usa el nombre del material para rechazar `AIR`, `CAVE_AIR` y `VOID_AIR` sin requerir un servidor Bukkit inicializado. En runtime, el `ItemStack` real aporta su nombre y cantidad.


## Validación del guard de adjuntos AIR/nulos — Build & Release #49103395291

Ejecución exitosa [#49103395291](https://github.com/Mine-Source/Source-Chat/actions/runs/49103395291), commit `26eabd04c9f89150f06914900a717e62a7538c32`.

- 152 tests, 0 fallos, 0 errores y 0 omitidos.
- Maven/Java 21: `BUILD SUCCESS`.
- Smoke test Paper 1.21.11 build 133: SourceChat 4.1.1 arrancó y completó las comprobaciones de información y recarga.
- JAR: [SourceChat #16671956388](https://github.com/Mine-Source/Source-Chat/actions/runs/49103395291/artifacts/16671956388).
- El test unitario de payloads se desacopló de la API Bukkit para ejecutarse sin servidor; en runtime el ItemStack real se valida por nombre de material y cantidad.

La primera versión del test usó `Material` sin inicializar Bukkit y falló por el entorno de prueba. Se corrigió el test para no necesitar Bukkit; el build exitoso anterior valida el código corregido.


## SourceMail GUI E2E — laboratorio exitoso #49101987214

Ejecución completada correctamente [#49101987214](https://github.com/Mine-Source/Source-Chat/actions/runs/49101987214), commit `f6d2b7e790cb3bb4ffa6907ff30043a4eaec8b85`.

- Ocho clientes Mineflayer conectados.
- Recorrido SourceMail: se provisionó el diamante al remitente, se adjuntó mediante `/mail attach`, se verificó la retirada del inventario, el destinatario abrió inbox y detalle GUI, reclamó el adjunto y se confirmó su llegada al inventario.
- 1.290 mensajes benignos sintéticos durante 15 minutos; sin falsos positivos en el corpus ni regresión en la regla de amenaza configurada como alerta.
- LuckPerms, Vault/Economy y PlaceholderAPI completaron sus comprobaciones.
- Discord Gateway autenticado y webhook saliente con respuesta HTTP 2xx.
- Artefacto de evidencias: [sourcechat-preproduction-lab #16671054214](https://github.com/Mine-Source/Source-Chat/actions/runs/49101987214/artifacts/16671054214).

Esta ejecución comprobó el recorrido GUI básico. La aserción reforzada de entrega exacta [#49102851671](https://github.com/Mine-Source/Source-Chat/actions/runs/49102851671) terminó correctamente: el detalle GUI mostró un diamante y el inventario del destinatario terminó con exactamente uno; el laboratorio completó 1.290 mensajes/15 minutos, ocho clientes, integraciones LuckPerms/Vault/PlaceholderAPI y Discord Gateway + webhook HTTP 2xx. Build del mismo run: 150 tests sin fallos y `BUILD SUCCESS`. Evidencias: [#16671703171](https://github.com/Mine-Source/Source-Chat/actions/runs/49102851671/artifacts/16671703171). La repetición del mismo clic se validó posteriormente en [#49105160915](https://github.com/Mine-Source/Source-Chat/actions/runs/49105160915), descrita abajo.


La concurrencia del workflow de preproducción conserva el laboratorio activo y permite una ejecución pendiente para la revisión más reciente de la misma rama (`cancel-in-progress: false`). Así, una edición documental o una corrección nueva no corta una prueba Paper/Mineflayer de 15 minutos antes de que suba sus evidencias.


## Build del escenario de doble reclamación — #49105160914

La rama de validación basada en el mismo snapshot de código de PR #50 que contiene el replay del clic completó Build & Release [#49105160914](https://github.com/Mine-Source/Source-Chat/actions/runs/49105160914): 152 tests, 0 fallos, 0 errores, `BUILD SUCCESS` y smoke test Paper 1.21.11 build 133 con `/sourcechat info` y `/sourcechat reload`. JAR [#16672905204](https://github.com/Mine-Source/Source-Chat/actions/runs/49105160914/artifacts/16672905204).

## E2E de doble reclamación — #49105160915

Ejecución completada correctamente [#49105160915](https://github.com/Mine-Source/Source-Chat/actions/runs/49105160915), sobre la rama aislada `feature/sourcemail-pr50-double-claim-validation` y el commit de código `c9d9b89131ece438574de5bcb9ad2e0fe608188d`, que contiene la aserción de replay añadida a PR #50. El resumen descargable confirma ocho clientes (`LabAdmin`, `LabGuest` y seis emisores), 1.290 mensajes sintéticos ES/EN en 900 segundos, permisos admin/guest, escrow y retirada del diamante al remitente, reclamación del destinatario y `sourceMailDuplicateClaimBlocked: true`. El test repitió el clic en la ranura 16 después de la reclamación y exigió que el inventario siguiera conteniendo exactamente un diamante; de lo contrario el workflow fallaba. Discord Gateway autenticó y conectó; el webhook saliente devolvió HTTP 2xx. Evidencias [#16673097312](https://github.com/Mine-Source/Source-Chat/actions/runs/49105160915/artifacts/16673097312).

Las 31 muestras de heap se tomaron cada 30 segundos durante el laboratorio extendido; no se detectaron `OutOfMemoryError` ni `Can't keep up` en las señales extraídas. Esto no es una prueba de estabilidad de horas/días ni un benchmark de producción. La prueba de doble clic queda aprobada para este flujo GUI. Las pruebas de recuperación de transacciones de inventario con crash real se completaron posteriormente mediante la matriz E1–E5/C1–C6 y replay/segundo reinicio en Paper/Purpur; ver la sección de SIGKILL más abajo. La aceptación de la candidata actual todavía incluye el soak de dos horas y los límites externos detallados en `docs/audits/BLOCK_4_9_FINAL_ACCEPTANCE.md`.


## E2E de recarga con adjunto comprometido — aprobado

Ejecución exitosa [#49171091085](https://github.com/Mine-Source/Source-Chat/actions/runs/49171091085), sobre la rama aislada `feature/sourcemail-reload-recovery-lab-v2`, commit probado `4cd3f3f2187244fe47104550b92895b652518984`. Artefacto [sourcechat-preproduction-lab #16700364703](https://github.com/Mine-Source/Source-Chat/actions/runs/49171091085/artifacts/16700364703).

- El job completo terminó en `success`; Maven/Java 21: 152 tests, 0 fallos, 0 errores y 0 omitidos (`BUILD SUCCESS`).
- El código ejecutado crea el adjunto y lo deja comprometido en el buzón; antes de que el destinatario abra el correo, ejecuta `/sourcechat reload` y exige una nueva confirmación de `Configuración e idiomas recargados.` en el log.
- Después de la recarga, Mineflayer exige que el inbox muestre el correo, que el detalle presente exactamente un diamante en la ranura 15 y la acción de reclamar en la 16, y que el destinatario reciba exactamente un diamante.
- El mismo clic se repite y el test exige que el inventario siga conteniendo exactamente una unidad.
- Ocho clientes conectados, 1.290 mensajes benignos sintéticos ES/EN en 900 segundos, integraciones de permisos/economía/placeholders, Discord Gateway autenticado y webhook saliente HTTP 2xx.
- Las muestras de heap/memoria y logs se conservaron en el artefacto. El resumen JSON registra la reclamación única y la carga, pero no incluye un campo separado para la aserción de reload; esa comprobación queda respaldada por el código del test, el éxito del job completo y la ausencia de excepción.

Esta prueba acredita recuperación ante `/sourcechat reload` con el servidor vivo. No equivale por sí sola a un cierre abrupto de JVM entre escrituras de inventario. Esa frontera quedó cubierta posteriormente por la matriz real E1–E5/C1–C6 con `SIGKILL` en Paper/Purpur y replay/segundo reinicio, documentada abajo. La pérdida física de energía y el staging prolongado siguen fuera de lo demostrado.


## SourceMail: persistencia tras reinicio limpio de Paper — aprobada

Ejecución completa exitosa [#49177910943](https://github.com/Mine-Source/Source-Chat/actions/runs/49177910943), commit de laboratorio `fa27d90f6e761b8829adbc6f60649e9b43148c72`; artefacto [sourcechat-preproduction-lab #16703744801](https://github.com/Mine-Source/Source-Chat/actions/runs/49177910943/artifacts/16703744801).

- El workflow completo terminó en `success`: build, escenario de reinicio, integraciones Paper con ocho clientes y carga sostenida; el artefacto se subió correctamente.
- `lab-restart/restart-test-summary.json` registra los cinco flags en `true`: `cleanPaperRestart`, `sourceMailCommittedSnapshotBeforeRestart`, `sourceMailRestartPreservedCommittedAttachment`, `sourceMailRecipientClaimedExactlyOnce` y `sourceMailDuplicateClaimBlockedAfterRestart`.
- El log confirma arranque inicial de Paper, conexión de RestartSender y RestartGuest, envío del diamante y `/mail attach`, desconexión de ambos, `Stopping the server`, `Saving players`, `Saving worlds`, nuevo arranque de Paper con el mismo directorio y reconexión de ambos jugadores.
- Tras el reinicio, el test comprobó que el diamante no reapareció en el inventario del remitente, que el destinatario volvió a ver el adjunto en la GUI y que lo reclamó exactamente una vez; el segundo clic no duplicó el objeto.
- El mismo workflow completó las integraciones generales: ocho clientes, 1.290 mensajes benignos ES/EN en 900 segundos, permisos admin/guest y escenarios SourceMail de escrow, reclamación, doble clic y recuperación tras reload.

**Alcance:** esto valida un apagado limpio y reinicio del proceso Paper con persistencia en el mismo directorio. No simula `SIGKILL` durante la mutación del inventario, caída del host, pérdida de energía ni fallos de almacenamiento. Tampoco sustituye la prueba prolongada de horas/días ni staging con la configuración real.


## SourceMail: SIGKILL real en escrow y claim — aprobado

Ejecuciones de certificación:
- Escrow E1–E5: 10/10 cortes Paper/Purpur, [run 53295494703](https://github.com/Mine-Source/Source-Chat/actions/runs/53295494703).
- Claim C1–C6: 12/12 cortes Paper/Purpur, [run 53296196399](https://github.com/Mine-Source/Source-Chat/actions/runs/53296196399).
- Replay y segundo reinicio E1–E5: 10/10 Paper/Purpur, [run 53297788352](https://github.com/Mine-Source/Source-Chat/actions/runs/53297788352).
- Replay y segundo reinicio C1–C6: 12/12 Paper/Purpur, [run 53297778420](https://github.com/Mine-Source/Source-Chat/actions/runs/53297778420).

Cada escenario termina abruptamente el proceso real de Paper/Purpur, reinicia el mismo directorio y verifica los inventarios reales, `mail.yml`, el marcador PDC, el bloqueo de replay y la persistencia tras un segundo reinicio. El helper de laboratorio se inyecta solo en una copia desechable; no se empaqueta en el JAR de producción.

**Límite:** no simula pérdida física de energía, fallo del host o del dispositivo de almacenamiento. Tampoco sustituye una ventana de soak de horas/días.
