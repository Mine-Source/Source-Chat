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

## 3 bis. Hallazgo adicional: `Player.saveData()` no confirma persistencia

La revisión directa del código Paper 1.21.11 descubrió que `CraftPlayer.saveData()` delega en `PlayerDataStorage.save()`, cuya implementación puede omitir el guardado cuando `players.disable-saving` está activo y captura errores de escritura sin propagarlos al plugin. El método público retorna `void`. En consecuencia, el retorno normal de `Player.saveData()` no es una señal fiable de que playerdata llegó al estado esperado.

En el código SourceMail actual se guarda el estado siguiente de escrow/claim después de esa llamada. Si el guardado de playerdata fue omitido o falló, el escrow puede comprometer el buzón manteniendo el objeto antiguo en el remitente; una reclamación puede marcar el adjunto como reclamado sin que el objeto sobreviva al reinicio. Son riesgos demostrables por inspección del código, aún no resultados de una ejecución de fallo.

**Acción obligatoria antes de la matriz E1–E5/C1–C6:** añadir read-back del archivo playerdata que valide el marcador/objeto esperado y bloquear la transición cuando el estado real no se pueda confirmar. Añadir pruebas negativas con `players.disable-saving: true` y con `playerdata/` no escribible. El diseño completo está en [SOURCEMAIL_CRASH_LAB_RESEARCH.md](SOURCEMAIL_CRASH_LAB_RESEARCH.md).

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
