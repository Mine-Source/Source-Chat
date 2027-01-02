# Bloque 2 — integridad y protección de SourceMail

**Estado:** completado y certificado en CI.  
**Fecha:** 2 de enero de 2027.  
**Commit certificado:** `a6839ada46d4584d5d6f6aa90c35c88d1d9109aa`.  
**Versión:** `4.2.0-rc.1` (candidato, no estable).

## Cambios de integridad

- Se añadió `PlayerDataNbtReader`, lector NBT gzip de solo lectura, con límites de tamaño comprimido/descomprimido, profundidad, nodos y arrays. Rechaza archivos no regulares, vacíos, corruptos, fuera de límite o con estructura/trailing data inválida.
- Se añadió `PlayerDataCommitVerifier`: un nonce temporal se escribe en el PDC del jugador; después de `Player.saveData()` se vuelve a leer el archivo `.dat` real y se valida el nonce en `BukkitValues`, la lista `Inventory`, el UUID/cantidad del marcador `mail-transaction` y los totales esperados del material.
- SourceMail ya no avanza el escrow o claim crítico basándose solo en el retorno void de `saveData()`. Si la verificación falla, conserva los estados de recuperación y bloquea nuevas transacciones de adjuntos para ese jugador.
- El escaneo y la limpieza de marcadores cubren inventario de almacenamiento, armadura y mano secundaria.

## Protección contra escape del objeto

En Paper y Purpur el companion temporal de CI creó objetos con el mismo PDC `sourcechat:mail-transaction` y despachó eventos Bukkit para verificar que el listener de SourceMail los cancela o limpia. Pasaron los 16 casos:

1. shift-click;
2. tecla numérica / hotbar swap;
3. drag;
4. ender chest;
5. movimiento hopper;
6. recogida por inventario;
7. recogida por entidad;
8. drop del jugador;
9. intercambio de manos;
10. interacción;
11. interacción con entidad;
12. daño del objeto;
13. consumo;
14. muerte durante una transacción activa (el objeto no sale como drop);
15. muerte con estado terminal (se retira el marcador del drop);
16. respawn (se elimina marcador huérfano y se comprueba el read-back del playerdata).

El companion se compila desde `src/test` en una JAR separada `SourceChat-MarkerProbe.jar`, solo para el servidor temporal Paper/Purpur de CI. No está dentro del JAR de producción.

## Pruebas negativas reales de Paper

El workflow arrancó Paper 1.21.11 y ejerció transacciones reales de SourceMail ante tres condiciones:

- `players.disable-saving: true`;
- archivo `.dat` no regular / ilegible;
- directorio `playerdata` sin permiso de escritura.

En cada caso, la transacción permaneció en `prepared`, no avanzó a `marked` ni `committed`, y el objeto permaneció en el inventario del remitente. Los scripts generaron resúmenes JSON y conservaron logs y `mail.yml` en el artefacto.

## Certificación

[GitHub Actions — Functional certification run 53288860368](https://github.com/Mine-Source/Source-Chat/actions/runs/53288860368) — **success**.

- Maven/JUnit: **310 pruebas, 0 fallos, 0 errores, 0 omitidas**.
- Auditoría de dependencias y APIs empaquetadas: aprobada.
- Smoke funcional con clientes Mineflayer: Paper, Purpur y Spigot aprobados.
- Paper y Purpur: escrow/reclamo único y los 16 probes de protección aprobados.
- Paper: los tres escenarios negativos de persistencia aprobados.

JAR de producción `SourceChat-4.2.0-rc.1.jar` — SHA-256:

`3c2e9c818db8cf0e5fdac091d84cf97851299db9aa68e4462879c1acaf2cb21a`

Verificación separada del artefacto: el JAR de producción no contiene `MarkerProtectionProbePlugin`; el companion de pruebas existe únicamente como artefacto adicional de CI.

## Límites que permanecen

- El read-back comprueba el archivo playerdata visible después de la llamada; no garantiza persistencia física ante corte de energía, fallo del hardware o corrupción posterior.
- Los probes disparan los eventos Bukkit a través del plugin manager con un objeto PDC marcado; validan los listeners y el fail-closed de cada ruta, pero no reemplazan la matriz de terminación abrupta del proceso durante la secuencia completa de escrow/claim.
- La matriz E1–E5/C1–C6, con terminación forzada de Paper y reinicio del mismo directorio, sigue pendiente para el Bloque 3.

La release estable **4.1.1 / build-1275** no se modificó. No se publicó una release nueva ni se declaró SourceChat listo para producción.
