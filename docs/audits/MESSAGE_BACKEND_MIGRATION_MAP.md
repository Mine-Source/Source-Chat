# SourceChat — mapa de migración del backend de mensajes

**Revisión:** 2 de enero de 2027  
**Estado actual:** contrato neutral, motor común, adaptadores Paper/Spigot y bootstrap nativo Spigot implementados. El runtime Spigot ofrece chat/canales/perfiles/auditoría y un menú Bukkit propio; los módulos Paper/Adventure se mantienen aislados y no se cargan en Spigot. La paridad avanzada de moderación y módulos queda explícitamente fuera del runtime Spigot hasta que exista una implementación nativa equivalente; certificación aún pendiente.

## Implementado

- `MessageRequest`: request inmutable con argumentos `LITERAL`, `TRUSTED_MARKUP` y `UNTRUSTED_TEXT`.
- `MessageService`: contrato común Bukkit sin tipos Adventure/Paper en firmas; admite entrega localizada, entrega en idioma predeterminado, broadcasts, actionbar y documentos neutrales.
- `SourceChatPlatformAPI` v1: API pública neutral registrada en Bukkit ServicesManager; publica texto literal o `MessageDocument` sin exponer Adventure/Paper. `SourceChatAPI` se conserva como puente de compatibilidad Adventure.
- `MessageDocument` y `MessageSegment`: segmentos inmutables y ordenados para texto literal, plantillas completas, placeholders tipados, identidad de jugador y acciones asociadas al segmento concreto. `Template` mantiene la fuente completa para no romper estilos/gradientes/hover que abren antes de un placeholder y cierran después.
- `MessageTemplate`: compilador neutral que valida límites de longitud y cantidad de argumentos, conserva el markup de configuración como fuente y mantiene la clasificación explícita de confianza de cada argumento. El renderer Paper resuelve argumentos `LITERAL`/`UNTRUSTED_TEXT` como texto y solo interpreta como markup los `TRUSTED_MARKUP`.
- `PaperMessageService`: renderiza documentos neutrales, interpreta solo markup explícitamente confiable y aplica click/hover al segmento correspondiente.
- Pruebas unitarias para inmutabilidad, confianza, identidad, acciones, renderizado Paper y argumentos tipados inmutables sin servidor activo.
- 258 entregas a través del servicio neutral: AdminCommand (37), Announcer (14), ChatLog (3), Commands (23), CustomCommands (2), DiscordGateway (2), Extras (6), FilterListener (1), Filters (62), LegacyArcadeRecovery (2), MailService (4), MenuFile (7), Menus (16, incluidas cuatro broadcasts), ModCommands (27), PaperChatListener (19, incluidas actionbar y chatspy), PartyGames (10), ProfileCommands (23) y Prompts (2).
- Los argumentos se clasifican explícitamente como LITERAL, TRUSTED_MARKUP o UNTRUSTED_TEXT. Los datos de jugador/canal/comando/razón se insertan como texto no confiable; el markup se reserva para valores de configuración controlados. El factory común de mute conserva esta frontera en comandos, filtros, chat y correo.
- Guard previo al bootstrap que rechaza Spigot sin Adventure de forma limpia.

## Motor común de chat — etapa 3.2

- `ChatMessageEngine` no depende de APIs de plataforma. Sus entradas/salidas son texto, UUID, colecciones neutrales y predicados de autorización suministrados por el adaptador.
- La selección de atajos conserva el orden configurado, el primer canal utilizable, el escape de prefijos duplicados y el recorte del prefijo.
- El motor mantiene cooldown global, bloqueo de duplicados y cooldown por canal en mapas concurrentes; solo registra el estado global cuando el adaptador confirma que el mensaje superó la validación.
- La resolución de menciones soporta coincidencia exacta, coincidencia parcial inequívoca, alias de todos y puntuación final separada para el renderer.
- La gramática, la corrección de mayúsculas y la política de reenvío a Discord son funciones puras del motor.
- `PaperChatListener` usa el motor para estas decisiones. Los eventos Paper, la preparación de filtros que requiere Bukkit, los componentes Adventure, la audiencia, los logs y la entrega permanecen en el adaptador; Spigot dispone ahora de un adaptador inicial independiente.
- Se añadieron pruebas unitarias puras para las decisiones del motor; su ejecución se reserva para la certificación final 3.8.
## Adaptador Spigot — etapa 3.3

- `SpigotMessageService` implementa el contrato neutral sin importar Adventure ni clases Paper: mensajes localizados, prefijos y argumentos tipados, documentos, broadcasts, actionbar, texto plano y acciones Bungee de click/hover.
- Los valores literales/no confiables se escapan antes de interpretar etiquetas de formato. El renderer soporta los colores/estilos MiniMessage básicos y legacy; las construcciones MiniMessage avanzadas aún requieren degradación o equivalencias específicas. `COPY_TO_CLIPBOARD` se informa como degradación a texto plano.
- `SpigotChatListener` consume `AsyncPlayerChatEvent`, cancela el envío Bukkit original, captura UUIDs de destinatarios y ejecuta la lógica de plataforma en el hilo principal. Reutiliza `ChatMessageEngine` para atajos, cooldowns y duplicados.
- El adaptador aplica estado de silencio/chat oculto/bloqueo, mute por canal, permisos y restricciones de mundo/radio, filtros anti-enlace, ignorados, logs/historial y privacidad de Discord para canales restringidos.
- No se ha ejecutado compilación ni pruebas por la instrucción de reservar toda validación para 3.8. El listener y renderer aún no se seleccionan desde el bootstrap: el guard y los consumidores Paper se aíslan en 3.6. Por tanto, esta etapa implementa los adaptadores, pero no certifica todavía que el plugin pueda habilitarse en Spigot.

## Adaptación visual Spigot — etapa 3.4

- `SpigotGui` crea inventarios con títulos legacy, soporte de tipos de inventario con fallback a cofre, renderer por repintado, acciones por slot, bordes/fondo, sonidos y callbacks de cierre. `SpigotMenuListener` bloquea interacción externa y enruta clicks/cierres sin cargar `Gui` ni `SourceHolder` de Paper.
- `SpigotItems` crea ítems con nombre/lore legacy, brillo compatible y cabezas con texturas mediante `org.bukkit.profile.PlayerProfile`/`PlayerTextures`; si el servidor no admite la textura, conserva una cabeza estándar.
- `SpigotSkinProfile` consulta texturas a través de la API Bukkit neutral. El puente de `Pics` intenta Paper y después el perfil Bukkit sin enlazar directamente tipos Paper.
- `SpigotFx` cubre títulos, actionbar, animaciones `{phase}`, bossbars nativas Bukkit y fallback de toast a actionbar. Spigot no ofrece el API público de toast temporal equivalente al mecanismo Paper, por lo que la degradación es intencional.
- Los adaptadores visuales están aislados y listos para ser seleccionados por el bootstrap; los menús heredados `Menus`/`Gui`, efectos Paper `Fx`/`Toast` y consumidores Adventure aún requieren el aislamiento y la selección del backend en 3.6. No se afirma todavía equivalencia completa de interfaz ni habilitación Spigot.
- No se ejecutó compilación ni pruebas; se reservan para 3.8.

## Integración de canales, moderación, ChatSpy y auditoría — etapa 3.5

- El listener Spigot aplica el preflight de Extras (antibot y tiempo de novato), mute global y por canal, bloqueo global, selección por atajo/canal activo, permisos y restricciones de mundo/radio.
- Integra el mismo motor Filters que usa Paper: módulos de moderación activos, sanciones/alertas/historial de infracciones, regla de bloqueo y reemplazo, límites de regex y política fail-closed ante errores. También conserva los bloqueos legacy configurados y la sustitución anti-flood.
- Mantiene rate-limit global y por canal, duplicados, corrección de mayúsculas, antienlaces con whitelist, ignorados y preferencia de chat visible.
- Añade ChatSpy para canales restringidos: solo los UUID autorizados en state.spies reciben el aviso, y no se duplica a quien ya recibió el mensaje en la audiencia normal.
- ChatLog conserva el documento de línea y ahora registra únicamente los UUID que realmente recibieron el mensaje (incluido el emisor), evitando que el historial atribuya visibilidad a destinatarios descartados por filtros de audiencia.
- Logs.chat conserva la política de no registrar canales restringidos salvo opt-in explícito; Discord sigue respetando discord.include-restricted.
- En este adaptador, el preflight/commit de moderación ocurre en el hilo principal, igual que el resto de operaciones Bukkit. La evaluación de reglas tiene presupuestos internos; la optimización de su ejecución asíncrona y la equivalencia completa de funciones visuales/consumidores quedan fuera de esta etapa y deben revisarse durante 3.6–3.8.
- No se ejecutaron compilaciones, pruebas ni smoke tests por la instrucción de reservar toda validación para 3.8. No se afirma todavía soporte funcional certificado para Spigot.
## Aislamiento y bootstrap multiplataforma — etapa 3.6

- `PlatformRuntime.supportsPaperRuntime` exige tanto Adventure como `AsyncChatEvent` de Paper; la mera presencia parcial de Adventure ya no selecciona el backend Paper.
- `SourceChat.onEnable` selecciona dos rutas antes de inicializar consumidores específicos: bootstrap Paper/Purpur existente o bootstrap Bukkit/Bungee nativo Spigot.
- El bootstrap Spigot inicializa configuración, idiomas, perfiles/persistencia, servicio neutral de mensajes, historial, logs, API neutral de canales y el listener `AsyncPlayerChatEvent`; registra también el listener y el comando del menú nativo.
- El apagado Spigot evita llamar al ciclo de parada de módulos Paper y persiste perfiles/cierra logs sin cargar consumidores Adventure.
- `SpigotPlatform` reúne GUI Bukkit, items, cabezas, perfiles de skin, títulos, actionbar, bossbar y fallback de toast; `SpigotMenuListener` cancela clicks/arrastres en inventarios propios y ejecuta callbacks de cierre.
- `/sourcechat` abre el menú nativo de canales; permite seleccionar canal y activar/desactivar el chat. `/sourcechat channel <id>` y `/sourcechat chat` también funcionan sin Adventure.
- El camino Spigot no instancia `Menus`, `JoinListener`, `Filters`, `Extras`, `Discord`, ni APIs Paper. Por eso no se declara paridad de esos módulos en Spigot: las reglas avanzadas de Filters, GUI administrativa completa, efectos MOTD/JoinQuit, minijuegos, Mail, PlaceholderAPI y Discord siguen siendo funciones del runtime Paper/Purpur. La ruta Spigot conserva únicamente las reglas legacy configuradas en Settings, antispam, anti-link, canales, restricciones, perfiles y auditoría.
- La interfaz neutral `SourceChatPlatformAPI` se registra en ambos backends; `SourceChatAPI` (Adventure) permanece exclusivo del backend Paper.
- No se ejecutaron compilaciones ni pruebas: toda la validación queda reservada para 3.8. No afirmar compatibilidad certificada hasta completar CI y las pruebas reales de plataforma.
## Pendiente

- Las rutas heredadas con placeholders complejos, componentes dinámicos, paginación y acciones todavía usan `PaperMessages`, `Component` y `TagResolver`. El nuevo modelo `MessageTemplate` está disponible, pero esos consumidores aún deben migrarse gradualmente. Los avisos del pipeline Paper, chatspy y actionbar de menciones ya usan el contrato neutral; el listener sigue siendo Paper-only por su evento y renderizado.
- No se ha demostrado equivalencia del renderer neutral con todos los mensajes heredados.
- La activación del backend Spigot desde el bootstrap y la compatibilidad de los módulos restantes siguen pendientes de la etapa 3.6.
- Integrar la selección de los adaptadores visuales Spigot en el bootstrap y migrar los consumidores GUI/efectos que todavía están acoplados a Adventure/Paper (etapa 3.6).
- No hay aceptación manual con clientes reales.

## Validación del código

- HEAD `2e627f2`: Build & Release, matriz Paper/Purpur/Spigot y laboratorio de preproducción completados correctamente.
- HEAD `e27d75c`: Build & Release con 202 pruebas (0 fallos, 0 errores, 0 omitidas) y matriz Paper/Purpur/Spigot completados correctamente. Paper/Purpur arrancan y verifican comandos; Spigot compila con BuildTools y valida el rechazo preventivo limpio por falta de Adventure. No es soporte funcional.
- HEAD `71066cc`: 202 pruebas y smoke Paper/Purpur correctos; matriz completa también pasó. Spigot compila y valida rechazo seguro, no compatibilidad funcional. El laboratorio de dos horas de este HEAD está pendiente.
- HEAD `9bcb767`: ajuste del workflow para ejecutar el laboratorio de dos horas solo en pushes de código de ramas audit/feature o al abrir/reabrir/marcar Ready el PR; documentación sola no vuelve a lanzar dos horas de carga. El laboratorio del HEAD actual está en cola.
- Laboratorio exitoso: run `49481595639`, HEAD `2e627f2`, dos horas en Paper 1.21.11, ocho clientes automatizados y 10.290 mensajes. Evidencia: [artefacto sourcechat-preproduction-lab](https://github.com/Mine-Source/Source-Chat/actions/runs/49481595639/artifacts/16860067648), disponible hasta el 29 de diciembre de 2026.
- La prueba Spigot valida rechazo seguro, no enable ni comandos funcionales.

## Call sites por migrar

| Área | Clases / superficies | Requisitos |
|---|---|---|
| Comandos | Rutas complejas en `AdminCommand`, `Commands`, `ModCommands`, `Announcer`, `Extras` | Placeholders tipados, identidad visual, mensajes privados y componentes dinámicos. |
| Moderación | `FilterListener`, filtros | Bloqueos, inspección/sanitización; separar análisis de presentación. |
| Entrada/salida | `JoinListener` | Identidad, placeholders, cosméticos y evento público. |
| GUI | `Menus`, `Gui` | Títulos, nombres, lore, navegación y acciones. |
| Discord/logs | `DiscordGateway`, `ChatLog` | Discord usa el servicio neutral; historial/replay de ChatLog usa MessageDocument y acciones por segmento. La eliminación por firma permanece en callback Paper. |
| API externa | `SourceChatAPI`, `SourceChatPlatformAPI` | API neutral v1 implementada y registrada; conservar puente Adventure sin romper integraciones existentes. |
| Otros | `Items`, `Fx` | Adaptadores de perfiles, ítems, títulos, actionbar y bossbar. |

## Secuencia segura

1. Extender el modelo neutral con segmentos, acciones y plantillas completas tipadas — primera versión implementada.
2. Implementar renderer Paper y pruebas puras — primera versión implementada; equivalencia global y migración de consumidores pendientes.
3. Migrar respuestas, broadcasts y actionbar — 260 entregas neutrales en 18 clases.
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
