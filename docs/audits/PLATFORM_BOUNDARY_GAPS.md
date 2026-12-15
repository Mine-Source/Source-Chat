# SourceChat — inventario de acoplamiento de plataforma

**Rama:** `audit/sourcechat-spigot-platform-boundary`  
**HEAD auditado:** `1db9f84d3cfb0cf3025b73ca32167da9ec1b19fc`  
**Estado:** inventario estático actualizado y validación CI completada. El bootstrap evita el fallo de enlace en Spigot, pero el producto sigue siendo funcionalmente Paper/Purpur-only.

## Resultado clave

El guard `PlatformRuntime.hasAdventure(...)` se ejecuta al inicio de `SourceChat.onEnable()`, antes de crear archivos, servicios, módulos, tareas o listeners. Si Adventure no está disponible, el plugin informa el requisito Paper/Purpur y se desactiva limpiamente.

La matriz CI verde no debe interpretarse como soporte Spigot: el smoke Spigot espera precisamente esa desactivación segura. El objetivo pendiente es eliminar las referencias Paper/Adventure de las rutas compartidas y añadir adaptadores funcionales para Spigot.

## Acoplamientos confirmados

| Clase / superficie | Dependencia observada | Trabajo requerido |
|---|---|---|
| `PaperMessages` | Expone `Component` y `TagResolver`; usa MiniMessage. | Mantener como renderer Paper legado mientras se migran consumidores. |
| `SourceChat` | Conserva `PaperMessages` y crea `PaperMessageService` después del guard. | Sustituir dependencias compartidas gradualmente; seleccionar backend sin enlazar tipos Paper. |
| `PaperMessageService` | Implementación Paper-only del contrato neutral; argumentos string y una acción aplicada al mensaje completo. | Extender el modelo y demostrar equivalencia antes de migrar call sites. |
| `MessageRequest` / `MessageService` | Contrato inicial sin tipos Adventure/Paper en firmas; argumentos tipados. | Ampliar a segmentos ordenados, placeholders, identidad dinámica y acciones por segmento. |
| `PaperChatListener` | `AsyncChatEvent`, `ChatRenderer`, `SignedMessage`, `Audience`, componentes Adventure. | Aislarlo como adaptador Paper y crear listener Bukkit/Spigot separado. |
| `SourceChatAPI` | API pública expone `Component`. | Mantener la API actual como puente; crear API neutral nueva y versionada. |
| `Gui` / `Menus` | Títulos de inventario y componentes ricos. | Adaptadores de inventario y fallback explícito para Spigot. |
| `Items` | Perfiles Paper y metadatos displayName/lore con componentes. | Aislar perfiles y metadatos de ítems. |
| `Fx` | BossBar, Title, actionbar y tipos Adventure. | Backend por plataforma y degradación documentada. |
| `JoinListener`, comandos, filtros, extras, Discord, logs | Mensajes/componentes Adventure en rutas compartidas. | Migrar por grupos conservando formato, destinatarios, permisos y privacidad. |

## Validación CI del HEAD auditado

- [Build & Release #1925](https://github.com/Mine-Source/Source-Chat/actions/runs/49315442567): **success**.
- [Platform compatibility #130](https://github.com/Mine-Source/Source-Chat/actions/runs/49315442417): **success**.
  - Build y smoke Paper/Purpur correctos.
  - Spigot compila con BuildTools y valida el rechazo temprano y limpio por ausencia de Adventure. No habilita SourceChat ni ejecuta sus comandos.
- [Preproduction integration lab #230](https://github.com/Mine-Source/Source-Chat/actions/runs/49315442518): **success**, job `paper-integrations-and-load`.
  - Resultado de laboratorio Paper; no es prueba de clientes reales ni de compatibilidad Spigot.

## Riesgos funcionales aún abiertos

1. El contrato neutral está conectado al bootstrap, pero no a los consumidores principales.
2. La API de mensajes no representa todavía componentes dinámicos ni acciones por segmento.
3. La semántica de chat Paper (mensajes firmados, renderer y destinatarios) no tiene equivalente implementado en Spigot.
4. GUI, perfiles, ítems y efectos visuales conservan acoplamientos de plataforma.
5. No se ha ejecutado aceptación manual con clientes reales. No se debe afirmar que el laboratorio automatizado sustituye esa etapa.

## Plan de corrección

1. Añadir modelo neutral de segmentos inmutables y validaciones; no exponer Adventure ni Paper.
2. Añadir pruebas unitarias para orden de segmentos, argumentos duplicados, límites, texto no confiable y acciones.
3. Implementar renderer Paper para el modelo nuevo y pruebas de equivalencia con el renderer actual.
4. Migrar call sites simples por grupos pequeños y mantener el camino heredado como fallback durante la transición.
5. Separar identidad de jugador, placeholders y acciones interactivas sin degradar privacidad.
6. Aislar GUI, ítems, perfiles y efectos detrás de interfaces con implementaciones por plataforma.
7. Añadir listener Spigot y pruebas automatizadas de chat, permisos, filtros, canales, ignorados y mensajes privados.
8. Requerir enable, comandos, reload, chat, GUI y shutdown funcionales en las tres plataformas antes de anunciar soporte Spigot.

## Reglas de seguridad y alcance

- No usar `Object` para ocultar tipos incompatibles.
- No sombrear Adventure indiscriminadamente.
- No capturar `LinkageError` general como mecanismo de compatibilidad.
- No convertir todos los mensajes a texto plano en Paper/Purpur.
- No cambiar firmas públicas existentes sin estrategia de versión.
- No quitar Spigot de la matriz ni convertir el rechazo preventivo en un falso smoke funcional.
- No modificar SourceGames ni introducir Velocity, BungeeCord o MySQL.

## Decisión de release

El guard actual es una protección de arranque, no un backend Spigot. Mantener PR #51 en Draft y sin fusionar. La siguiente entrega debe demostrar una primera migración real de consumidores al contrato neutral y pruebas de no-regresión Paper/Purpur antes de abordar el listener Spigot completo.
