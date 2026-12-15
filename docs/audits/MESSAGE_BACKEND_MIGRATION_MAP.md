# SourceChat — mapa de migración del backend de mensajes

**Rama:** `audit/sourcechat-spigot-platform-boundary`  
**Revisión:** 15 de diciembre de 2026  
**Estado:** modelo neutral inicial y renderer Paper implementados. Se migraron 256 entregas mediante MessageService en 17 clases; los argumentos dinámicos se clasifican explícitamente por confianza. Los mensajes complejos y los consumidores Paper restantes todavía requieren migración. No existe soporte funcional Spigot.

## Implementado

- `MessageRequest`: request inmutable con argumentos `LITERAL`, `TRUSTED_MARKUP` y `UNTRUSTED_TEXT`.
- `MessageService`: contrato común Bukkit sin tipos Adventure/Paper en firmas; admite entrega localizada, entrega en idioma predeterminado, broadcasts, actionbar y documentos neutrales.
- `SourceChatPlatformAPI` v1: API pública neutral registrada en Bukkit ServicesManager; publica texto literal o `MessageDocument` sin exponer Adventure/Paper. `SourceChatAPI` se conserva como puente de compatibilidad Adventure.
- `MessageDocument` y `MessageSegment`: segmentos inmutables y ordenados para texto literal, placeholders tipados, identidad de jugador y acciones asociadas al segmento concreto.
- `PaperMessageService`: renderiza documentos neutrales, interpreta solo markup explícitamente confiable y aplica click/hover al segmento correspondiente.
- Pruebas unitarias para inmutabilidad, confianza, identidad, acciones, renderizado Paper y argumentos tipados inmutables sin servidor activo.
- 256 entregas a través del servicio neutral: AdminCommand (37), Announcer (14), ChatLog (1), Commands (23), CustomCommands (2), DiscordGateway (2), Extras (6), FilterListener (1), Filters (62), MailService (4), MenuFile (7), Menus (16, incluidas cuatro broadcasts), ModCommands (27), PaperChatListener (19, incluidas actionbar y chatspy), PartyGames (10), ProfileCommands (23) y Prompts (2).
- Los argumentos se clasifican explícitamente como LITERAL, TRUSTED_MARKUP o UNTRUSTED_TEXT. Los datos de jugador/canal/comando/razón se insertan como texto no confiable; el markup se reserva para valores de configuración controlados. El factory común de mute conserva esta frontera en comandos, filtros, chat y correo.
- Guard previo al bootstrap que rechaza Spigot sin Adventure de forma limpia.

## Pendiente

- Las rutas con placeholders complejos, componentes dinámicos, paginación y acciones todavía usan `PaperMessages`, `Component` y `TagResolver`. Los avisos del pipeline Paper, chatspy y actionbar de menciones ya usan el contrato neutral; el listener sigue siendo Paper-only por su evento y renderizado.
- No se ha demostrado equivalencia del renderer neutral con todos los mensajes heredados.
- No hay `SpigotMessageService` ni listener Spigot funcional.
- GUI, títulos, bossbar, perfiles, metadatos de ítems y fallback de actionbar Spigot requieren adaptadores/versionado; la API neutral v1 no habilita por sí sola soporte Spigot.
- No hay aceptación manual con clientes reales.

## Validación del código

- HEAD `2e627f2`: Build & Release, matriz Paper/Purpur/Spigot y laboratorio de preproducción completados correctamente.
- HEAD `2a6109f`: Build & Release (200 pruebas) y matriz Paper/Purpur/Spigot completados correctamente; Spigot valida rechazo seguro, no soporte funcional. El laboratorio de dos horas quedó cancelado al publicarse commits posteriores.
- HEAD `38f192b`: CI detectó tres usos heredados de `PaperMessages.muted`; se migraron a `MessageRequests.muted` en `c9eba97`.
- HEAD `c9eba97`: Build & Release pasó con 201 pruebas (0 fallos, 0 errores, 0 omitidas); Paper y Purpur completaron smoke. Spigot compila con BuildTools y está validando el rechazo preventivo; la matriz final sigue en curso.
- HEAD actual: se añade `SourceChatPlatformAPI` v1 y se extrae `ChannelDelivery`; requiere nueva validación CI.
- Paper 1.21.11: Paper, LuckPerms, Vault, EssentialsX, PlaceholderAPI y SourceChat habilitaron correctamente. Se verificaron placeholders, permisos, economía, mensajes benignos y regla de toxicidad configurada como alerta.
- Ocho clientes Mineflayer conectados (dos roles de prueba y seis generadores), 10.290 mensajes durante dos horas. Se validaron SourceMail: adjunto real en GUI, retiro del inventario del emisor, persistencia tras reload, reclamación única y rechazo de reclamación duplicada.
- LuckPerms: grupo y permisos creados; denegación a usuario sin permiso y respuesta al administrador autorizada. Vault/Economy: saldo, pago y recepción verificados.
- Discord Gateway entrante conectado y webhook saliente entregó eventos con HTTP 204.
- En la muestra final: 20 TPS; tick mediano 2,7 ms y p95 3,8 ms en la ventana de un minuto. No se observaron `OutOfMemoryError`, excepciones ni `Can't keep up`. Se archivaron 241 muestras de heap y Native Memory Tracking. La telemetría es evidencia de esta carga sintética, no una garantía universal de ausencia de fugas.
- La matriz Spigot compila con BuildTools y valida el rechazo preventivo limpio por falta de Adventure. No demuestra soporte funcional Spigot.
- Los fallos de compilación de commits intermedios fueron corregidos; HEAD actual es el que obtuvo los resultados anteriores.

## API pública

- `SourceChatPlatformAPI` mantiene `Player`, `String` y `MessageDocument` como únicos tipos de dominio en su superficie pública. El overload de texto trata todo como literal; la variante de documento preserva segmentos y confianza.
- `SourceChatAPI` conserva el overload Adventure y delega el filtrado de destinatarios a `ChannelDelivery`, compartido con la API neutral para evitar divergencias de permisos, mundo, radio, mute e ignore.

## Call sites por migrar

| Área | Clases / superficies | Requisitos |
|---|---|---|
| Comandos | Rutas complejas en `AdminCommand`, `Commands`, `ModCommands`, `Announcer`, `Extras` | Placeholders tipados, identidad visual, mensajes privados y componentes dinámicos. |
| Moderación | `FilterListener`, filtros | Bloqueos, inspección/sanitización; separar análisis de presentación. |
| Entrada/salida | `JoinListener` | Identidad, placeholders, cosméticos y evento público. |
| GUI | `Menus`, `Gui` | Títulos, nombres, lore, navegación y acciones. |
| Discord/logs | `DiscordGateway`, `ChatLog` | Enrutamiento jugador/consola, logs y acciones. |
| API externa | `SourceChatAPI`, `SourceChatPlatformAPI` | API neutral v1 implementada y registrada; conservar puente Adventure sin romper integraciones existentes. |
| Otros | `Items`, `Fx` | Adaptadores de perfiles, ítems, títulos, actionbar y bossbar. |

## Secuencia segura

1. Extender el modelo neutral con segmentos y acciones por segmento — primera versión completada.
2. Implementar renderer Paper y pruebas puras — primera versión completada; equivalencia global pendiente.
3. Migrar respuestas, broadcasts y actionbar — 256 entregas neutrales en 17 clases.
4. Mantener clasificación explícita de confianza; migrar nombres dinámicos enriquecidos, mensajes privados y placeholders de componentes.
5. Migrar moderación, Join/Quit, Discord, anuncios y logs preservando permisos, privacidad y destinatarios.
6. Aislar GUI, ítems, perfiles y efectos.
7. Implementar listener Spigot con `AsyncPlayerChatEvent`, compartiendo reglas y destinatarios.
8. Validar enable, comandos, reload, chat, filtros, privados, GUI y shutdown en Paper, Purpur y Spigot.

## No regresiones

- No usar `Object` como sustituto del contrato neutral.
- No sombrear Adventure indiscriminadamente ni capturar `LinkageError` general.
- No degradar todo a texto plano en Paper/Purpur.
- No interpretar texto de jugador como markup.
- No perder permisos, privacidad, destinatarios ni rutas a consola.
- No quitar Spigot de CI ni confundir rechazo seguro con soporte.
- No tocar SourceGames ni introducir Velocity, BungeeCord o MySQL.

**Decisión:** mantener PR #51 en Draft. El siguiente hito es migrar los mensajes complejos y demostrar equivalencia Paper/Purpur antes de implementar el backend y listener Spigot.
