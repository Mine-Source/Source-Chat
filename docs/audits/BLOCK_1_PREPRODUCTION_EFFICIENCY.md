# Bloque 1 — auditoría de pendientes y optimización del ciclo de validación

**Alcance:** Source-Chat 4.2.0-rc.1  
**Base revisada:** `main` antes de este bloque  
**Objetivo:** cerrar validaciones sencillas, hacer testeable la persistencia de ChatBots y evitar certificaciones de servidor duplicadas.

## Hallazgos

- SourceMail ya tiene pruebas deterministas de estados, persistencia atómica de `mail.yml`, recuperación tras reload y una prueba de terminación abrupta de una JVM auxiliar que escribe snapshots. Ninguna sustituye todavía la matriz de terminación de un proceso Paper real; esa tarea permanece en el Bloque 3.
- ChatBots ya aplica límites de 2 MiB, 1.000 perfiles/sesiones, 12 variables por jugador y 256 caracteres por valor; valida UUID, timestamps y YAML antes de publicar el estado cargado. El almacenamiento estaba acoplado a la clase Bukkit y carecía de una suite independiente de round-trip, TTL, corrupción, límites y reemplazo atómico. Se extrajo a `ChatBotFlowStorage` para probar esa frontera sin levantar un servidor.
- Discord ya ignora las credenciales heredadas de YAML y solo acepta secretos desde variables de entorno. Se añadieron decisiones puras para validar webhook/token y comprobar que existe al menos una ruta de canal entrante utilizable. Una integración sin credenciales o sin canales válidos no debe abrir conexiones externas.
- La certificación funcional ya inicia y ejerce Paper, Purpur y Spigot. El workflow de compatibilidad separado repetía builds y smoke tests en cada push aunque la matriz funcional cubre un alcance superior. Se conserva como diagnóstico manual independiente.
- El build general repetía Maven verify y un smoke Paper incluso en cambios documentales. La verificación automática de PR/main se concentra ahora en funcionalidad; la compilación de release se conserva para tags/manual. Los documentos reciben validación ligera de enlaces locales.

## Cambios

- `ChatBotFlowStorage`: lector de snapshots con validación completa, caducidad TTL, límites de archivo/perfiles/variables, descarte de sesiones de flujos retirados y escritura por temporal + `FileChannel.force(true)` + `ATOMIC_MOVE` + sincronización best-effort del directorio.
- `ChatBotFlowStorageTest`: round-trip Unicode, expiración, flujos retirados, YAML corrupto, raíces inválidas, tipos/fechas inválidos, límites y conservación del último snapshot si falla la escritura temporal.
- Discord: helpers puros para el webhook y token de entorno, y comprobación de rutas entrantes válidas antes de crear el Gateway.
- GitHub Actions: una matriz funcional automática para cambios de código/PR, build de release reservado a tags/manual, compatibilidad como diagnóstico manual y validación rápida de Markdown para cambios documentales.

## Límites que siguen abiertos

- La prueba E1–E5/C1–C6 de terminación de Paper/Purpur y las cuatro pruebas negativas de playerdata.
- Verificación de escritura real de playerdata en SourceMail.
- Pruebas adversariales de inventario con un objeto marcado en una transacción real.
- Validación de carga prolongada, corpus de moderación revisado por humanos, identidad online-mode y pruebas externas de Discord.

No se marca Source-Chat como listo para producción en este bloque. La 4.1.1 estable no se modifica y no se publica una release.


## Evidencia de cierre del bloque

- Commit de código final: `624002382705971fb6df9914f9360c660f4c5160`.
- [Functional certification — run 53284864589](https://github.com/Mine-Source/Source-Chat/actions/runs/53284864589): **success**. Maven `verify`: 301 pruebas, 0 fallos, 0 errores, 0 omitidas; auditoría del JAR y dependencias aprobada; jobs Paper, Purpur y Spigot aprobados.
- [Documentation validation — run 53284685651](https://github.com/Mine-Source/Source-Chat/actions/runs/53284685651): **success**.
- Evidencia Mineflayer: Paper y Purpur completaron FAQ privada, flujo privado, escrow de SourceMail y reclamo único; Spigot completó su backend nativo y pruebas de chat/GUI. La matriz no atribuye SourceMail ni ChatBots a Spigot.
- La release estable 4.1.1 no se modificó y no se publicó una nueva versión.

La prueba de cierre forzado de Paper durante transacciones de playerdata, y el vaciado de escrituras ante terminación abrupta, siguen fuera del alcance aprobado de este bloque.
