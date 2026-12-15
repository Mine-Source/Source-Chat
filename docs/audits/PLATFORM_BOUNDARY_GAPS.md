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
| Filtros, Join, Discord, logs | `Filters` (62 entregas), `PartyGames` (10), `PaperChatListener` (19), `DiscordGateway` (2), `ChatLog` (1) y `FilterListener` (1) migrados parcialmente; mute compartido en filtros/comandos/chat/correo; quedan componentes ricos y flujos Join/Quit. | Migración restante conservando permisos, privacidad y destinatarios. |

## Validación

- HEAD `2e627f2`: Build & Release, matriz Paper/Purpur/Spigot y laboratorio de preproducción completados correctamente.
- HEAD `2a6109f`: Build & Release (200 pruebas) y matriz Paper/Purpur/Spigot completados correctamente; su laboratorio se canceló por commits posteriores.
- HEAD `38f192b`: CI detectó tres usos heredados de `PaperMessages.muted`; se migraron a `MessageRequests.muted` en `c9eba97`.
- HEAD `c9eba97`: Build & Release pasó con 201 pruebas; Paper/Purpur smoke correctos; Spigot BuildTools/smoke en curso.
- HEAD actual: API neutral v1 y extracción del enrutador de destinatarios requieren nueva validación.
- El laboratorio Paper 1.21.11 duró dos horas, con ocho clientes automatizados y 10.290 mensajes. Verificó SourceMail GUI/escrow, reload con adjunto pendiente, reclamación exactamente una vez, LuckPerms, Vault/Economy, PlaceholderAPI, filtros benignos y alerta-only, Discord Gateway entrante y webhook saliente HTTP 204.
- En la muestra final: 20 TPS; tick mediano 2,7 ms y p95 3,8 ms en la ventana de un minuto. No se observaron `OutOfMemoryError`, excepciones ni `Can't keep up`. Se archivaron heap samples y Native Memory Tracking; no se interpreta una sola corrida como prueba universal de ausencia de fugas.
- Spigot compila con BuildTools y pasa el rechazo seguro por falta de Adventure; esto no es soporte funcional.
- Artefacto de evidencia: `sourcechat-preproduction-lab`, run `49481595639`, disponible hasta el 29 de diciembre de 2026.

## Riesgos pendientes

1. El contrato neutral no ha reemplazado todos los call sites.
2. La semántica de chat firmado/renderizado Paper no existe en Spigot.
3. GUI, perfiles, ítems y efectos visuales conservan acoplamientos.
4. No hay aceptación manual con clientes reales.
5. El laboratorio automatizado Paper no certifica Spigot.

## Plan de corrección

1. Modelo neutral inmutable de segmentos, identidad dinámica y acciones por segmento — primera versión implementada.
2. Renderer Paper y pruebas de confianza/orden/acciones — primera versión implementada; equivalencia global pendiente.
3. Migrar respuestas, broadcasts y actionbar — 256 entregas neutrales en 17 clases; mantener clasificación explícita de confianza.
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
