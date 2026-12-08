# SourceChat — lista de verificación de preproducción

> Esta lista no certifica el plugin en un servidor real. La certificación final requiere ejecutar estos pasos en una instancia de prueba Paper 1.21.11 con los plugins y permisos reales del servidor.

## 1. Entorno y respaldo

- [ ] Java 21.
- [ ] Paper 1.21.11 (misma build que se usará en producción).
- [ ] Instancia de staging separada del servidor de producción.
- [ ] Copia de seguridad de `plugins/SourceChat/`, datos de jugadores y configuración.
- [ ] Registrar versión de Paper, Java, SourceChat y plugins complementarios.
- [ ] No instalar proxies ni Redis: no forman parte del alcance.

## 2. Primer arranque

- [ ] Instalar el JAR generado por el workflow de GitHub Actions para el commit aprobado.
- [ ] Arrancar con consola limpia y revisar errores/warnings de configuración.
- [ ] Confirmar que se generan los paquetes `filters/languages/` y `filters/default-tlds.yml`.
- [ ] Confirmar que las configuraciones antiguas siguen cargando y que las claves nuevas usan sus valores predeterminados. Probar `config.yml` con YAML inválido tanto en arranque como en `/sourcechat reload`: debe conservarse intacto y no sustituirse por valores predeterminados.
- [ ] Confirmar que no se requiere Vault ni PlaceholderAPI para arrancar si no están instalados.
- [ ] Con PlaceholderAPI instalado, probar `/papi reload` y después reiniciar/recargar SourceChat: `%sourcechat_*%` debe seguir resolviendo y no debe quedar una expansión duplicada ni una instancia antigua del plugin.
- [ ] Confirmar que los módulos desactivados no registran listeners ni ejecutan trabajo innecesario.
- [ ] Recargar config con jugadores conectados y alternar anti-bot/newbie: los jugadores ya verificados no deben volver a bloquearse por un reload, los nuevos deben recibir su baseline y desactivar newbie debe limpiar sus temporizadores.
- [ ] Forzar un fallo de inicialización/procesamiento del módulo tokens: solo tokens debe desactivarse y el mensaje normal debe continuar sin romper el evento de chat.

## 3. Pruebas funcionales de filtros

- [ ] Conversación normal en español e inglés.
- [ ] Palabras ofensivas directas y variantes con mayúsculas/minúsculas.
- [ ] Evasiones con números, símbolos, separadores, caracteres invisibles y homoglifos.
- [ ] Revisar falsos positivos con nombres, palabras comunes, URLs legítimas y mensajes técnicos.
- [ ] Spam repetido, flood, similitud y alternancia A-B-A-B.
- [ ] Ciclos A-B-C-A-B-C con el máximo de repeticiones configurado.
- [ ] AntiCaps y límites de longitud.
- [ ] Publicidad con dominios, TLDs nuevos, puntos escritos como palabras y dominios camuflados.
- [ ] IPv4 válida, IPv4 inválida y direcciones incrustadas en palabras.
- [ ] Whitelist por dominio y por ruta específica de invitación.
- [ ] Verificar que el modo de simulación informa acciones sin sancionar.
- [ ] Abrir `/sourcechat filter gui`; comprobar acceso por permisos, toggles de módulos, reglas builtin/custom, paginación y persistencia atómica tras reiniciar.

## 4. Command Guard

- [ ] Probar grupos default, VIP y staff con LuckPerms.
- [ ] Probar un comando personalizado con `override: true`, recargar SourceChat y confirmar que el comando original se restaura; verificar que los comandos protegidos de SourceChat y del ecosistema nunca se reemplazan.
- [ ] Probar prioridad, herencia, grupos inexistentes y ciclos.
- [ ] Probar reglas exactas y comodines de prefijo.
- [ ] Probar comandos vanilla, aliases y namespaces como `minecraft:op`.
- [ ] Probar bloqueo de ejecución separado de ocultación TAB.
- [ ] Probar `sourcechat.bypass.commands` y `sourcechat.bypass.tab`.
- [ ] Probar mensajes, sonidos Adventure, títulos, subtítulos, alertas y comandos de consola.
- [ ] Recargar filtros y confirmar que el árbol de comandos se actualiza sin reconectar.

## 5. SocialSpy y contenido

- [ ] Verificar que Content SocialSpy está desactivado por defecto.
- [ ] Activarlo y probar carteles, libros y renombrado de yunques.
- [ ] Confirmar que el preview del yunque no genera alertas repetidas.
- [ ] Probar permisos de visualización y bypass de privacidad.
- [ ] Confirmar que comandos de autenticación no aparecen en CommandSpy.
- [ ] Confirmar que mensajes privados no aparecen en archivos commands-*.log ni en los registros de comandos enviados a Discord, incluso con logs.commands y discord.command-logs.enabled activos.
- [ ] Confirmar que los mensajes de canales restringidos no aparecen en chat-*.log por defecto; verificar que solo se registran si logs.chat-restricted=true.
- [ ] Verificar que /sourcechat chatlog y /sourcechat delmsg no revelan ni eliminan mensajes de canales restringidos sin sourcechat.logs.restricted / sourcechat.delete.restricted.
- [ ] Confirmar que el botón [✖] tampoco aparece a personal sin sourcechat.delete.restricted cuando el mensaje pertenece a un canal restringido.
- [ ] Confirmar que /msg, /reply, /conv y sus alias no aparecen en CommandSpy; los mensajes privados solo se auditan mediante SocialSpy explícito.
- [ ] Probar desconexión/reconexión de staff y limpieza de sus estados.
- [ ] Confirmar que `/helpop` y `/staffchat` no están registrados por SourceChat porque pertenecen a SourceAdmin; `/mute` y `/unmute` pertenecen al proveedor externo de sanciones elegido por el servidor. `/chatmute` y `/chatunmute` son silencios locales de SourceChat.

## 6. Persistencia, concurrencia y recuperación

- [ ] Generar infracciones, reiniciar y verificar que los puntos se restauran con el decaimiento correcto.
- [ ] Generar más infracciones que el límite de historial y confirmar que el snapshot mantiene los puntos.
- [ ] Probar recarga y apagado mientras hay escrituras pendientes.
- [ ] Probar varios jugadores enviando chat/comandos simultáneamente.
- [ ] Confirmar que no hay excepciones de concurrencia ni pérdida de historial.
- [ ] Probar YAML inválido en `data.yml` e `infractions.yml`: los archivos dañados deben conservarse sin sobrescritura; perfiles deben impedir escrituras y el historial de filtros debe desactivar solo su persistencia. Probar también Regex inválida, idioma desconocido y sonido mal formado.
- [ ] Probar Regex personalizadas con entradas adversariales largas; recordar que el límite de accesos no es un timeout de CPU.

## 6.5 Discord

- [ ] Probar Discord Gateway desconectado, reconexión, heartbeat y apagado limpio.
- [ ] Confirmar que el limitador entrante usa reloj monotónico y limita a cinco mensajes por cada ventana deslizante de diez segundos, incluso si cambia la hora del sistema.
- [ ] Confirmar que mensajes entrantes con menciones, formato o texto malicioso se muestran como texto plano y no ejecutan acciones.


## 6.6 SourceMail

- [ ] Enviar correo a jugador conectado y desconectado; confirmar identidad UUID/nombre esperada.
- [ ] Adjuntar un objeto de mano principal, recogerlo en el buzón y verificar que el remitente ya no lo conserva y el destinatario recibe una sola copia.
- [ ] Repetir con stack completo, objeto con metadatos/PDC, inventario lleno y adjunto que excede 64 KiB.
- [ ] Con una transacción pendiente, probar shift-click, número/hotbar, drag, ender chest, hopper, drop, swap de mano, consumo, muerte y respawn; el marcador no debe poder escapar ni duplicar el ítem.
- [ ] Revisar bandeja, enviados, lectura, borrado solo por destinatario y navegación de páginas.
- [ ] Probar jugador que ignora al remitente, remitente silenciado, cooldown y permisos bypass.
- [ ] Probar límites de longitud, bandeja llena, límite global y YAML con mensajes dañados.
- [ ] Simular fallo de escritura/renombrado de mail.yml: no confirmar envío ni perder el mensaje anterior; confirmar que el servicio pasa a modo seguro.
- [ ] Probar API desde un plugin de integración y confirmar que todas las llamadas (mutaciones y consultas de bandeja/no leídos) fuera del hilo principal se rechazan.
- [ ] Verificar SourceMailReceivedEvent solo después de persistencia satisfactoria.
- [ ] Confirmar que `/mail`, `/correo` y `/mailbox` no filtran asunto/cuerpo a CommandSpy, archivos de comandos ni Discord.
- [ ] Probar módulo SourceMail desde `/sourcechat` → administración → módulos; al desactivarlo no debe aceptar comandos ni llamadas API.
- [ ] Simular `/sourcechat reload` y apagado/crash tras cada estado de escrow: `prepared`, `marked`, `claim-prepared`, `claim-added` y `claimed`; verificar que el objeto se restaura o entrega exactamente una vez y que el marcador PDC se limpia.
- [ ] Forzar un fallo de escritura de `mail.yml` durante la recuperación después de detectar un marcador: la transacción debe conservar un estado terminal reintentable, no duplicar el objeto y no permitir borrar el correo hasta cerrar la limpieza del marcador.

## 7. Rendimiento y aceptación

- [ ] Medir MSPT/TPS y CPU con Spark antes y después de activar filtros.
- [ ] Medir con reglas por defecto y con el máximo catálogo de reglas que se usará.
- [ ] Probar carga sostenida y ráfagas de mensajes.
- [ ] Revisar crecimiento de memoria y estados por jugador después de desconexiones.
- [ ] Revisar que las tareas asíncronas terminan al apagar el plugin.
- [ ] Confirmar que no hay warnings repetitivos ni errores en consola.
- [ ] Confirmar que los falsos positivos están dentro del umbral aceptado por el staff.

## 8. Despliegue y rollback

- [ ] Registrar el SHA del commit y SHA-256 del JAR probado.
- [ ] Conservar la configuración y datos anteriores.
- [ ] Desplegar primero en staging; no reemplazar directamente la versión estable.
- [ ] Si falla una prueba, volver al JAR anterior y restaurar la copia de seguridad.
- [ ] Promover a producción únicamente después de aprobar todas las pruebas reales.

## Estado

La compilación y las pruebas automatizadas del repositorio son necesarias, pero no sustituyen las pruebas de servidor. No marcar SourceChat como listo para producción hasta completar y registrar esta lista.


## Bloqueos de alcance antes de declarar preproducción

- [ ] SourceMail y el panel gráfico de filtros están implementados en la rama; aún deben pasar los escenarios de staging de las secciones 6.6 y 3, incluidos fallos de escritura y reinicios reales.
- [ ] La GUI permite activar/desactivar módulos y reglas. La creación de expresiones Regex complejas, condiciones encadenadas, grupos de comandos y acciones personalizadas sigue requiriendo YAML; no se debe prometer un editor visual para esas capacidades todavía.
- [ ] Ejecutar benchmarks reproducibles de latencia/CPU/memoria con tráfico sintético y un servidor Paper staging; comparar las mismas condiciones con los plugins de referencia.
- [ ] Validar falsos positivos/negativos con un corpus multilingüe y casos adversariales, no solo pruebas unitarias de helpers.

## Independencia respecto a otros plugins Source

- [ ] Arrancar SourceChat solo, sin SourceAdmin ni SourceCore; probar chat público, canales, `/msg`, `/reply`, `/conv`, SourceMail, filtros y moderación local.
- [ ] Confirmar que `plugin.yml` no declara SourceAdmin como `depend` ni `softdepend`.
- [ ] Confirmar que SourceChat no consulta el permiso `sourceadmin.muted` ni importa clases o APIs de SourceAdmin.
- [ ] Instalar SourceAdmin junto a SourceChat y comprobar que ambos arrancan sin registrar comandos duplicados.
- [ ] Retirar SourceAdmin y confirmar que SourceChat continúa funcionando sin errores.
- [ ] Probar `/chatmute` y `/chatunmute`: deben bloquear/restaurar chat público, mensajes privados y SourceMail según la configuración local, sin afectar el estado de otros plugins.
- [ ] Confirmar que SourceChat no registra `/mute`, `/unmute`, `/helpop` ni `/staffchat`; esas herramientas administrativas no son responsabilidad de SourceChat.
- [ ] Instalar un proveedor externo de sanciones y verificar únicamente sus propias funciones. No afirmar que SourceChat sincroniza sanciones globales con mensajes privados/SourceMail hasta disponer de un adaptador probado.
