# SourceChat — inventario de acoplamiento de plataforma

**Rama:** `audit/sourcechat-spigot-platform-boundary`  
**HEAD de código revisado:** `3daa147fcea6deb6c79d51c6bde872b0c04e2d99`  
**Estado:** guard preventivo, contrato neutral inicial, renderer Paper y primera migración de consumidores implementados. La frontera sigue incompleta.

## Resultado

`PlatformRuntime.hasAdventure(...)` se ejecuta antes de efectos secundarios del bootstrap. En Spigot sin Adventure, SourceChat informa el requisito Paper/Purpur y se desactiva limpiamente. Esto evita el fallo de enlace, pero no constituye compatibilidad funcional Spigot.

El modelo `MessageDocument` / `MessageSegment` representa texto literal, placeholders tipados, identidad dinámica y acciones por segmento sin exponer tipos Bukkit/Adventure/Paper en sus datos. `PaperMessageService` renderiza el modelo. Se migraron 105 respuestas sencillas de comandos en cinco clases; los call sites complejos siguen usando el renderer heredado.

## Acoplamientos confirmados

| Superficie | Dependencia | Trabajo pendiente |
|---|---|---|
| `PaperMessages` | `Component`, `TagResolver`, MiniMessage. | Mantener como renderer heredado mientras se migran rutas complejas. |
| `SourceChat` | Renderer heredado y servicio Paper detrás del guard. | Selección de backend neutral y bootstrap compartido sin clases Paper. |
| `PaperMessageService` | Implementación Paper-only y renderer de documentos neutrales. | Equivalencia global y fallback Spigot. |
| Comandos | 105 respuestas simples ya migradas; placeholders y componentes restantes. | Migrar argumentos dinámicos y rutas complejas. |
| `PaperChatListener` | `AsyncChatEvent`, `ChatRenderer`, `SignedMessage`, `Audience`. | Aislar como adaptador Paper y crear listener Spigot independiente. |
| `SourceChatAPI` | API pública expone `Component`. | Mantener puente y añadir API neutral versionada. |
| `Gui`, `Menus` | Títulos y componentes ricos. | Adaptadores de inventario y fallback explícito. |
| `Items` | Perfiles Paper y metadatos de componentes. | Aislar perfiles y metadatos de ítems. |
| `Fx` | BossBar, Title, actionbar y Adventure. | Backend por plataforma. |
| Filtros, Join, Discord, logs | Componentes y mensajes enriquecidos. | Migración conservando permisos, privacidad y destinatarios. |

## Validación

- HEAD `342f03d`: Build & Release pasó build, tests y smoke Paper.
- HEAD `3daa147`: build/tests pasaron; smoke Paper aún estaba ejecutándose al redactar esta revisión.
- La matriz Paper/Purpur/Spigot y el laboratorio Paper para el HEAD actual siguen pendientes/en cola.
- El resultado verde anterior de la matriz Spigot solo prueba rechazo preventivo; no prueba que SourceChat se habilite en Spigot.

## Riesgos pendientes

1. El contrato neutral no ha reemplazado todos los call sites.
2. La semántica de chat firmado/renderizado Paper no existe en Spigot.
3. GUI, perfiles, ítems y efectos visuales conservan acoplamientos.
4. No hay aceptación manual con clientes reales.
5. El laboratorio automatizado Paper no certifica Spigot.

## Plan de corrección

1. Modelo neutral inmutable de segmentos, identidad dinámica y acciones por segmento — primera versión implementada.
2. Renderer Paper y pruebas de confianza/orden/acciones — primera versión implementada; equivalencia global pendiente.
3. Migrar respuestas sencillas — 105 call sites migrados en cinco clases.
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
