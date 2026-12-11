# ChatBots y privacidad de Discord

SourceChat incluye respuestas FAQ privadas y una integración Discord saliente. Este documento describe el comportamiento actual; no presupone comprensión semántica ni IA.

## ChatBots

Archivo: `plugins/SourceChat/chat-bots.yml`

- `enabled`: activa o desactiva el motor.
- `triggers.<id>.match`: frases o palabras que activan una respuesta.
- `mode`: `exact`, `contains` o `starts-with`. Son coincidencias literales; no se ejecutan expresiones regulares.
- `permission`: permiso opcional requerido para que el jugador reciba esa respuesta.
- `cooldown-seconds`: intervalo por jugador y regla, limitado a una hora.
- `response`: hasta diez líneas privadas con formato MiniMessage y placeholder `<player>`.
- `buttons`: hasta cinco botones por regla. Cada botón acepta `label`, `hover` y `command`.

Los botones ejecutan un comando **solo cuando el jugador hace clic**. Nunca se ejecutan automáticamente por escribir una frase. El comando debe pertenecer a `allowed-click-commands`, que contiene las raíces permitidas. Los namespaces, separadores de comandos, saltos de línea y raíces administrativas sensibles se rechazan. Bukkit y el plugin que registra el comando siguen comprobando los permisos del jugador.

Ejemplo:

```yaml
enabled: true
allowed-click-commands: [rules, games, mail]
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

No añadas a la allowlist comandos que concedan permisos, ejecuten acciones de consola, administren plugins o permitan a un jugador actuar sobre otros. La allowlist limita las raíces, no sustituye la revisión de los subcomandos de cada plugin.

## Discord

Archivo: `plugins/SourceChat/config.yml`, sección `discord`.

- `channels` selecciona los canales del juego que pueden publicarse en Discord.
- `include-restricted: false` es el valor seguro predeterminado: los canales privados/restringidos no se reenvían aunque su ID aparezca en `channels`.
- Para publicar deliberadamente un canal restringido, establece `include-restricted: true` y revisa antes los canales incluidos. Esa opción afecta a todos los canales restringidos seleccionados; no es una allowlist individual de canales privados.
- `command-logs.enabled` permite el envío de comandos configurados; SourceChat excluye comandos sensibles de autenticación, recuperación, mensajes privados y correo.
- Las alertas de moderación usan el canal de eventos `alerts`.

No configures webhooks en repositorios públicos ni compartas sus URLs. Usa canales de prueba y revisa los permisos de Discord antes de activar el módulo.

## Privacidad y staging

Antes de producción comprueba:

1. Un mensaje en `global` solo se envía si el canal está seleccionado.
2. Un mensaje en `staff`, `local` o un canal por permiso no se envía con `include-restricted: false`.
3. La opción `include-restricted: true` solo se activa tras una decisión consciente del administrador.
4. Los comandos de login, contraseñas, 2FA, recuperación, mensajes privados y correo nunca aparecen en los logs de comandos.
5. Los botones FAQ no permiten `op`, `stop`, `reload`, namespaces ni comandos fuera de la allowlist.
6. Las respuestas de los bots se entregan solo al jugador que activó la regla.

La integración no debe utilizarse para publicar conversaciones privadas ni datos de autenticación. La existencia de un webhook no convierte un canal privado en público.
