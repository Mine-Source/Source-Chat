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

## 3. Bloqueo de preproducción: crash real de SourceMail

**No aprobado:** la prueba de terminación abrupta de una JVM Paper real entre cada escritura de inventario/playerdata de Bukkit sigue pendiente.

La evidencia actual cubre:
- Estados y resultados de recuperación mediante pruebas unitarias.
- Terminación abrupta de proceso hijo durante snapshots YAML.
- Pruebas funcionales de escrow, GUI, reclamación única, replay y persistencia tras recarga.
- Reinicio limpio de Paper con el mismo directorio.

Eso no equivale a matar el proceso Paper real inmediatamente después de cada `Player.saveData()`, reiniciar el mismo directorio y verificar inventarios reales. La matriz de aceptación y las cinco invariantes permanecen definidas en [SOURCEMAIL_CRASH_RECOVERY.md](../SOURCEMAIL_CRASH_RECOVERY.md).

No se añade un kill switch ni una ruta de fallo de laboratorio al JAR distribuible. Para cerrar esta prueba se necesita instrumentación externa al plugin y un controlador que pueda terminar y reiniciar el proceso Paper con el mismo directorio de datos. Los runners efímeros disponibles no aportan un entorno persistente ya preparado para esa instrumentación. No se inventa ni se declara una prueba que no se ejecutó.

## 3 bis. Hallazgo de `Player.saveData()` y corrección del Bloque 2

Paper 1.21.11 permite que `Player.saveData()` retorne normalmente sin que playerdata se haya escrito: el guardado puede deshabilitarse y los errores internos de escritura no necesariamente se propagan. Este riesgo ya no queda sin mitigación: SourceMail ahora emplea `PlayerDataCommitVerifier`, que escribe un nonce temporal en el PDC, fuerza `saveData()` y verifica mediante lectura NBT del `.dat` real el nonce, el inventario, el marcador de transacción y la cantidad esperada antes de avanzar cada estado.

La corrección se probó en el runner Paper con `players.disable-saving: true`, un `.dat` no regular/ilegible y un directorio `playerdata` sin escritura. En cada caso el escrow siguió en `prepared` y el objeto permaneció en el inventario activo. También se probaron los eventos de protección del objeto marcado y la recuperación del marcador al respawn en Paper/Purpur. Evidencia consolidada: [Functional certification — run 53288860368](https://github.com/Mine-Source/Source-Chat/actions/runs/53288860368), 310 pruebas sin fallos.

El read-back confirma el contenido del archivo visible al proceso después de `saveData()`; no es una garantía física frente a pérdida de energía o fallo del dispositivo. La matriz de terminación abrupta E1–E5/C1–C6 todavía debe demostrar las invariantes tras matar y reiniciar un proceso Paper real.

## 4. Decisión de certificación

La **etapa documental y de auditoría 4.8 queda cerrada**. El Bloque 4 tiene la matriz automatizada aprobada para las funciones cubiertas, pero **SourceChat 4.2.0-rc.1 no queda certificado como listo para producción** mientras la matriz de crash real de SourceMail siga pendiente.

Antes de publicar 4.2.0:
1. Ejecutar la matriz de crash de escrow y claim en Paper real de laboratorio.
2. Verificar las cinco invariantes indicadas en `docs/SOURCEMAIL_CRASH_RECOVERY.md` en cada punto de corte.
3. Adjuntar artefactos de inventarios, `mail.yml`, logs de reinicio y resultados de replay.
4. Repetir Build, Functional certification y Platform compatibility sobre el commit candidato definitivo.

## 5. Estado de publicación

- Estable conservada: **4.1.1 / build-1275**.
- Candidato: **4.2.0-rc.1**, no estable.
- Release nueva: **ninguna**.
- Rama de trabajo adicional / PR adicional: **ninguno**.
