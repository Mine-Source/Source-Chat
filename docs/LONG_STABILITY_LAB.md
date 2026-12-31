# SourceChat — laboratorio de estabilidad de dos horas

## Estado

**Estado: aprobado — laboratorio sintético de 2 horas.**

Preparado y ejecutado en la rama `feature/sourcemail-2h-stability-lab`. La ejecución final de preproducción terminó en `success`; el build independiente también terminó en `success`.

## Evidencia de ejecución

- **Preproduction integration lab:** [run #49181826368](https://github.com/Mine-Source/Source-Chat/actions/runs/49181826368).
- **Artefacto de laboratorio:** [#16711345853](https://github.com/Mine-Source/Source-Chat/actions/runs/49181826368/artifacts/16711345853).
- **Build & Release:** [run #49181826403](https://github.com/Mine-Source/Source-Chat/actions/runs/49181826403).
- **JAR generado:** [artefacto #16703898211](https://github.com/Mine-Source/Source-Chat/actions/runs/49181826403/artifacts/16703898211).
- Commit probado: `5d3e0b305a5df7be20d300f53b6ea2c27878c163`.

### Resultados comprobados

- Maven/Java 21: **152 tests, 0 fallos, 0 errores y 0 omitidos**; `BUILD SUCCESS`.
- Smoke test Paper 1.21.11 build 133: SourceChat 4.1.1 arrancó y completó `/sourcechat info` y `/sourcechat reload`.
- Paper + ocho clientes Mineflayer: `LabAdmin`, `LabGuest` y seis clientes de carga.
- Carga sintética continua de **7.200 segundos (2 horas)**; el resumen registra **10.290 mensajes** benignos ES/EN.
- **241 muestras de heap** separadas por 30 segundos; el registro abarca 2026-12-14 00:15:40–02:16:13 UTC.
- Heap usado en la primera muestra: 772.294 KiB; en la última: 484.718 KiB. Mínimo observado: 405.270 KiB; máximo: 994.041 KiB. Son muestras puntuales de heap usado, no una medición de memoria residente ni una prueba de ausencia de fugas.
- El log de Paper no contiene `OutOfMemoryError`, `Can't keep up`, `Exception` ni `ERROR`.
- Las integraciones LuckPerms, Vault/Economy, EssentialsX y PlaceholderAPI completaron sus comprobaciones.
- SourceMail: el resumen E2E registra escrow GUI, retirada del objeto al remitente, reclamación del destinatario, bloqueo del doble claim y conservación del adjunto comprometido tras `/sourcechat reload`.

### Avisos observados

El servidor de laboratorio se ejecutó con `online-mode=false` y Paper mostró el aviso esperado de modo offline/inseguro; es un entorno sintético con cuentas Mineflayer, no una configuración apta para producción. También apareció el conflicto conocido de `/info` con EssentialsX: SourceChat conservó el comando namespaced `/sourcechat:info`. EssentialsX emitió avisos de conversión/localización durante el primer arranque. No se observaron errores de ejecución asociados a esos avisos.

## Alcance y límites

Esta prueba aprueba el escenario automatizado de dos horas en Paper 1.21.11, con ocho clientes sintéticos y los plugins de integración indicados. **No** equivale a una prueba de varios días, no cubre todos los patrones de tráfico de jugadores reales y no reemplaza staging con `online-mode=true`, configuración final ni matriz de versiones Paper/Spigot/Purpur.

Tampoco es una prueba de crash abrupto durante una transacción de inventario. El reinicio limpio de Paper y la recuperación tras `/sourcechat reload` ya tienen sus propias evidencias; siguen pendientes los cierres forzados de JVM entre las escrituras del inventario Bukkit y la recuperación tras `SIGKILL`/fallo del proceso. No se ha añadido un kill switch ni un failpoint permanente al plugin de producción.


## Siguiente bloqueo de preproducción: crash abrupto de SourceMail

Se añadió [`docs/SOURCEMAIL_CRASH_RECOVERY.md`](SOURCEMAIL_CRASH_RECOVERY.md), con la matriz completa de estados/markers para envío y reclamación, las invariantes de no pérdida/no duplicación y el plan de laboratorio con terminación forzada del proceso Paper. El documento separa explícitamente las pruebas existentes de snapshot/JVM hija, reload y reinicio limpio de la prueba pendiente con inventario Bukkit real. No se añadió ningún failpoint ni kill switch al código de producción.

La prueba abrupta sigue **pendiente y bloqueante** hasta ejecutar cada corte en un proceso Paper desechable, reiniciar el mismo directorio y verificar ambos inventarios, el buzón y el replay idempotente.
