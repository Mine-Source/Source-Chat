# SourceChat — inventario de acoplamiento de plataforma

**Rama:** `audit/sourcechat-spigot-platform-boundary`  
**Estado:** guard preventivo y contratos neutrales iniciales implementados; el límite de plataforma sigue incompleto.

## Resultado

`PlatformRuntime.hasAdventure(...)` se ejecuta antes de efectos secundarios del bootstrap. En Spigot sin Adventure, SourceChat emite un requisito explícito Paper/Purpur y se desactiva limpiamente. Este comportamiento evita el fallo de enlace, pero no es compatibilidad funcional Spigot.

Se añadieron `MessageDocument` y `MessageSegment`, tipos neutrales sin Bukkit/Adventure/Paper en sus datos. `PaperMessageService` ya puede renderizar esos documentos y asocia interacciones a segmentos concretos. Ningún consumidor heredado se ha migrado todavía.

## Acoplamientos confirmados

| Superficie | Dependencia | Trabajo pendiente |
|---|---|---|
| `PaperMessages` | `Component`, `TagResolver`, MiniMessage. | Mantener como renderer heredado mientras se migran consumidores. |
| `SourceChat` | Conserva renderer heredado y crea el servicio Paper tras el guard. | Eliminar dependencias compartidas gradualmente y seleccionar backend neutral. |
| `PaperMessageService` | Implementación Paper-only y renderer de documentos neutrales. | Equivalencia frente a todos los formatos heredados y fallback Spigot. |
| `MessageRequest`, `MessageService` | Contrato inicial común Bukkit. | Migrar call sites y extender capacidades sin exponer tipos de plataforma. |
| `PaperChatListener` | `AsyncChatEvent`, `ChatRenderer`, `SignedMessage`, `Audience`. | Aislar como adaptador Paper; crear listener Spigot independiente. |
| `SourceChatAPI` | API pública expone `Component`. | Mantener puente y añadir API neutral versionada. |
| `Gui`, `Menus` | Títulos y componentes ricos. | Adaptadores de inventario y fallback explícito. |
| `Items` | Perfiles Paper y displayName/lore con componentes. | Aislar perfiles y metadatos de ítems. |
| `Fx` | BossBar, Title, actionbar y Adventure. | Backend por plataforma. |
| Comandos, filtros, Join, extras, Discord, logs | Consumidores envían componentes directamente. | Migración incremental conservando permisos, privacidad y destinatarios. |

## Evidencia CI de la revisión anterior

- [Build & Release #1925](https://github.com/Mine-Source/Source-Chat/actions/runs/49315442567): éxito.
- [Platform compatibility #130](https://github.com/Mine-Source/Source-Chat/actions/runs/49315442417): Paper/Purpur pasan; Spigot valida rechazo temprano seguro, no enable funcional.
- [Preproduction integration lab #230](https://github.com/Mine-Source/Source-Chat/actions/runs/49315442518): laboratorio Paper completado.
- La nueva implementación del renderer por segmentos requiere nueva validación CI en el HEAD resultante.

## Riesgos pendientes

1. El contrato neutral no ha reemplazado los call sites principales.
2. La semántica de chat firmado/renderizado Paper no existe en Spigot.
3. GUI, perfiles, ítems y efectos visuales conservan acoplamientos.
4. No hay aceptación manual con clientes reales.
5. Un laboratorio automatizado Paper no certifica Spigot.

## Plan de corrección

1. Modelo neutral inmutable de segmentos, identidad dinámica y acciones por segmento — primera versión implementada.
2. Renderer Paper del modelo neutral y pruebas de formato/confianza/acciones — primera versión implementada; falta equivalencia completa.
3. Migrar mensajes sencillos por grupos, manteniendo el camino heredado como fallback.
4. Migrar moderación, chat privado, Join/Quit, Discord y logs con pruebas de permisos y privacidad.
5. Aislar GUI, ítems, perfiles y efectos.
6. Implementar listener Spigot y probar chat, filtros, canales, ignorados y privados.
7. Exigir enable, comandos, reload, chat, GUI y shutdown funcionales en las tres plataformas antes de anunciar soporte.

## Reglas de alcance

- No usar `Object` para ocultar incompatibilidades.
- No sombrear Adventure indiscriminadamente ni capturar `LinkageError` general.
- No cambiar firmas públicas sin estrategia de versión.
- No quitar Spigot de la matriz ni declarar soporte por un rechazo seguro.
- No modificar SourceGames ni introducir Velocity, BungeeCord o MySQL.

**Decisión:** PR #51 continúa en Draft y sin fusionar. El siguiente hito es migrar consumidores reales al nuevo modelo y demostrar no-regresión Paper/Purpur antes de implementar el backend y listener Spigot.
