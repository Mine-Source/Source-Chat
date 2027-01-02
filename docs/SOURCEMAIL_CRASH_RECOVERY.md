# SourceMail — matriz de recuperación ante cierres abruptos

## Propósito

Definir qué debe verificarse cuando Paper/JVM termina abruptamente durante el escrow de un adjunto o su reclamación. Este documento distingue las garantías inferidas del código y las pruebas ya ejecutadas de los escenarios que aún necesitan una prueba de proceso Paper real.

## Hallazgo de persistencia y corrección del Bloque 2

En Paper 1.21.11, `CraftPlayer.saveData()` delega a `PlayerDataStorage.save()`; esta ruta puede retornar sin escribir cuando `players.disable-saving` está habilitado y captura errores de escritura internamente. Por tanto, el retorno normal de `Player.saveData()` no demuestra que el inventario haya quedado persistido.

**Corrección implementada:** SourceMail utiliza `PlayerDataCommitVerifier`. Antes de una transición crítica añade un nonce temporal al PDC del jugador, llama a `saveData()` y lee de nuevo el `.dat` comprimido. El lector NBT de solo lectura valida el nonce bajo `BukkitValues`, la lista `Inventory`, el UUID y la cantidad del marcador `mail-transaction`, y los totales de material esperados. La transición a `marked`, `committed`, `claim-added` o la limpieza terminal solo avanza tras verificar la representación persistida. Si no puede leerse o no coincide, SourceMail falla cerrado y bloquea nuevas transacciones de adjuntos para ese jugador hasta una recuperación verificada.

**Pruebas negativas aprobadas en Paper 1.21.11:** `players.disable-saving: true`, `.dat` no regular/ilegible y directorio `playerdata` sin permiso de escritura. En las tres, el buzón se mantiene en `prepared` y el objeto permanece en el inventario activo; no se confirma el escrow. Run [53288860368](https://github.com/Mine-Source/Source-Chat/actions/runs/53288860368), artefactos `sourcechat-functional-paper` y `sourcechat-functional-jar`.

Esta verificación demuestra read-after-write del archivo accesible en el sistema de archivos de laboratorio. No equivale a una garantía física frente a pérdida de energía, fallo del dispositivo o corrupción del almacenamiento después de la verificación.

La investigación del origen de este hallazgo, el diseño del laboratorio, la matriz E1–E5/C1–C6 y los criterios de aceptación continúan en [SOURCEMAIL_CRASH_LAB_RESEARCH.md](audits/SOURCEMAIL_CRASH_LAB_RESEARCH.md).

## Semántica que implementa MailService

El identificador del correo también identifica la transacción. El estado se persiste en `plugins/SourceChat/mail.yml`; el marcador PDC `mail-transaction` se guarda en el inventario del jugador. La recuperación inspecciona ambos registros antes de permitir que el jugador continúe.

### Envío / escrow del remitente

| Frontera | Estado en mail.yml | Inventario del remitente | Resultado esperado al recuperar |
|---|---|---|---|
| Antes del primer snapshot | No existe | Objeto original | No hay correo ni movimiento de objeto. |
| Snapshot inicial confirmado | `prepared` | Objeto original | Abortar escrow; conservar el objeto y retirar el adjunto pendiente. |
| Marcador guardado en playerdata, estado aún `prepared` | `prepared` | Objeto marcado | Abortar; quitar marcador y conservar el objeto. |
| Estado `marked` confirmado | `marked` | Objeto marcado | Abortar y restaurar el objeto quitando el marcador. |
| Objeto retirado y playerdata guardado; estado aún `marked` | `marked` | Sin objeto | Completar el envío como `committed`; no recrear el objeto del remitente. |
| Snapshot `committed` confirmado | `committed` | Sin objeto | Mantener el adjunto disponible para el destinatario. |

### Reclamación del destinatario

| Frontera | Estado en mail.yml | Inventario del destinatario | Resultado esperado al recuperar |
|---|---|---|---|
| Snapshot `claim-prepared` confirmado | `claim-prepared` | Sin objeto | Volver a `committed`; el adjunto sigue reclamable. |
| Objeto marcado guardado en playerdata, antes de `claim-added` | `claim-prepared` | Objeto marcado | Finalizar como reclamado; no ofrecer un segundo objeto. |
| Snapshot `claim-added` confirmado | `claim-added` | Objeto marcado | Finalizar como reclamado; quitar marcador tras confirmar estado terminal. |
| Snapshot `claimed` confirmado, marcador aún presente | `claimed` | Objeto marcado | Limpiar marcador; no recrear ni volver a entregar el adjunto. |
| Marcador retirado y playerdata guardado, estado terminal aún presente | `claimed` | Objeto normal | Limpiar el estado terminal; no volver a entregar. |
| Estado terminal limpiado | Sin estado de transacción | Objeto normal | La reclamación ya está cerrada; los replays no entregan otro objeto. |

## Endurecimiento adicional del Bloque 3 — 2 de enero de 2027

La revisión de la matriz encontró una ambigüedad en `claim-added`: ese estado solo se escribe después de verificar en disco el inventario del destinatario con el marcador de transacción. Si al recuperar aparece `claim-added` pero el marcador no está, devolver el adjunto al buzón podría duplicar un objeto que ya quedó guardado sin marcador (por corrupción externa, modificación de otro plugin o una anomalía del almacenamiento).

**Corrección:** esa combinación ahora se clasifica como `invalid` y falla cerrada. SourceMail conserva la transacción para revisión/reintento seguro en lugar de volver a ofrecer el adjunto. `claim-prepared` sin marcador sigue siendo recuperable como `committed`, porque todavía no se ha confirmado el guardado del objeto en el inventario. La regresión está cubierta en `ProductionSafeguardsTest`; la ejecución CI del commit debe confirmar la suite.

## Evidencia ya ejecutada

- Pruebas unitarias de `recoveryOutcome` cubren las combinaciones de estados y presencia/ausencia del marcador.
- `MailSnapshotCrashHarness` termina una JVM hija con `Runtime.halt` durante fases de escritura del snapshot YAML. Eso prueba la atomicidad del archivo, **no** el guardado de inventarios Bukkit.
- E2E Mineflayer comprueba escrow, GUI, reclamación única, replay bloqueado y recuperación tras `/sourcechat reload`.
- Reinicio limpio de Paper con el mismo directorio comprobó que el destinatario reclama exactamente un objeto y que un segundo clic no duplica.

## Prueba abrupta — evidencia E1–E5 y aceptación C1–C6

La matriz de escrow E1–E5 ya se ejecutó con éxito en Paper 1.21.11 y Purpur 1.21.11. Cada caso utilizó un proceso real, terminación `SIGKILL`, reinicio sobre el mismo directorio y verificación de inventarios y `mail.yml`. La matriz de reclamación C1–C6 también terminó con éxito en Paper 1.21.11 y Purpur 1.21.11: 12/12 escenarios aprobados. Cada caso fuerza el cierre, reinicia el mismo directorio y verifica inventario, buzón y ausencia del marcador PDC.

La instrumentación permanece fuera del JAR de producción: CI parchea una copia desechable del checkout y compila un JAR de laboratorio con `CrashLabGate`. La puerta solo se detiene en el checkpoint solicitado por cada job; las demás son transparentes. El JAR normal no contiene el helper ni el kill switch.

### Invariantes obligatorios en cada corte

1. **Escrow:** el objeto existe exactamente en uno de estos lugares: inventario del remitente o buzón comprometido. Nunca en ambos y nunca en ninguno sin que el sistema quede en estado seguro y recuperable.
2. **Claim:** el objeto existe exactamente una vez entre el buzón y el inventario del destinatario.
3. Ningún objeto con marcador de transacción queda utilizable por el jugador tras completar la recuperación.
4. Repetir la reclamación, reconectar o reiniciar de nuevo no crea otro objeto.
5. Si `mail.yml` o playerdata no pueden leerse/guardarse de forma segura, SourceMail debe fallar cerrado y conservar la evidencia para recuperación; no debe adivinar ni sobrescribir.

### Resultado de la matriz de escrow E1–E5

Run [53295494703](https://github.com/Mine-Source/Source-Chat/actions/runs/53295494703): **10/10 escenarios aprobados** (E1–E5 en Paper y Purpur).

- E1–E3: después del reinicio, el remitente conserva exactamente un objeto; el destinatario conserva cero; no queda adjunto reclamable en el buzón.
- E4–E5: el remitente conserva cero; el destinatario conserva cero; el buzón conserva exactamente un adjunto con estado `committed`.
- Los diez escenarios usaron `SIGKILL`, PID del proceso Paper/Purpur verificado y el mismo directorio de servidor en el reinicio.

### Resultado de la matriz de reclamación C1–C6

- C1: cierre tras persistir `claim-prepared`, antes de añadir el objeto al inventario.
- C2: cierre tras guardar el objeto marcado en playerdata, antes de `claim-added`.
- C3: cierre tras persistir `claim-added`.
- C4: cierre tras persistir `claimed`, con marcador aún presente.
- C5: cierre tras retirar el marcador y verificar playerdata.
- C6: cierre tras limpiar el estado terminal.
- Run [53296196399](https://github.com/Mine-Source/Source-Chat/actions/runs/53296196399): 12/12 escenarios aprobados (C1–C6 en Paper y Purpur).
- C1 recupera el adjunto como `committed` y reclamable, con ambos inventarios en cero y sin marcador.
- C2–C6 dejan exactamente un objeto en el inventario del destinatario, ninguno en el remitente, sin adjunto/estado pendiente en `mail.yml` y sin marcador PDC tras la recuperación.

**Resultado de idempotencia:** E1–E5 pasó replay y segundo reinicio en 10/10 escenarios Paper/Purpur; C1–C6 pasó las mismas comprobaciones en 12/12 escenarios Paper/Purpur. La ejecución combinada [run 53297788352](https://github.com/Mine-Source/Source-Chat/actions/runs/53297788352) terminó en éxito con **22/22 escenarios**. La repetición específica C1–C6 también terminó en éxito, [run 53297778420](https://github.com/Mine-Source/Source-Chat/actions/runs/53297778420). En todos los casos se reutilizó el mismo directorio, se mantuvo el objeto exactamente una vez, se bloqueó la reclamación repetida y no reapareció el marcador PDC.

**Cierre del crash recovery:** la matriz E1–E5/C1–C6 y sus verificaciones de replay/segundo reinicio quedan aprobadas en Paper y Purpur. Esto no demuestra pérdida física de energía ni garantiza fsync del dispositivo.


## Evidencia adicional del Bloque 2 — 2 de enero de 2027

- [x] 310 pruebas unitarias, 0 fallos, 0 errores y 0 omitidas.
- [x] Playerdata read-back con nonce, validación del inventario y del marcador SourceMail.
- [x] 16 probes de protección aprobados tanto en Paper como en Purpur: shift-click, tecla numérica/hotbar, drag, ender chest, movimiento hopper, recogida de inventario/entidad, drop, intercambio de manos, interacción, interacción con entidad, daño, consumo, drops durante una transacción activa, limpieza de marcador terminal y recuperación de marcador huérfano al respawn.
- [x] Pruebas negativas en Paper: guardado deshabilitado, playerdata no regular/ilegible y directorio no escribible; los objetos no se pierden y la transacción no avanza más allá de `prepared`.
- [x] Certificación funcional de Paper, Purpur y Spigot: [run 53288860368](https://github.com/Mine-Source/Source-Chat/actions/runs/53288860368).
- [x] JAR de producción SHA-256: `3c2e9c818db8cf0e5fdac091d84cf97851299db9aa68e4462879c1acaf2cb21a`. El companion `SourceChat-MarkerProbe.jar` se crea en CI desde tests y está ausente del JAR distribuible.

**Estado actualizado:** escrow E1–E5 aprobado 10/10 en Paper/Purpur (run 53295494703); reclamación C1–C6 aprobada 12/12 (run 53296196399); replay y segundo reinicio E1–E5/C1–C6 aprobados en ejecución combinada **22/22** (run 53297788352). El criterio de crash recovery del Bloque 3 queda cerrado, sujeto al límite documentado de pérdida física de energía.


## Evidencia funcional posterior — 2 de enero de 2027

- [x] Run [53290277210](https://github.com/Mine-Source/Source-Chat/actions/runs/53290277210): build y matriz funcional completados con éxito en Paper 1.21.11, Purpur 1.21.11 y Spigot 1.21.11.
- [x] Paper y Purpur: tres clientes reales de prueba; canales local/global; GUI; comandos y permisos; filtros; FAQ/flows privados; escrow y reclamación única de SourceMail; reconexión y persistencia de perfil.
- [x] Spigot: menú nativo, canales, visibilidad de chat, persistencia de perfil y reconexión. SourceMail y filtros avanzados no se atribuyen a Spigot.
- [x] Paper: pruebas negativas adicionales de players.disable-saving, playerdata corrupto y directorio playerdata no escribible; transacciones mantenidas en prepared y objetos del remitente preservados.
- [x] Build Maven: 310 pruebas, 0 fallos, 0 errores y 0 omitidas; auditoría de dependencias y APIs empaquetadas aprobada.
- [x] JAR de producción generado por ese run: SHA-256 ef68f77a19cb24f3cb20f4ec816218ed0959fe69cfbc49b854650c40cc58a0e7.

**Límite de esta evidencia:** el run anterior no ejecuta SIGKILL en los puntos E1–E5/C1–C6. Por tanto, no cambia el estado de aprobación de la matriz de crash real descrita arriba; el Bloque 3 continúa abierto hasta obtener esa evidencia.
