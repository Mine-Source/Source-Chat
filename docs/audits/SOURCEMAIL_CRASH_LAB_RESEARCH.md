# Investigación técnica — laboratorio de crash recovery de SourceMail

**Fecha:** 2027-01-02  
**Estado:** investigación y diseño del laboratorio; no es una certificación ejecutada.  
**Código revisado:** `main`, candidato `4.2.0-rc.1`.  
**Plataforma objetivo:** Paper 1.21.11; repetir matriz en Purpur 1.21.11 porque SourceMail también está soportado allí.

## 1. Hallazgo crítico previo a ejecutar la matriz

La investigación del código de Paper 1.21.11 encontró que no basta con envolver `Player.saveData()` en un `try/catch`:

1. `CraftPlayer.saveData()` delega la operación a `playerIo.save(ServerPlayer)`.
2. `PlayerDataStorage.save()` puede retornar inmediatamente cuando `SpigotConfig.disablePlayerDataSaving` está activado.
3. En la ruta normal, `PlayerDataStorage.save()` captura excepciones de serialización/escritura, las registra y no las propaga al plugin.
4. La API pública `Player.saveData()` devuelve `void`; su contrato documenta que guarda los datos del jugador en `<level-name>/playerdata/<uuid>.dat`, pero no expone un resultado de persistencia.

Fuentes de implementación de Paper 1.21.11:
- [CraftPlayer.saveData() — rama Paper 1.21.11](https://github.com/PaperMC/Paper/blob/ver/1.21.11/paper-server/src/main/java/org/bukkit/craftbukkit/entity/CraftPlayer.java)
- [PlayerDataStorage.save() — parche Paper 1.21.11](https://github.com/PaperMC/Paper/blob/ver/1.21.11/paper-server/patches/sources/net/minecraft/world/level/storage/PlayerDataStorage.java.patch)
- [Javadoc Paper 1.21.11: Player.saveData()](https://jd.papermc.io/paper/1.21.11/org/bukkit/entity/Player.html)
- [Configuración Paper/Spigot: players.disable-saving](https://docs.papermc.io/paper/reference/spigot-configuration/)

Paper documenta `players.disable-saving` como una opción que impide guardar datos de jugador (por defecto, `false`). En Paper 1.21.11 la implementación comprueba esa opción antes de intentar escribir.

### Por qué bloquea la certificación actual

En el escrow, `MailService.send(..., heldItem)` hace lo siguiente:

`prepared` en `mail.yml` → añade el marcador PDC al objeto → `sender.saveData()` → guarda `marked` → retira el objeto del inventario → `sender.saveData()` → guarda `committed`.

En la reclamación:

`claim-prepared` → añade el objeto marcado al inventario receptor → `recipient.saveData()` → `claim-added` → guarda `claimed` y elimina el adjunto del buzón → quita el marcador → `recipient.saveData()` → elimina el estado terminal.

El código actual avanza de estado cuando `saveData()` retorna. El `try/catch RuntimeException` que rodea esas llamadas no detecta los errores que Paper absorbe internamente.

Dos escenarios resultan peligrosos por inspección de código:

- **Escrow:** con el guardado desactivado o fallando, Paper puede conservar en playerdata el inventario antiguo mientras SourceMail guarda `committed`. Después de reiniciar, el objeto original puede seguir en el remitente y el adjunto estar disponible para el destinatario: posible duplicación.
- **Claim:** con el guardado desactivado o fallando, SourceMail puede persistir `claimed` y retirar el adjunto de `mail.yml`, aunque el objeto añadido al inventario no haya llegado a playerdata. Tras reiniciar, el estado puede indicar reclamación completada pero el objeto no existir: posible pérdida.

Estos escenarios se deducen del orden real de llamadas y del comportamiento de Paper; todavía deben convertirse en pruebas de regresión reproducibles. **No ejecutar ni certificar la matriz completa contra el código actual como si el simple retorno de `saveData()` demostrara persistencia.**

## 2. Corrección necesaria antes del laboratorio definitivo

Crear una frontera interna de persistencia de jugador (por ejemplo, `PlayerDataCommitVerifier`) y hacer que los cambios de fase dependan de una confirmación comprobable, no solo del retorno de la API.

### Contrato requerido

Para cada mutación de inventario:

1. Ejecutar `Player.saveData()` en el hilo principal.
2. Leer de vuelta el archivo playerdata real correspondiente al UUID del jugador y validar el estado esperado de inventario/PDC.
3. Confirmar que el identificador de transacción está presente exactamente donde se espera o ausente después de quitar el objeto/marcador.
4. Solo después de esa comprobación avanzar el estado de `mail.yml`.
5. Si el archivo no existe, no se puede leer, está malformado, no cambió al estado esperado o el guardado está desactivado, fallar cerrado: no comprometer el siguiente estado, no permitir que el destinatario reclame y conservar el journal/objeto para recuperación o intervención administrativa.

La lectura de vuelta debe decodificar el NBT real de playerdata y comprobar el inventario, no inferir éxito por la fecha de modificación, el tamaño del archivo ni por ausencia de una excepción. La ruta del archivo debe resolverse de forma correcta para el almacenamiento primario del servidor y para el UUID efectivo del jugador. Como SourceMail ya está limitado a Paper/Purpur, la implementación puede encapsular la lectura NBT en un adaptador Paper específico; no debe contaminar el backend nativo Spigot.

Para cada punto de persistencia, probar también:
- `players.disable-saving: true`: SourceMail no debe avanzar la transacción.
- Directorio `playerdata` de solo lectura durante una transacción: el error de Paper no debe convertirse en un falso éxito.
- Archivo playerdata ausente/ilegible/corrupto: SourceMail debe bloquear nuevas operaciones de adjuntos, conservar `mail.yml` y producir un diagnóstico accionable, sin borrar datos para “reparar” automáticamente.

La verificación de contenido permite asegurar el escenario de terminación del proceso. No debe anunciarse como garantía frente a pérdida física de energía: el contrato de `Player.saveData()` no promete por sí mismo un `fsync` del dispositivo. La garantía de `FileChannel.force(true)` documentada por Java se aplica a las actualizaciones realizadas mediante ese canal; no se debe asumir que abrir otro canal después fuerza retroactivamente las escrituras internas que Paper realizó con su propio canal.

## 3. Instrumentación sin añadir un kill switch al JAR distribuible

La recomendación es construir una **variante de laboratorio temporal** desde un checkout/copia aislada del commit que se va a certificar:

- Aplicar un parche temporal a una copia de `MailService.java` para insertar puntos de control después de cada escritura.
- El parche llama a un helper de laboratorio que escribe `checkpoint.json` (run ID, transacción, jugador, fase, PID y hashes de archivos) en un directorio de control y se queda bloqueado.
- Un controlador externo observa el checkpoint y termina el proceso Paper desde fuera.
- El JAR normal de producción no contiene comandos de crash, propiedades ocultas, kill switches ni hooks de prueba.
- El workflow conserva por separado el SHA-256 del JAR normal y del JAR instrumentado. El JAR instrumentado nunca se publica ni se adjunta como artefacto de release.

No es suficiente llamar `Runtime.halt()` dentro de la prueba actual de snapshots: esa prueba termina una JVM auxiliar que solo escribe YAML. La prueba nueva debe terminar un proceso Paper real que esté atendiendo a jugadores y ejecutando el método real de SourceMail.

### Controlador externo

Un job de Ubuntu en GitHub Actions puede ejecutar todo el ciclo dentro de un único runner efímero; no hace falta conectar un runner propio ni usar el servidor del usuario. El filesystem del job permanece disponible entre varias ejecuciones de procesos Paper dentro del mismo job.

1. Descargar una build estable **fijada** de Paper 1.21.11 y verificar su SHA-256. Registrar número de build, Java 21, checksum del servidor y checksum del JAR SourceChat normal.
2. Preparar un servidor aislado en `127.0.0.1`, con solo Paper, SourceChat y el plugin auditor de laboratorio. Usar dos jugadores offline-mode con nombres/UUID fijos, sin proxy ni plugins que alteren inventarios.
3. Crear una fixture de servidor cerrada limpiamente. Cada punto de corte debe comenzar desde una copia limpia de esa fixture.
4. Iniciar Paper como proceso hijo directo (por ejemplo, `ProcessBuilder`), no a través de un wrapper que pueda confundir el PID.
5. Con Mineflayer, conectar remitente y destinatario, iniciar el envío o la reclamación habitual desde el flujo público y esperar el checkpoint exacto.
6. Desde el controlador, terminar **ese PID** por fuerza (`Process.destroyForcibly()` o `kill -KILL PID` en Linux), esperar a que el proceso termine y verificar que no fue un `/stop` ni un cierre limpio.
7. No restaurar la fixture después del crash. Reiniciar el mismo servidor desde el mismo directorio de trabajo, con el mismo mundo, `playerdata`, `plugins/SourceChat/mail.yml` y el mismo JAR.
8. Inspeccionar primero los archivos persistidos. Después conectar al jugador implicado para ejecutar la recuperación normal de `PlayerJoinEvent`; esperar a que termine el ciclo de recuperación y ejecutar la auditoría en servidor.
9. Repetir la reclamación, desconectar/reconectar ambos jugadores y hacer un segundo reinicio limpio con el mismo directorio para comprobar idempotencia.

El controlador debe drenar logs a archivos sin bloquearse por stdout, tener timeout por arranque/cliente/checkpoint y abortar si el PID ya no corresponde al proceso Paper esperado. El job debe fallar si el servidor muestra un apagado ordenado o si no alcanza el checkpoint solicitado.

## 4. Auditor de objetos: identidad estable, no solo contar diamantes

El plugin auditor debe ser **exclusivo del laboratorio**. Antes de enviar, entrega al remitente un único objeto con una etiqueta PDC propia, por ejemplo `crashlab:token-id=<UUID>`. Ese UUID sigue al objeto en todas las copias serializadas; evita confundirlo con otros diamantes de la fixture.

El auditor recoge y escribe JSON de:

- Inventario del remitente: almacenamiento, armadura y mano secundaria.
- Inventario del destinatario: almacenamiento, armadura y mano secundaria.
- `mail.yml`: ID de mensaje, estado de transacción y si el adjunto serializado contiene el mismo `token-id`.
- Número de objetos con `token-id`, unidades totales y número de objetos que aún contienen `sourcechat:mail-transaction`.
- Estado de salud de almacenamiento de SourceMail y cualquier transacción pendiente.

La auditoría del objeto serializado debe usar `ItemStack.deserializeBytes` dentro del servidor Paper de laboratorio, o una herramienta NBT compatible con la versión fijada. No basta con buscar la palabra “diamond” en el YAML: el adjunto está codificado en Base64 y tiene metadatos.

### Invariantes después de completar la recuperación

1. El objeto identificado por `token-id` existe **exactamente una vez** entre inventario del remitente, inventario del destinatario y adjunto comprometido del buzón.
2. El objeto no queda con un marcador de transacción utilizable por el jugador tras la recuperación.
3. No quedan transacciones ambiguas en estados intermedios. Un correo `committed` sin reclamar es válido y debe contener exactamente una copia del objeto en el buzón.
4. Un replay del claim, reconectar jugadores o reiniciar una segunda vez no crea ni elimina otra copia.
5. Si el almacenamiento está dañado o no se puede confirmar, SourceMail falla cerrado y conserva la evidencia para resolverlo; no elige un resultado basándose en una suposición.

Durante `prepared`/ `marked` y `claim-prepared` puede existir temporalmente una copia serializada de recuperación además del objeto marcado. Por eso el conteo simple de bytes/copies **antes de recuperar** no es el criterio de aceptación. El criterio es que, una vez recuperado, haya exactamente un propietario efectivo y que el marcador esté limpio.

## 5. Matriz determinista de terminación

Cada fila se ejecuta como un caso independiente desde una fixture limpia. El controlador termina Paper después de que el punto indicado haya terminado y el checkpoint haya sido recibido.

### Escrow del remitente

| ID | Cortar después de | Estado persistido esperado antes del crash | Resultado tras recovery |
|---|---|---|---|
| E1 | Snapshot `prepared` de `mail.yml` | `prepared`; el remitente conserva el objeto original | Abortar; conservar objeto del remitente; no hay adjunto reclamable |
| E2 | `sender.saveData()` con el marcador añadido | Aún `prepared`; playerdata debe contener el marcador | Abortar; quitar marcador; conservar una unidad en remitente |
| E3 | Snapshot `marked` | `marked`; playerdata con objeto marcado | Abortar; quitar marcador; conservar una unidad en remitente |
| E4 | `sender.saveData()` tras retirar el objeto | Aún `marked`; playerdata ya no debe contenerlo | Completar escrow; exactamente una unidad queda reclamable en el buzón |
| E5 | Snapshot `committed` | `committed`; remitente sin objeto | Mantener adjunto reclamable; tras claim, una unidad en destinatario |

### Reclamación del destinatario

La fixture de cada caso empieza con un adjunto `committed` generado mediante el flujo real de escrow y guardado limpiamente.

| ID | Cortar después de | Estado persistido esperado antes del crash | Resultado tras recovery |
|---|---|---|---|
| C1 | Snapshot `claim-prepared` | `claim-prepared`; destinatario sin objeto marcado | Volver a `committed`; adjunto sigue reclamable una vez |
| C2 | `recipient.saveData()` tras añadir objeto marcado | Aún `claim-prepared`; playerdata contiene el marcador | Finalizar como reclamado; una unidad en destinatario, marcador eliminado |
| C3 | Snapshot `claim-added` | `claim-added`; objeto marcado persistido | Finalizar como reclamado; una unidad en destinatario |
| C4 | Snapshot `claimed` (adjunto eliminado, marcador aún en inventario) | `claimed`; objeto marcado persistido | Limpiar marcador; no recrear adjunto |
| C5 | `recipient.saveData()` tras quitar marcador | `claimed`; inventario conserva el objeto sin marcador | Limpiar estado terminal; objeto permanece en destinatario |
| C6 | Snapshot final sin estado terminal | Sin transacción activa; objeto guardado en destinatario | Mantener exactamente una unidad; replay no entrega otra |

**Criterio de aprobación:** las 11 filas pasan en Paper 1.21.11 y se repiten en Purpur 1.21.11; cero fallos, cero pérdidas, cero duplicados, cero marcadores bloqueando objetos al finalizar y artefactos por fila. Spigot no ejecuta SourceMail porque el backend nativo no carga el módulo; se mantiene su matriz funcional de subconjunto nativo por separado.

## 6. Pruebas negativas de persistencia

Además de los 11 cortes:

- **N1 — Guardado desactivado:** arrancar Paper con `players.disable-saving: true`. SourceMail debe rechazar el escrow/claim antes de avanzar estados que dependan de playerdata y comunicar que el guardado de jugadores está desactivado.
- **N2 — Directorio no escribible:** después de iniciar Paper y preparar el jugador, quitar temporalmente permiso de escritura a `playerdata/` en Linux. Ejecutar escrow y claim. Paper puede registrar el error sin propagarlo; SourceChat debe detectarlo mediante la verificación de persistencia y mantenerse en modo seguro.
- **N3 — Lectura/archivo inválido:** hacer ilegible o dañar una copia desechable de playerdata con un estado de transacción conocido. La recuperación no debe reclamar, eliminar ni sobrescribir el adjunto como si el resultado fuera seguro.
- **N4 — Reintento:** restaurar permisos/almacenamiento, reiniciar y comprobar que la transacción pendiente se resuelve una sola vez y que el buzón/objeto original siguen recuperables.

No se debe simular disk-full en el directorio real de producción. El job usa directorios temporales y datos descartables.

## 7. Alcance de la garantía

- `SIGKILL`/terminación forzada prueba caída del proceso Paper sin shutdown hooks. No simula que el kernel, la máquina virtual o el dispositivo pierdan energía.
- El crash después de que `Player.saveData()` retorna valida los límites de transacción solicitados. Un nivel avanzado adicional puede inyectar cortes dentro de `PlayerDataStorage.save()` —durante escritura del temporal y antes/después de `safeReplaceFile`—, pero requiere un Paper de laboratorio instrumentado/agent y debe registrarse como una matriz distinta.
- La escritura actual de `mail.yml` sí usa `FileChannel.force(true)`, reemplazo `ATOMIC_MOVE` y sincronización best-effort del directorio. No asumir que esa garantía se extiende al archivo playerdata escrito internamente por Paper.
- No afirmar protección frente a pérdida de energía física o fallo de almacenamiento si no existe una prueba separada de ese alcance.

## 8. Otras tareas para declarar el producto listo

La prueba SourceMail es el bloqueo crítico. Además, el checklist de preproducción conserva puntos que deben reconciliarse con las auditorías posteriores antes de dar una aceptación general:

1. **Protección del objeto marcado:** ejecutar E2E durante una transacción pendiente para shift-click, hotbar/número, drag, ender chest, hopper, drop, swap de mano, consumo, muerte y respawn. El código contiene listeners para varios de estos casos; falta conservar evidencia funcional adversarial completa.
2. **ChatBots persistentes:** comprobar `chat-bot-data.yml`, TTL, límites, archivo corrupto y apagado/crash con escrituras pendientes. La privacidad de FAQ/flows se probó en 4.5, pero no equivale a recuperación de persistencia del almacenamiento de flows.
3. **Moderación multilingüe:** un corpus benigno/adversarial revisado por humanos para ES/EN/PT/FR/DE/RU/IT/NL/PL/TR; documentar falsos positivos/negativos, normalización y alertas. Las pruebas unitarias y reglas sintéticas no miden por sí solas la calidad de moderación en conversaciones reales.
4. **Soak de servidor:** el laboratorio histórico de 15 minutos y ocho clientes es una buena señal básica, no una prueba de 2–24 horas ni de una comunidad grande. Ejecutar una sesión extendida si el objetivo es certificar estabilidad sostenida.
5. **Integraciones opcionales:** Discord se probó con mocks locales; una E2E con Gateway/webhook real requiere credenciales y un servidor/canal de staging controlado. No es un bloqueo para el núcleo si la integración queda deshabilitada/no configurada, pero sí para anunciarla como validada contra el servicio externo.
6. **Entorno final:** validar `online-mode=true`, UUID/identidad, permisos y configuración real. Los clientes Mineflayer de CI utilizan offline-mode aislado.
7. **Publicación:** reconciliar el checklist, volver a ejecutar build/funcional/compatibilidad sobre el commit final, revisar changelog/migraciones/rollback, comparar checksum del JAR y publicar solo cuando todos los bloqueos obligatorios estén cerrados.

Algunos puntos del checklist son históricos y pueden haber sido cubiertos en etapas posteriores. No se deben declarar pendientes por duplicado: hay que vincular evidencia actual de cada uno antes de cerrar la lista.

## 9. Estado honesto

En el código actual la matriz E1–E5/C1–C6 no está implementada ni ejecutada. Los 291 tests, la matriz funcional de tres plataformas y los smoke tests siguen siendo válidos para los escenarios cubiertos, pero **no demuestran el crash real de playerdata**.

La prioridad recomendada es: (1) resolver y probar la confirmación real de `Player.saveData()`; (2) añadir la instrumentación de laboratorio aislada; (3) ejecutar E1–E5/C1–C6 más N1–N4 en Paper y Purpur; (4) cerrar los restantes puntos de preproducción; (5) volver a certificar el artefacto final. Hasta entonces, 4.2.0-rc.1 sigue siendo candidata y la 4.1.1 permanece como versión estable.

## 10. Referencias técnicas externas

- [Paper 1.21.11 — Player Javadoc](https://jd.papermc.io/paper/1.21.11/org/bukkit/entity/Player.html): contrato de `saveData()` y ruta de playerdata.
- [Paper 1.21.11 — CraftPlayer.java](https://github.com/PaperMC/Paper/blob/ver/1.21.11/paper-server/src/main/java/org/bukkit/craftbukkit/entity/CraftPlayer.java): delegación de `saveData()` a `playerIo.save()`.
- [Paper 1.21.11 — PlayerDataStorage.java.patch](https://github.com/PaperMC/Paper/blob/ver/1.21.11/paper-server/patches/sources/net/minecraft/world/level/storage/PlayerDataStorage.java.patch): early return de `disablePlayerDataSaving`, escritura del snapshot del jugador y captura interna de excepciones.
- [Paper — configuración spigot.yml](https://docs.papermc.io/paper/reference/spigot-configuration/): `players.disable-saving` y su efecto sobre el guardado de datos de jugador.
- [Java 21 — Process.destroyForcibly()](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/Process.html#destroyForcibly()): terminación forzada y espera mediante `waitFor()`.
- [Java 21 — ProcessBuilder](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/ProcessBuilder.html): creación del proceso Paper con directorio de trabajo y logs redirigidos.
- [GitHub-hosted runners](https://docs.github.com/en/actions/how-tos/manage-runners/github-hosted-runners/use-github-hosted-runners): todos los pasos de un mismo job comparten la VM y el filesystem; la VM se destruye al terminar el job.
- [Java 21 — FileChannel.force()](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/nio/channels/FileChannel.html#force(boolean)) y [Files.move](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/nio/file/StandardCopyOption.html): límites de durabilidad y reemplazo atómico de archivos.
