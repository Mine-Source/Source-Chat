# Bloque 4.6 — registros, historial, ChatSpy y recuperación

**Estado:** completado en `main`  
**Fecha:** 2027-01-02  
**Commit de código certificado:** `2b809795942bae974c49bdb5a77e5a183efd4f52`

## Alcance y cambios

### Persistencia de perfiles

- `ProfileStore` ahora escribe el snapshot temporal mediante `FileChannel` y ejecuta `force(true)` antes de intentar sustituir `data.yml`.
- El temporal debe estar en el mismo directorio que el destino. El reemplazo exige `ATOMIC_MOVE`; se eliminó el fallback a una sustitución no atómica.
- Se conserva el control de revisiones: un snapshot obsoleto no puede reemplazar datos más recientes; los fallos de escritura del snapshot vigente dejan el guardado marcado para reintento.
- El respaldo de la antigua cartera local usa el mismo mecanismo forzado y atómico. No se acredita automáticamente dinero antiguo en Vault.

### Registros, historial y privacidad

- `Logs.sanitizeText` centraliza la limpieza: elimina controles y caracteres bidireccionales, limita el registro y deja un máximo de 600 caracteres persistibles.
- Las raíces de comandos sensibles se excluyen de los logs y del reenvío de comandos a Discord. La normalización también reconoce comandos con namespace, como `/minecraft:msg`.
- Los mensajes de canales restringidos no se guardan en los logs locales por defecto (`logs.chat-restricted: false`).
- La cola de logs de actividad está acotada a 5.000 entradas y usa un único escritor. Al detenerse, el escritor drena la cola; si tarda más que el límite de espera, continúa en segundo plano y lo advierte, sin bloquear indefinidamente el hilo principal.
- El historial `/sourcechat chatlog` es un búfer en memoria acotado (30–5.000 entradas; 300 por defecto), no un archivo histórico permanente. Los mensajes restringidos requieren `sourcechat.logs.restricted`; los botones de borrado requieren además `sourcechat.delete.restricted`. Los detalles restringidos se redactan en el registro de acciones.
- `ModLog` mantiene un búfer acotado y una cola de escritura independiente para `logs/actions.log`.

### ChatSpy

- Los modos de observación de chat, comandos y contenido son estado de sesión; no se escriben en `data.yml`.
- Se centralizó su revocación en `ChatState.forget(UUID)`, invocada al desconectarse el jugador. Un usuario que vuelva a entrar no conserva accidentalmente una sesión anterior de observación.
- La activación automática continúa deshabilitada por defecto.

### Recuperación de SourceMail

- Se revisaron los estados de transacción `prepared`, `marked`, `committed`, `claim-prepared`, `claim-added`, `claimed` y `aborted`, incluidos marcadores PDC, estados terminales y prevención de reclamaciones duplicadas.
- El snapshot `mail.yml` ya usa escritura forzada y reemplazo atómico; el arnés de proceso hijo termina la JVM durante las fases de escritura del snapshot.
- La carga de un buzón dañado o fuera de límites falla cerrada: no publica datos parciales ni sobrescribe el archivo sospechoso.

## Pruebas y certificación

En el commit indicado se completaron:

| Validación | Resultado |
|---|---|
| Maven/JUnit | **289 pruebas; 0 fallos, 0 errores, 0 omitidas** |
| Build, auditoría de dependencias/API y smoke Paper 1.21.11 | Correcto |
| Functional certification, Paper/Purpur/Spigot 1.21.11 | Los tres jobs correctos |
| Platform compatibility, Paper/Purpur/Spigot 1.21.11 | Los tres jobs correctos |

- [Build & Release — run 53277231594](https://github.com/Mine-Source/Source-Chat/actions/runs/53277231594) — éxito; publicación omitida intencionalmente.
- [Functional certification — run 53277231538](https://github.com/Mine-Source/Source-Chat/actions/runs/53277231538) — éxito en Paper, Purpur y Spigot, con tres clientes de laboratorio.
- [Platform compatibility — run 53277231563](https://github.com/Mine-Source/Source-Chat/actions/runs/53277231563) — éxito en las tres plataformas.

Las pruebas de persistencia incluyen un proceso JVM hijo terminado abruptamente en cuatro límites del snapshot de perfiles: escritura parcial, temporal completo, contenido forzado y reemplazo del destino. Antes del reemplazo se conserva el snapshot anterior; después del reemplazo queda el nuevo snapshot completo. También se mantiene la matriz de terminación abrupta del snapshot de SourceMail.

Las ejecuciones ocurrieron en runners efímeros de GitHub Actions con servidores de laboratorio, no en producción ni en el PC del usuario.

## Resultado posterior de crash recovery — Bloque 4.8

La limitación original quedó resuelta mediante el laboratorio aislado de SourceMail:

- Escrow E1–E5: 10/10 cortes Paper/Purpur con `SIGKILL`, mismo directorio e inventarios verificados, [run 53295494703](https://github.com/Mine-Source/Source-Chat/actions/runs/53295494703).
- Claim C1–C6: 12/12 cortes Paper/Purpur con `SIGKILL`, mismo directorio, mailbox e inventarios verificados, [run 53296196399](https://github.com/Mine-Source/Source-Chat/actions/runs/53296196399).
- Replay y segundo reinicio E1–E5: 10/10 aprobados, [run 53297788352](https://github.com/Mine-Source/Source-Chat/actions/runs/53297788352).
- Replay y segundo reinicio C1–C6: 12/12 aprobados, [run 53297778420](https://github.com/Mine-Source/Source-Chat/actions/runs/53297778420).

La instrumentación de crash se inyecta solo en un checkout/JAR desechable de laboratorio; no se incluye en el JAR distribuible. El límite de pérdida física de energía o fallo del dispositivo permanece fuera de lo demostrado por el runner.

## Archivos principales

- `src/main/java/dev/minesource/sourcechat/ProfileStore.java`
- `src/main/java/dev/minesource/sourcechat/Logs.java`
- `src/main/java/dev/minesource/sourcechat/ChatState.java`
- `src/main/java/dev/minesource/sourcechat/PaperChatListener.java`
- `src/test/java/dev/minesource/sourcechat/PersistenceAndHistoryTest.java`
- `src/test/java/dev/minesource/sourcechat/ProfileSnapshotCrashHarness.java`
- `docs/SOURCEMAIL_CRASH_RECOVERY.md`
