# SourceChat — inventario de acoplamiento de plataforma

**Rama:** `audit/sourcechat-spigot-platform-boundary`  
**Revisión:** 15 de diciembre de 2026  
**Estado:** guard preventivo, contrato neutral inicial, renderer Paper y migración incremental de consumidores implementados. La frontera sigue incompleta.

## Resultado

`PlatformRuntime.hasAdventure(...)` se ejecuta antes de efectos secundarios del bootstrap. En Spigot sin Adventure, SourceChat informa el requisito Paper/Purpur y se desactiva limpiamente. Esto evita el fallo de enlace, pero no constituye compatibilidad funcional Spigot.

El modelo `MessageDocument` / `MessageSegment` representa texto literal, placeholders tipados, identidad dinámica y acciones por segmento sin exponer tipos Bukkit/Adventure/Paper en sus datos. `PaperMessageService` renderiza el modelo. Se migraron 194 respuestas sencillas y 25 call sites con argumentos tipados; los call sites complejos siguen usando el renderer heredado.

## Acoplamientos confirmados

| Superficie | Dependencia | Trabajo pendiente |
|---|---|---|
| `PaperMessages` | `Component`, `TagResolver`, MiniMessage. | Mantener como renderer heredado mientras se migran rutas complejas. |
| `SourceChat` | Renderer heredado y servicio Paper detrás del guard. | Selección de backend neutral y bootstrap compartido sin clases Paper. |
| `PaperMessageService` | Implementación Paper-only y renderer de documentos neutrales. | Equivalencia global y fallback Spigot. |
| Comandos | 194 respuestas sencillas y 25 call sites con argumentos tipados migrados; componentes ricos restantes. | Migrar identidad dinámica enriquecida y rutas complejas. |
| `PaperChatListener` | `AsyncChatEvent`, `ChatRenderer`, `SignedMessage`, `Audience`. | Aislar como adaptador Paper y crear listener Spigot independiente. |
| `SourceChatAPI` | API pública expone `Component`. | Mantener puente y añadir API neutral versionada. |
| `Gui`, `Menus` | Títulos y componentes ricos. | Adaptadores de inventario y fallback explícito. |
| `Items` | Perfiles Paper y metadatos de componentes. | Aislar perfiles y metadatos de ítems. |
| `Fx` | BossBar, Title, actionbar y Adventure. | Backend por plataforma. |
| Filtros, Join, Discord, logs | 44 respuestas sencillas y 7 call sites tipados de `Filters`; 3 call sites tipados de `PartyGames`; aviso de comando spy, aviso de borrado y entrega entrante Discord migrados; componentes enriquecidos restantes. | Migración restante conservando permisos, privacidad y destinatarios. |

## Validación

- HEAD `a477639`: build/tests y matriz del evento pull request completados correctamente; Paper y Purpur arrancan y verifican comandos; Spigot compila con BuildTools y valida el rechazo seguro.
- Build & Release #49477496708: éxito.
- Platform compatibility #49477496537: éxito.
- El laboratorio de preproducción del HEAD `3541f79` está pendiente/en cola detrás de una ejecución antigua. Las ejecuciones anteriores sobre HEADs distintos no certifican el commit actual.
- El resultado verde de la matriz Spigot solo prueba rechazo temprano seguro, no compatibilidad funcional.

## Riesgos pendientes

1. El contrato neutral no ha reemplazado todos los call sites.
2. La semántica de chat firmado/renderizado Paper no existe en Spigot.
3. GUI, perfiles, ítems y efectos visuales conservan acoplamientos.
4. No hay aceptación manual con clientes reales.
5. El laboratorio automatizado Paper no certifica Spigot.

## Plan de corrección

1. Modelo neutral inmutable de segmentos, identidad dinámica y acciones por segmento — primera versión implementada.
2. Renderer Paper y pruebas de confianza/orden/acciones — primera versión implementada; equivalencia global pendiente.
3. Migrar respuestas sencillas — 194 call sites migrados en 14 clases; migrar argumentos tipados — 25 call sites en nueve clases.
4. Migrar placeholders, privados, moderación, Join/Quit, Discord y logs.
5. Aislar GUI, ítems, perfiles y efectos.
6. Implementar listener Spigot y probar chat, filtros, canales, ignorados y privados.
7. Exigir enable, comandos, reload, chat, GUI y shutdown funcionales en las tres plataformas antes de anunciar soporte.

## Reglas de alcance

- No usar `Object` para ocultar incompatibilidades.
- No sombrear Adventure indiscriminadamente ni capturar `LinkageError` general.
- No cambiar firmas públicas sin estrategia de versión.
- No quitar Spigot de la matriz ni declarar soporte por un rechazo seguro.
- No modificar SourceGames ni introducir Velocity, BungeeCord o MySQL.

**Decisión:** PR #51 continúa en Draft y sin fusionar. El siguiente hito es migrar consumidores complejos y demostrar no-regresión Paper/Purpur antes de implementar backend y listener Spigot.
