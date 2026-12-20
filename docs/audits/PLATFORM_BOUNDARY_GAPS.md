# SourceChat — inventario de acoplamiento de plataforma

**Rama:** `audit/sourcechat-spigot-platform-boundary`  
**Revisión:** 15 de diciembre de 2026  
**Estado:** guard preventivo, contrato neutral inicial, renderer Paper y migración incremental de consumidores implementados. La frontera sigue incompleta.

## Resultado

`PlatformRuntime.hasAdventure(...)` se ejecuta antes de efectos secundarios del bootstrap. En Spigot sin Adventure, SourceChat informa el requisito Paper/Purpur y se desactiva limpiamente. Esto evita el fallo de enlace, pero no constituye compatibilidad funcional Spigot.

El modelo `MessageDocument` / `MessageSegment` representa texto literal, placeholders tipados, identidad dinámica y acciones por segmento sin exponer tipos Bukkit/Adventure/Paper en sus datos. `PaperMessageService` renderiza el modelo. Se migraron 256 entregas mediante MessageService en 17 clases, con clasificación explícita de argumentos; los call sites complejos siguen usando el renderer heredado.

## Acoplamientos confirmados

| Superficie | Dependencia | Trabajo pendiente |
|---|---|---|
| `PaperMessages` | `Component`, `TagResolver`, MiniMessage. | Mantener como renderer heredado mientras se migran rutas complejas. |
| `SourceChat` | Renderer heredado y servicio Paper detrás del guard. | Selección de backend neutral y bootstrap compartido sin clases Paper. |
| `PaperMessageService` | Implementación Paper-only y renderer de documentos neutrales; actionbar neutral disponible. | Equivalencia global y backend/fallback Spigot. |
| Comandos | 256 entregas mediante MessageService en 17 clases, con clasificación explícita de argumentos migrados; componentes ricos restantes. | Migrar identidad dinámica enriquecida y rutas complejas. |
| `PaperChatListener` | `AsyncChatEvent`, `ChatRenderer`, `SignedMessage`, `Audience`. | Aislar como adaptador Paper y crear listener Spigot independiente. |
| `SourceChatAPI` / `SourceChatPlatformAPI` | API antigua expone `Component`; API neutral v1 usa `Player`, `String` y `MessageDocument`. | Mantener puente compatible; habilitar el servicio neutral en Spigot solo después de implementar backend y listener funcionales. |
| `Gui`, `Menus` | Títulos y componentes ricos. | Adaptadores de inventario y fallback explícito. |
| `Items` | Perfiles Paper y metadatos de componentes. | Aislar perfiles y metadatos de ítems. |
| `Fx` | BossBar, Title, actionbar y Adventure. | Backend por plataforma. |
| Filtros, Join, Discord, logs | `Filters` (62 entregas), `PartyGames` (10), `PaperChatListener` (19), `DiscordGateway` (2), `ChatLog` (3) y `FilterListener` (1) migrados parcialmente; mute compartido en filtros/comandos/chat/correo; quedan componentes ricos y flujos Join/Quit. | Migración restante conservando permisos, privacidad y destinatarios. |

## Validación

- HEAD `2e627f2`: Build & Release, matriz Paper/Purpur/Spigot y laboratorio de preproducción completados correctamente.
- HEAD `e27d75c`: Build & Release (202 pruebas) y matriz Paper/Purpur/Spigot completados correctamente. Spigot compila con BuildTools y valida el rechazo seguro por falta de Adventure; no demuestra compatibilidad funcional.
- HEAD `71066cc`: 202 pruebas, smoke Paper/Purpur y matriz completa correctos; Spigot valida solo el rechazo preventivo seguro.
- Inventario estático: 35 clases aún importan Adventure; imports explícitos `io.papermc.paper`/`com.destroystokyo.paper` en `PaperChatListener`, `Items` y `PaperSkinProfile`. Otros métodos Paper siguen en renderer, GUI, efectos y MOTD.
- Inventario estático actual: 37 clases Java aún importan Adventure directamente; las referencias a APIs Paper específicas permanecen en `PaperChatListener`, `Items` y `PaperSkinProfile`. `Logs` ya usa `SignChangeEvent.getLines()` de Bukkit, `LegacyArcadeRecovery` migró sus avisos al servicio neutral y `DiscordGateway` ya no importa Adventure y `ChatLog` almacena/reproduce MessageDocument; la firma de borrado se inyecta desde el adaptador Paper.
- HEAD `9bcb767`: el laboratorio de dos horas se ejecuta en pushes de código y eventos iniciales del PR, no en commits solo de documentación. El laboratorio del HEAD actual está en cola.
- Laboratorio exitoso: run `49481595639`, HEAD `2e627f2`, dos horas en Paper 1.21.11, ocho clientes automatizados, 10.290 mensajes, SourceMail GUI/escrow y persistencia tras reload, LuckPerms, Vault/Economy, PlaceholderAPI, filtros benignos/alert-only, Discord Gateway entrante y webhook saliente HTTP 204.
- Muestra final: 20 TPS, tick mediano 2,7 ms y p95 3,8 ms en ventana de un minuto. Sin OutOfMemoryError, excepciones ni `Can't keep up`; 241 muestras de heap y Native Memory Tracking archivadas. Esto no prueba ausencia universal de fugas.
- Clientes Mineflayer ejecutados en modo offline; no sustituye aceptación manual con clientes autenticados. Spigot sigue en rechazo preventivo, no soporte funcional.

## Riesgos pendientes

1. El contrato neutral no ha reemplazado todos los call sites.
2. La semántica de chat firmado/renderizado Paper no existe en Spigot.
3. GUI, perfiles, ítems y efectos visuales conservan acoplamientos.
4. No hay aceptación manual con clientes reales.
5. El laboratorio automatizado Paper no certifica Spigot.

## Plan de corrección

1. Modelo neutral inmutable de segmentos, identidad dinámica y acciones por segmento — primera versión implementada.
2. Renderer Paper y pruebas de confianza/orden/acciones — primera versión implementada; equivalencia global pendiente.
3. Migrar respuestas, broadcasts y actionbar — 260 entregas neutrales en 18 clases; mantener clasificación explícita de confianza.
4. API neutral `SourceChatPlatformAPI` v1 y `ChannelDelivery` compartido implementados; validar API y preservar el puente Adventure.
5. Migrar placeholders, privados, moderación, Join/Quit, Discord y logs.
6. Aislar GUI, ítems, perfiles y efectos.
7. Implementar listener Spigot y probar chat, filtros, canales, ignorados y privados.
8. Exigir enable, comandos, reload, chat, GUI y shutdown funcionales en las tres plataformas antes de anunciar soporte.

## Reglas de alcance

- No usar `Object` para ocultar incompatibilidades.
- No sombrear Adventure indiscriminadamente ni capturar `LinkageError` general.
- No cambiar firmas públicas sin estrategia de versión.
- No quitar Spigot de la matriz ni declarar soporte por un rechazo seguro.
- No modificar SourceGames ni introducir Velocity, BungeeCord o MySQL.

**Decisión:** PR #51 continúa en Draft y sin fusionar. El siguiente hito es migrar consumidores complejos y demostrar no-regresión Paper/Purpur antes de implementar backend y listener Spigot.
