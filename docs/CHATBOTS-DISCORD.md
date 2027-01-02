# ChatBots y privacidad de Discord

SourceChat incluye respuestas FAQ privadas y una integración Discord saliente. Este documento describe el comportamiento actual; no presupone comprensión semántica ni IA.

## ChatBots

Archivo: `plugins/SourceChat/chat-bots.yml`

- `enabled`: activa o desactiva el motor.
- `triggers.<id>.match`: frases o palabras que activan una respuesta.
- `mode`: `exact`, `contains`, `starts-with` o `regex`. Regex pasa por el validador de SourceChat y un presupuesto de análisis; no se aceptan patrones inseguros.
- `permission`: permiso opcional requerido para que el jugador reciba esa respuesta.
- `cooldown-seconds`: intervalo por jugador y regla, limitado a una hora.
- `response`: hasta diez líneas privadas con formato MiniMessage y placeholder `<player>`.
- `buttons`: hasta cinco botones por regla. Cada botón acepta `label`, `hover` y `command` (ejecuta al hacer clic) o `suggest-command` (solo rellena el comando en el chat).
- `allowed-click-commands` y `allowed-suggest-commands`: allowlists exactas e independientes; una sugerencia tampoco se muestra si no está aprobada.

Los botones que usan `command` ejecutan un comando **solo cuando el jugador hace clic** y como el jugador. Nunca se ejecutan automáticamente por escribir una frase. El comando completo debe coincidir exactamente con una entrada de `allowed-click-commands`; no basta con permitir la raíz. Los botones `suggest-command` solo proponen el comando y usan `allowed-suggest-commands`; nunca lo ejecutan. Así, permitir `mail inbox` no habilita `mail send`, y permitir `chatgame stats` no habilita `chatgame stop`. Los namespaces, separadores de comandos, saltos de línea y raíces administrativas sensibles se rechazan. Por seguridad, `sourcechat` solo se permite sin argumentos y `chatgame` solo admite `chatgame stats`; los permisos del jugador siguen siendo comprobados por Bukkit y el plugin que registra cada comando.

Ejemplo:

```yaml
enabled: true
allowed-click-commands:
  - rules
  - 'chatgame stats'
  - 'mail inbox'
triggers:
  rules:
    enabled: true
    mode: contains
    match: ["reglas", "normas"]
    permission: ""
    cooldown-seconds: 20
    response:
      - "<gray>Consulta las reglas del servidor:"
    buttons:
      - label: "<green>[Abrir reglas]"
        hover: "<gray>Ver las reglas completas"
        command: "rules"
```

No añadas comandos que concedan permisos, ejecuten acciones de consola, administren plugins o permitan actuar sobre otros. La allowlist exacta reduce la superficie de ataque; revisa también los permisos que el servidor asigne al comando permitido.

## Discord

Archivo: `plugins/SourceChat/config.yml`, sección `discord`.

- `channels` selecciona los canales del juego que pueden publicarse en Discord.
- `include-restricted: false` es el valor seguro predeterminado: los canales privados/restringidos no se reenvían aunque su ID aparezca en `channels`. Se consideran restringidos los canales con permiso, radio, mundo fijo, lista de mundos o separación por grupos de mundos.
- Para publicar deliberadamente un canal restringido, establece `include-restricted: true` y revisa antes los canales incluidos. Esa opción afecta a todos los canales restringidos seleccionados; no es una allowlist individual de canales privados.
- `command-logs.enabled` está desactivado por defecto. Si se activa, los comandos no excluidos se envían al webhook; SourceChat bloquea siempre los comandos de autenticación, recuperación, mensajes privados, correo, soporte privado y canales de staff. Revisa también los comandos de autenticación añadidos por otros plugins.
- Las alertas de moderación usan el canal de eventos `alerts`.

Define el webhook saliente en `SOURCECHAT_DISCORD_WEBHOOK`; `discord.webhook-url` ya no se acepta y solo genera un aviso si encuentra una credencial heredada. El token del Gateway se lee exclusivamente de `SOURCECHAT_DISCORD_TOKEN`; `discord.inbound.bot-token` ya no se utiliza. No guardes credenciales en repositorios, archivos compartidos ni logs. Usa canales de prueba y revisa los permisos de Discord antes de activar el módulo.

### Discord entrante

**Moderación entrante:** el Gateway no ejecuta `ChatListener`, pero cuando `Filters` está disponible cada mensaje de una ruta confiable pasa por `Filters.checkExternalContent()` en el hilo principal antes de entregarse. Se evalúan las reglas globales aplicables; las que requieren mundo o permisos de un jugador fallan cerradas. `trusted: true` solo declara que el canal de Discord está bajo control administrativo: no omite ni sustituye los filtros. Las rutas antiguas `ID: "etiqueta"` y las rutas estructuradas sin `trusted: true` no se retransmiten. Cuando la regla coincidente tiene `alert: true`, SourceChat registra un incidente externo con autor, canal, módulo, regla y acción, avisa a los jugadores con `sourcechat.alerts` y envía una alerta resumida a Discord; el texto original no se almacena ni se incluye en la alerta. La E2E con un mensaje real de Discord sigue pendiente.


`discord.inbound.channels` admite dos formatos:

- `ID: "etiqueta"` se sigue leyendo para compatibilidad, pero ahora queda sin confianza y no retransmite mensajes.
- `ID: { label, trusted, allow-unmoderated, permission, console }` define la ruta. `trusted` debe ser `true` para aceptar mensajes; su valor predeterminado es `false`. `allow-unmoderated` también es `false` por defecto y solo habilita la retransmisión como fallback de emergencia cuando `Filters` no está disponible. Si `Filters` está disponible, los mensajes siempre pasan por moderación, aunque `allow-unmoderated: true`. Si se configura `permission`, solo los jugadores con ese permiso reciben los mensajes y la consola queda excluida por defecto. `console` también es `false` por defecto; solo `console: true` habilita la consola explícitamente.

Ejemplo de canal privado:

```yaml
inbound:
  enabled: true
  channels:
    "123456789012345678":
      label: "Discord Staff"
      trusted: true # declara confianza administrativa; no aplica filtros
      allow-unmoderated: false # fallback de emergencia solo si Filters no está disponible
      permission: "sourcechat.discord.inbound.staff"
      console: false # la consola no recibe mensajes salvo opt-in explícito
```

No agregues canales privados como rutas públicas de cadena. Configura permisos separados para cada ruta y verifica que el ID sea el del canal correcto.

## Certificación local de integraciones

La certificación automatizada usa únicamente recursos locales y no necesita credenciales de Discord:

- El transporte HTTP saliente de webhooks se prueba contra un servidor mock de loopback. Se verifica el método POST, el cuerpo JSON, `Content-Type`, la respuesta HTTP y la cabecera `Retry-After` usada por el control de rate limit.
- El validador de destino sigue aceptando únicamente las rutas HTTPS oficiales de Discord; el endpoint HTTP local se utiliza solo directamente contra la capa de transporte durante las pruebas.
- El Gateway entrante tiene pruebas de confianza explícita por canal, exclusión de bots/webhooks, sanitización de menciones y controles, límite global de cinco mensajes por diez segundos, reensamblado de frames fragmentados y descarte de frames sobredimensionados.
- La integración funcional Paper/Purpur comprueba que las respuestas FAQ y los flujos conversacionales sean privados y no lleguen a un segundo jugador.
- No se conecta a Discord real ni se simulan tokens válidos. La prueba E2E con un bot alojado en Discord queda fuera de esta certificación local y requiere credenciales y un servidor de staging administrado por el operador.

## Privacidad y staging

Antes de producción comprueba:

1. Un mensaje en `global` solo se envía si el canal está seleccionado.
2. Un mensaje en `staff`, `local` o un canal por permiso no se envía con `include-restricted: false`.
3. La opción `include-restricted: true` solo se activa tras una decisión consciente del administrador.
4. Los comandos de login, contraseñas, 2FA, recuperación, mensajes privados y correo nunca aparecen en los logs de comandos.
5. Los botones FAQ no permiten `op`, `stop`, `reload`, namespaces ni comandos fuera de la allowlist.
6. Las respuestas de los bots se entregan solo al jugador que activó la regla.
7. Los canales privados de Discord entrantes usan una ruta con permiso explícito, `console: false` y `allow-unmoderated: false`; no se configuran como cadenas públicas. Comprueba además que las reglas `WARN` externas generen una alerta visible al staff.

La integración no debe utilizarse para publicar conversaciones privadas ni datos de autenticación. La existencia de un webhook no convierte un canal privado en público.


## Flujos conversacionales

Archivo: `plugins/SourceChat/chat-bot-flows.yml`

Los flujos complementan las FAQ y permiten mantener una conversación privada de varios pasos:

- Inician con frases exactas, contenidas, por prefijo o mediante Regex validada.
- Cada paso puede enviar varias respuestas, capturar el texto del jugador en una variable y continuar a otro paso.
- Las rutas se evalúan en orden y pueden depender de permisos, valores de variables, contenido de variables o Regex de la respuesta.
- Las variables se pueden usar en respuestas MiniMessage como `<var_tema>`; también existe `<input>` y `<player>`.
- Las acciones disponibles son únicamente `set`, `unset` y `clear`. No hay ejecución de comandos de consola ni acciones arbitrarias.
- Los botones de flujo solo sugieren comandos con `suggest-command`; cada comando completo debe estar en `allowed-suggest-commands`. Sugerir no ejecuta.
- Escribe `cancelar`, `cancel` o `salir` para cerrar una conversación activa.

Ejemplo mínimo:

```yaml
flows:
  soporte:
    enabled: true
    persistent: true
    start-mode: exact
    start-match: ["ayuda guiada"]
    initial: pregunta
    steps:
      pregunta:
        response:
          - "<aqua>¿Qué necesitas?</aqua>"
        capture: tema
        next: final
      final:
        response:
          - "<gray>Recibido: <white><var_tema></white>"
        end: true
```

### Persistencia y privacidad

- La persistencia se activa por flujo con `persistent: true`; si es `false`, la sesión solo existe mientras el servidor está encendido. Las variables de un flujo persistente se conservan por jugador incluso después de finalizar la conversación y pueden reutilizarse en otros flujos persistentes.
- Las respuestas capturadas pueden contener texto escrito por jugadores. Las sesiones y variables persistentes se guardan en `chat-bot-data.yml`, incluso después de finalizar el flujo; informa a tu comunidad y no solicites contraseñas, códigos de autenticación ni datos sensibles. Usa la acción `unset` o `clear` para limpiar variables que ya no necesites.
- El almacenamiento tiene límites de 2 MiB, 1.000 sesiones, 12 variables por sesión y 256 caracteres por valor. La caducidad se configura en `storage.max-age-days`.
- Si el archivo de datos está dañado o supera el límite, SourceChat lo conserva sin sobrescribirlo y desactiva su escritura.
- Regex utiliza el validador de seguridad de SourceChat y un presupuesto de análisis; evita patrones innecesariamente complejos.
- El flujo de ejemplo incluido está desactivado. Actívalo solo después de personalizar textos, permisos y sugerencias.


## Seguridad del Discord entrante: moderación contextual

Las rutas entrantes requieren `trusted: true` para aceptar mensajes del canal declarado. Si el módulo Filters está activo, SourceChat analiza cada mensaje de Discord en el hilo principal antes de entregarlo:

- Se aplican los módulos globales `security`, `client`, `advertisement`, `offense` y `toxicity` con sus regex, normalización, listas permitidas y presupuesto de análisis.
- Las coincidencias `BLOCK` y `WARN` bloquean el mensaje externo. Si la regla tiene `alert: true`, se registra y notifica el incidente sin guardar el texto original. Las reglas `REPLACE` aplican la sustitución antes de retransmitirlo.
- No se inventa un jugador para evaluar el mensaje. No se atribuyen infracciones, puntos, comandos, sonidos ni sanciones a los jugadores que reciben el mensaje. En contenido externo, `WARN` bloquea la retransmisión porque no existe un jugador al que mostrarle la advertencia; si la regla tiene `alert: true`, se registra y notifica el incidente sin guardar el texto original. Con `alert: false`, el contenido se bloquea sin generar una alerta.
- Las reglas que dependan de mundos o de `except-permission` no pueden evaluarse con identidad externa. Si existe una regla de ese tipo en un módulo activo, el mensaje se bloquea de forma preventiva.
- El módulo `user` (spam/rate limit individual) no se aplica al autor externo: Discord ya tiene su propio límite de entrada y no existe una identidad Minecraft a la que atribuir esa historia.

`allow-unmoderated: true` queda como excepción de emergencia: solo permite retransmitir si Filters no está disponible. Con Filters activo, el mensaje siempre pasa por moderación; esta opción no desactiva los filtros. Si Filters no está disponible y la opción permanece en `false`, el mensaje se descarta. Mantén `trusted: false` en canales que no controles.

La moderación externa no ejecuta sanciones ni suma puntos al historial de ningún jugador receptor. Las alertas se registran como incidentes de origen externo, sin guardar el texto original. Las pruebas de transporte y moderación se certificarán contra simuladores HTTP/WebSocket locales, sin credenciales ni conexiones reales de Discord.
