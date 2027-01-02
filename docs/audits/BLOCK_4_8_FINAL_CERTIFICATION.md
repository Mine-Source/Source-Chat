# Bloque 4.8 — auditoría final y certificación

**Estado de la etapa:** auditoría final completada; certificación de preproducción condicionada.  
**Fecha:** 2027-01-02  
**Código evaluado:** `4.2.0-rc.1` en `main`.  
**Plataformas verificadas:** Paper 1.21.11, Purpur 1.21.11 y Spigot 1.21.11.  
**Toolchain:** Java 21 · Maven 3.9.6+.

## 1. Resultado consolidado del Bloque 4

Las etapas 4.1–4.7 tienen auditorías individuales y evidencia de CI. En el último código funcional de 4.7:

- Maven/JUnit: **291 pruebas, 0 fallos, 0 errores, 0 omitidas**.
- Build & Release: correcto; el job de publicación quedó omitido.
- Functional certification: build y tres plataformas correctos.
- Platform compatibility: build y tres smoke tests correctos.
- Estrés del executor: 8 productores concurrentes y 1.600 evaluaciones; límites de 4 workers y 128 tareas en cola.
- El artefacto mantiene un backend nativo Spigot con subconjunto de funciones. Mail, ChatBots y filtros avanzados se certifican en Paper/Purpur; no se afirma paridad total.

Evidencia:
- [Build & Release — 53279350153](https://github.com/Mine-Source/Source-Chat/actions/runs/53279350153)
- [Functional certification — 53279350164](https://github.com/Mine-Source/Source-Chat/actions/runs/53279350164)
- [Platform compatibility — 53279350197](https://github.com/Mine-Source/Source-Chat/actions/runs/53279350197)
- [Build de documentación/README 291 tests — 53279966042](https://github.com/Mine-Source/Source-Chat/actions/runs/53279966042)

Los resultados de 4.7 corresponden al commit de código `e5879d4361217d7318f5e3cfa484581cb12f5590`. Los commits posteriores documentaron el resultado; no modificaron el código funcional certificado.

## 2. Auditoría final de calidad

- Se revisaron las auditorías de laboratorio, dependencias, funcionalidad, moderación, integraciones, persistencia y concurrencia.
- Se verificó que las limitaciones conocidas estén visibles y no se presenten funciones Paper/Purpur como disponibles en Spigot.
- Se verificó que la release estable 4.1.1 se mantiene como descarga estable y que 4.2.0-rc.1 continúa identificada como candidata.
- No se publicó una release nueva.
- No se crearon ramas ni PR adicionales.

## 3. Crash real de SourceMail — matriz E/C aprobada; idempotencia en cierre

**Aprobada:** la matriz de terminación abrupta se ejecutó contra procesos Paper 1.21.11 y Purpur 1.21.11 reales de laboratorio, con `SIGKILL`, reinicio del mismo directorio y verificación de los inventarios y `mail.yml`.

- Escrow E1–E5: 10/10 escenarios aprobados (Paper y Purpur), [run 53295494703](https://github.com/Mine-Source/Source-Chat/actions/runs/53295494703).
- Reclamación C1–C6: 12/12 escenarios aprobados (Paper y Purpur), [run 53296196399](https://github.com/Mine-Source/Source-Chat/actions/runs/53296196399).
- Los puntos C1–C6 comprobaron el inventario exactamente una vez y la ausencia del marcador PDC después de recuperar.
- La instrumentación se inyecta solo en un checkout/JAR desechable de laboratorio; `CrashLabGate` no está presente en el JAR de producción.

La comprobación integral adicional de replay, reconexión y segundo reinicio se está ejecutando en [run 53297788352](https://github.com/Mine-Source/Source-Chat/actions/runs/53297788352), que repite E1–E5 y C1–C6 con esas aserciones. Hasta que ese run termine verde, la certificación final de idempotencia permanece condicionada.

La matriz no demuestra pérdida física de energía ni garantiza fsync del dispositivo. El diseño, resultados y límites están documentados en [SOURCEMAIL_CRASH_RECOVERY.md](../SOURCEMAIL_CRASH_RECOVERY.md).

## 3 bis. Hallazgo de `Player.saveData()` y corrección del Bloque 2

Paper 1.21.11 permite que `Player.saveData()` retorne normalmente sin que playerdata se haya escrito: el guardado puede deshabilitarse y los errores internos de escritura no necesariamente se propagan. Este riesgo ya no queda sin mitigación: SourceMail ahora emplea `PlayerDataCommitVerifier`, que escribe un nonce temporal en el PDC, fuerza `saveData()` y verifica mediante lectura NBT del `.dat` real el nonce, el inventario, el marcador de transacción y la cantidad esperada antes de avanzar cada estado.

La corrección se probó en el runner Paper con `players.disable-saving: true`, un `.dat` no regular/ilegible y un directorio `playerdata` sin escritura. En cada caso el escrow siguió en `prepared` y el objeto permaneció en el inventario activo. También se probaron los eventos de protección del objeto marcado y la recuperación del marcador al respawn en Paper/Purpur. Evidencia consolidada: [Functional certification — run 53288860368](https://github.com/Mine-Source/Source-Chat/actions/runs/53288860368), 310 pruebas sin fallos.

El read-back confirma el contenido del archivo visible al proceso después de `saveData()`; no es una garantía física frente a pérdida de energía o fallo del dispositivo. La matriz E1–E5/C1–C6 ya demostró recuperación tras `SIGKILL` de procesos Paper/Purpur reales; queda completar la repetición de replay y segundo reinicio.

## 4. Decisión de certificación

La **etapa documental y de auditoría 4.8 queda cerrada**. La matriz de crash real E1–E5/C1–C6 está aprobada en Paper y Purpur; **SourceChat 4.2.0-rc.1 todavía no queda certificado como listo para producción** hasta que finalice el replay/segundo reinicio y se reconcilien los demás requisitos de preproducción.

Antes de publicar 4.2.0:
1. Completar verde la matriz integral de replay y segundo reinicio para E1–E5/C1–C6.
2. Reconciliar las limitaciones de corpus multilingüe, soak de horas/días, autenticación online-mode y E2E de Discord real/simulado según los informes 4.1–4.7.
3. Adjuntar artefactos de inventarios, `mail.yml`, logs de reinicio y resultados de replay.
4. Repetir Build, Functional certification y Platform compatibility sobre el commit candidato definitivo.

## 5. Estado de publicación

- Estable conservada: **4.1.1 / build-1275**.
- Candidato: **4.2.0-rc.1**, no estable.
- Release nueva: **ninguna**.
- Rama de trabajo adicional / PR adicional: **ninguno**.
