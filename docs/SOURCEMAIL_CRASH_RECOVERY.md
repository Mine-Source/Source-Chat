# SourceMail — matriz de recuperación ante cierres abruptos

## Propósito

Definir qué debe verificarse cuando Paper/JVM termina abruptamente durante el escrow de un adjunto o su reclamación. Este documento distingue las garantías inferidas del código y las pruebas ya ejecutadas de los escenarios que aún necesitan una prueba de proceso Paper real.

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

## Evidencia ya ejecutada

- Pruebas unitarias de `recoveryOutcome` cubren las combinaciones de estados y presencia/ausencia del marcador.
- `MailSnapshotCrashHarness` termina una JVM hija con `Runtime.halt` durante fases de escritura del snapshot YAML. Eso prueba la atomicidad del archivo, **no** el guardado de inventarios Bukkit.
- E2E Mineflayer comprueba escrow, GUI, reclamación única, replay bloqueado y recuperación tras `/sourcechat reload`.
- Reinicio limpio de Paper con el mismo directorio comprobó que el destinatario reclama exactamente un objeto y que un segundo clic no duplica.

## Prueba abrupta pendiente — requisitos de aceptación

La prueba pendiente debe usar un Paper real de laboratorio, un directorio de mundo/usuario desechable y un proceso controlador externo. No debe incorporar un comando oculto, permiso especial, propiedad JVM ni kill switch en el JAR distribuible.

Para que cada punto de corte sea determinista, la instrumentación debe vivir fuera del código de producción: por ejemplo, una variante de laboratorio compilada desde un parche temporal no publicable o un agente externo de test que observe las llamadas Bukkit relevantes. El controlador externo debe terminar el proceso Paper con señal equivalente a `SIGKILL`/terminación forzada, volver a arrancar el mismo directorio y validar el inventario y `mail.yml`.

### Invariantes obligatorios en cada corte

1. **Escrow:** el objeto existe exactamente en uno de estos lugares: inventario del remitente o buzón comprometido. Nunca en ambos y nunca en ninguno sin que el sistema quede en estado seguro y recuperable.
2. **Claim:** el objeto existe exactamente una vez entre el buzón y el inventario del destinatario.
3. Ningún objeto con marcador de transacción queda utilizable por el jugador tras completar la recuperación.
4. Repetir la reclamación, reconectar o reiniciar de nuevo no crea otro objeto.
5. Si `mail.yml` o playerdata no pueden leerse/guardarse de forma segura, SourceMail debe fallar cerrado y conservar la evidencia para recuperación; no debe adivinar ni sobrescribir.

### Matriz que debe automatizar el laboratorio

- Escrow: inmediatamente después de cada guardado de snapshot y cada `Player.saveData()` de la secuencia `prepared → marked → item removed → committed`.
- Claim: inmediatamente después de cada guardado de snapshot y cada `Player.saveData()` de la secuencia `claim-prepared → item added → claim-added → claimed → marker removed → terminal cleanup`.
- Para cada corte: kill abrupto, reinicio con el mismo directorio, inspección de inventarios y buzón, reconexión de ambos jugadores, replay del claim y segundo reinicio para comprobar idempotencia.

**No aprobado todavía:** hasta que esa matriz termine en un proceso Paper real y sus artefactos demuestren las cinco invariantes, el crash abrupto entre escrituras de inventario Bukkit sigue siendo un bloqueo de preproducción. No se debe presentar la recuperación unitaria, el snapshot harness, `/sourcechat reload` ni el apagado limpio como sustitutos de esta prueba.
