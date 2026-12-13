# SourceChat — laboratorio de estabilidad de dos horas

## Estado

Preparado en la rama `feature/sourcemail-2h-stability-lab`. **Pendiente de ejecución**: la modificación del workflow está versionada, pero todavía no existe un run de Actions asociado a este commit.

## Alcance del escenario

El workflow `.github/workflows/preproduction-integration.yml` conserva el laboratorio real Paper + Mineflayer y amplía la carga continua de 15 minutos a 7.200 segundos (2 horas). Mantiene ocho clientes sintéticos, integraciones Paper y las comprobaciones funcionales que ya ejecuta el escenario de preproducción.

Durante la ejecución:
- Maven ejecuta `verify` antes de arrancar Paper.
- Se descarga Paper 1.21.11 y se verifican los hashes de los artefactos descargados.
- Se cargan LuckPerms, Vault, EssentialsX, PlaceholderAPI y SourceChat.
- Ocho clientes Mineflayer ejecutan los casos funcionales y el corpus benigno ES/EN.
- Se envían mensajes sintéticos durante 7.200 segundos.
- Se recogen 241 muestras de heap separadas por 30 segundos, además de heap/native-memory al final.
- El job tiene un timeout de 140 minutos para cubrir el periodo de carga y el apagado ordenado.

## Criterios para aprobar

No marcar como aprobado hasta que el run completo termine en `success` y sus evidencias confirmen:
1. Build y tests Maven correctos.
2. Paper permanece activo durante toda la carga de dos horas.
3. Ocho clientes conectados durante las comprobaciones E2E.
4. No aparecen `OutOfMemoryError`, errores al habilitar SourceChat ni `NoClassDefFoundError`.
5. El servidor completa el apagado ordenado y se suben los artefactos de logs, heap y señales de estabilidad.

## Límites

Esta prueba no equivale a una prueba de varios días, no cubre todos los patrones de tráfico de jugadores reales y no reemplaza staging con `online-mode=true`, la configuración final ni la matriz de versiones Paper/Spigot/Purpur. Los clientes del laboratorio usan autenticación offline sintética. Tampoco es una prueba de crash abrupto durante una transacción de inventario; ese escenario sigue separado y pendiente.
