# Guía de módulos

Cada módulo tiene una función concreta. Activa solo lo que tu servidor utilizará y personaliza sus archivos antes de producción.

## 1. Anuncios automáticos

Los anuncios se administran desde la carpeta `announcements/`. Los archivos de ejemplo se agrupan por temas; cada grupo puede tener su propio intervalo y mensajes.

Flujo recomendado:

1. Abre los archivos de `announcements/`.
2. Sustituye cada texto de demostración por información real.
3. Ajusta los intervalos para que no saturen el chat.
4. Comprueba que los anuncios no prometen recompensas, eventos o enlaces inexistentes.
5. Recarga con `/sourcechat reload`.

Los intervalos cortos de la configuración de demostración son para probar, no para producción.

## 2. Entrada, salida y bienvenida privada

Son dos sistemas diferentes:

- `joinquit`: anuncios públicos que ven los jugadores cuando alguien entra o sale.
- `motd`: mensaje privado de bienvenida que recibe el jugador que entra.

Los perfiles pueden depender de permisos. Ejemplo conceptual de un mensaje público personalizado en `config.yml`:

```yaml
joinquit:
  log-to-console: false
  profiles:
    default:
      priority: 0
      permission: ""
      join:
        messages:
          - "<dark_gray>[<green>+</green>] <green><displayname></green> <gray>se unió al servidor"
      quit:
        messages:
          - "<dark_gray>[<red>-</red>] <gray><displayname> salió del servidor"
```

Ajusta el texto al esquema de tu archivo existente; no elimines perfiles ni claves que ya uses. El perfil con mayor prioridad cuyo permiso tenga el jugador es el que se aplica.

Para la bienvenida privada, edita `motd.profiles.default` en `config.yml`. Puedes previsualizar con:

```text
/sourcechat motd list
/sourcechat motd preview
/sourcechat motd preview vip
```

Para usar una imagen local, coloca el archivo en `plugins/SourceChat/images/` y configura el perfil para usar `source: file` y el nombre del archivo. Para la cabeza del jugador, usa `source: player`. Consulta el README para las opciones de alineación y tamaño. Las imágenes externas necesitan acceso de red y deben probarse en staging.

## 3. Filtros y moderación automática

Los archivos se encuentran en `filters/`. Entre los módulos de filtro hay controles de seguridad, clientes, publicidad, ofensas, toxicidad/amenazas y reglas propias. El archivo `filters/security.yml` contiene la protección de comandos y reglas relacionadas con contenido peligroso. `filters/toxicity.yml` separa amenazas, intimidación y acoso grave del diccionario de profanidad. Sus patrones iniciales cubren ES/EN/PT/FR/DE/RU/IT/NL/PL/TR y solo generan alertas, con cero puntos, por defecto; revisa los falsos positivos y el comportamiento en el laboratorio aislado de preproducción antes de cambiar la acción.

Administración:

```text
/sourcechat filter gui
/sourcechat filter test <texto>
/sourcechat filter reload
/sourcechat filter list
/sourcechat filter stats
/sourcechat filter log
```

La GUI permite activar/desactivar módulos y reglas integradas o personalizadas. Las reglas avanzadas y listas de comandos se editan en YAML.

El historial de infracciones y el estado de puntos usan límites globales de seguridad: hasta 50.000 jugadores y 250.000 entradas retenidas en total, además del límite individual configurado. Si una instalación supera esos topes, SourceChat conserva el archivo anterior y pausa su persistencia en vez de cargar o sobrescribir un historial parcial.

Ejemplo de regla personalizada (colócala dentro de `rules:` en el archivo del módulo apropiado):

```yaml
rules:
  ejemplo:
    enabled: true
    regex: "(?i)\\btexto-prohibido\\b"
    action: block
    points: 3
    message: "<red>Ese mensaje no está permitido."
    alert: true
```

Acciones documentadas: `block`, `replace` y `warn`. Usa expresiones regulares sencillas, prueba falsos positivos y revisa el comportamiento en staging. No pegues patrones complejos sin entenderlos.

### Diccionario de moderación y evasiones

El módulo `offense` carga los paquetes locales `filters/languages/{idioma}.yml`. Los paquetes disponibles son español (`es`), inglés (`en`), alemán (`de`), francés (`fr`), portugués (`pt`), ruso (`ru`), italiano (`it`), neerlandés (`nl`), polaco (`pl`) y turco (`tr`). Activa solo los idiomas relevantes para tu comunidad en `filters/offense.yml`.

- `max-words` limita a 500–6000 **términos fuente únicos** combinados; no equivale al número de variantes que se pueden detectar.
- `words` permite agregar términos propios del servidor.
- Los términos repetidos entre paquetes se deduplican; los términos inválidos se rechazan.
- La consola informa cuántos términos únicos se cargaron por paquete, además de duplicados, entradas rechazadas y entradas que excedieron el límite. Usa `/sourcechat filter stats` para consultar esas cifras en cualquier momento. Desde la GUI principal de filtros abre el diccionario para activar/desactivar los diez paquetes, consultar estadísticas, añadir/eliminar términos con el formato `idioma:término` (por ejemplo `es:palabra`) y gestionar excepciones exactas con `add:término` o `remove:término`. El acceso a la GUI del diccionario y su edición requieren `sourcechat.filter.lexicon`; el paquete debe estar habilitado en `languages`.
- La normalización usa puntos de código Unicode y NFKD: conserva caracteres suplementarios, expande ligaduras de compatibilidad y elimina marcas combinantes/formato; también tolera separadores, letras repetidas, ciertas sustituciones visuales y leetspeak. Los reemplazos mantienen un mapa de offsets hacia el texto original para no cortar ni desplazar caracteres cuando la normalización cambia la longitud.
- Los patrones se compilan en bloques acotados; las estadísticas distinguen términos duplicados, inválidos y únicos que exceden el límite configurado.
- `word-whitelist` permite excepciones por término completo normalizado; no uses excepciones parciales. La GUI limita la lista a 500 excepciones; la carga también limita las entradas YAML por lista y las reglas personalizadas para proteger el tiempo de inicio y el coste por mensaje.
- Las listas de políticas de comandos globales y por grupo, subcomandos, exclusiones de CommandSpy, nombres de clientes y TLD también tienen topes de carga; las entradas que exceden el máximo se ignoran con un aviso en consola. Los grupos de comandos se limitan a 100 y cada lista de grupo a 1000 entradas. Si una lista editable del diccionario excede su límite, la GUI rechaza la modificación en vez de guardar solo el prefijo y truncar el archivo.
- En allowlists de dominios de publicidad puedes autorizar cualquier puerto con `youtube.com` o restringirlo a uno concreto con `youtube.com:443`; los puertos inválidos y las URLs con user-info se rechazan.

El diccionario actual es una base curada, no una promesa de 6000 términos ni de cobertura perfecta. Añade vocabulario regional con cuidado y revisa los falsos positivos antes de activar reglas más estrictas. No descargues ni combines listas sin revisar su licencia, idioma, calidad y contexto.

### Protección de comandos

En `filters/security.yml`:

- `command-mode: blocklist`: bloquea los comandos incluidos en `blocked-commands`.
- `command-mode: allowlist`: solo permite los comandos de `allowed-commands`.

El modo allowlist puede impedir comandos legítimos de otros plugins. Construye y prueba la lista con cuentas de cada rango antes de activarlo. `sourcechat.bypass.commands` permite al personal autorizado saltarse la restricción.

El Command Guard también normaliza namespaces y aliases declarados por Bukkit (`commands.yml`) y por los `plugin.yml` de los plugins cargados. Para restringir el primer subcomando usa `blocked-subcommands`, `allowed-subcommands` y `hide-tab-subcommands` en `filters/security.yml`; por ejemplo, `lp user` controla esa ruta. Los grupos admiten `blocked-subcommands`, `unblocked-subcommands`, `allowed-subcommands`, `denied-subcommands`, `hide-tab-subcommands` y `show-tab-subcommands`, con herencia igual que las listas de comandos raíz. La ocultación de TAB es independiente del bloqueo de ejecución. Después de instalar o actualizar plugins que registren aliases, recarga los filtros para reconstruir el mapa de aliases.

## 4. Minijuegos de chat

Los juegos automáticos se configuran en `chatgames/games.yml`; los datos de preguntas, palabras y acertijos viven en otros archivos de `chatgames/`. El Arcade visual tiene configuración separada.

Ejemplo de ajustes generales:

```yaml
enabled: true
interval-seconds: 600
min-players: 2
```

Usa estos valores en la sección correspondiente del archivo existente. `interval-seconds: 600` representa diez minutos. Los juegos individuales se controlan en `kinds:`:

```yaml
kinds:
  math:
    enabled: true
    weight: 10
  trivia:
    enabled: true
    weight: 5
  click:
    enabled: false
    weight: 0
```

- `enabled`: permite o desactiva ese tipo de juego.
- `weight`: peso relativo para elegirlo; un valor mayor aumenta la probabilidad frente a otros juegos habilitados.
- `weight: 0`: no debe seleccionarse aleatoriamente.

Para desactivar un juego, usa `enabled: false`. Para cambiar las recompensas, revisa `rewards` en `games.yml`. Los comandos de recompensa son comandos de consola configurables por el administrador. Se admiten hasta 25 comandos adicionales por lista y 512 caracteres por comando; no se aceptan comandos multilínea ni caracteres de control. Prueba primero con una recompensa inocua y nunca copies comandos de fuentes no confiables.

Comandos útiles:

```text
/chatgame top
/chatgame stats
/chatgame start
/chatgame stop
/sourcechat game
```

Los comandos concretos disponibles dependen del subcomando y permisos configurados. `sourcechat.games.start` permite iniciar juegos y `sourcechat.games.vote` permite votar.

## 5. Tokens del chat

Con el módulo `tokens`, los jugadores pueden compartir información contextual usando tokens como:

- `[item]`: objeto de la mano.
- `[inv]`: vista del inventario.
- `[ender]`: vista del cofre de Ender.
- `[pos]`: posición del jugador.

Los permisos específicos son `sourcechat.token.item`, `.inv`, `.ender` y `.pos`. Si un token no funciona, comprueba que el módulo está activo, que el jugador tiene el permiso y que cumple las condiciones (por ejemplo, tener un objeto en la mano).

## 6. Menciones

Los jugadores mencionan con `@Nombre`. Revisa el color y sonido en `mentions:` de `config.yml`. El permiso `sourcechat.mention.everyone` debe reservarse a rangos autorizados. Si las menciones parciales están activadas, se resuelven solo cuando no hay ambigüedad.

## 7. Respuestas automáticas (chat-bots.yml)

El archivo `chat-bots.yml` permite respuestas privadas automáticas. Cada trigger tiene coincidencia literal; no utiliza Regex.

Ejemplo:

```yaml
enabled: true
triggers:
  web:
    enabled: true
    mode: contains
    match: ["web", "pagina", "página"]
    permission: ""
    cooldown-seconds: 20
    response:
      - "<aqua>Web</aqua> <gray>Visita https://mi-servidor.example"
```

Modos admitidos para FAQ: `exact`, `contains`, `starts-with` y `regex` validada. Usa `permission` si una respuesta debe ser visible solo para cierto rango. Las respuestas son privadas y tienen cooldown por jugador. Para botones y allowlist exacta de comandos, consulta [ChatBots y privacidad de Discord](CHATBOTS-DISCORD.md).

Los flujos conversacionales avanzados se configuran por separado en `chat-bot-flows.yml`: permiten Regex validada, pasos encadenados, variables por jugador, rutas condicionales, acciones seguras (`set`, `unset`, `clear`) y botones que solo sugieren comandos. La persistencia se activa por flujo con `persistent: true`; los datos se guardan en `chat-bot-data.yml`. Revisa la sección de privacidad antes de almacenar respuestas de jugadores. Consulta [la guía completa de ChatBots](CHATBOTS-DISCORD.md).

## 8. SourceMail — correo offline

SourceMail ofrece bandeja de entrada y enviados, mensajes para jugadores desconectados y adjuntos del objeto de la mano principal.

Comandos:

```text
/mail inbox
/mail outbox
/mail send <jugador> <asunto> | <mensaje>
/mail attach <jugador> <asunto> | <mensaje>
/mail read <uuid>
/mail delete <uuid>
```

Permisos:
- `sourcechat.mail.use`: utilizar el buzón.
- `sourcechat.mail.attach`: adjuntar el objeto de la mano.
- `sourcechat.mail.bypass-ignore`: enviar aunque el destinatario ignore al remitente.
- `sourcechat.mail.bypass-cooldown`: ignorar el cooldown.

Los límites de capacidad, longitud, adjuntos y cooldown están en `mail:` de `config.yml`. Los valores predeterminados incluyen 50 correos por jugador, 5000 globales, 500 caracteres de cuerpo, 64 KiB por adjunto y 10 segundos de cooldown.

**Prueba los adjuntos en un servidor de staging.** El sistema usa transacciones de dos fases para recuperar el objeto si el servidor se interrumpe durante el envío o la recogida. No edites manualmente `mail.yml` mientras el servidor está encendido. Haz copia de seguridad antes de cambios o actualizaciones.

## 9. Discord

El módulo está apagado de fábrica. Hay dos integraciones diferentes:

### Juego → Discord (webhook)

1. Crea un webhook en un canal de prueba de Discord.
2. Define su URL en la variable de entorno `SOURCECHAT_DISCORD_WEBHOOK` del proceso del servidor; no la escribas en `config.yml`, repositorios ni logs.
3. Enciende `modules.discord` solo después de configurar el secreto.
4. Configura los eventos y canales que se enviarán.
5. Reinicia el proceso del servidor y prueba con mensajes no sensibles. El módulo saliente no necesita token de bot; el Gateway entrante usa `SOURCECHAT_DISCORD_TOKEN` por separado.

Los campos heredados `discord.webhook-url` y `discord.inbound.bot-token` se ignoran deliberadamente. Consulta [ChatBots y Discord](CHATBOTS-DISCORD.md) para la configuración segura y los permisos requeridos.

Nunca subas la URL del webhook a GitHub. SourceChat valida los hosts y rutas de webhook permitidos, pero la URL sigue siendo un secreto.

### Discord → juego (bot)

Configura un bot en el portal de desarrolladores de Discord, activa el intent de contenido de mensajes si corresponde y guarda el token preferiblemente en la variable de entorno `SOURCECHAT_DISCORD_TOKEN`. Mapea los IDs de canales de Discord a canales de SourceChat en `discord.inbound.channels`.

No pegues tokens en capturas, tickets ni repositorios. Prueba reconexión y apagado limpio en staging.

## 10. Qué hacer si un módulo falla

- Ejecuta `/sourcechat info` y revisa la consola.
- Comprueba que el módulo está habilitado.
- Ejecuta `/sourcechat check`.
- Revisa el archivo YAML indicado por el diagnóstico.
- Prueba apagar solo el módulo afectado; no desactives todo SourceChat para ocultar un problema.
- Conserva los logs y una copia de los archivos antes de cambiar varias opciones a la vez.

El README principal incluye detalles adicionales de cada subsistema y sus límites conocidos.


### Privacidad de la moderación

Los mensajes privados, SourceMail, solicitudes `/helpop` y canales restringidos siguen pasando por las reglas de moderación, pero el contenido original se redacta en el historial y las alertas de filtros. Se conserva el jugador, módulo, regla y acción para auditoría sin copiar el texto privado.


La normalización del diccionario y la generación de patrones procesan letras Unicode por puntos de código, además de los caracteres latinos básicos. La detección de homoglifos cubre sustituciones comunes del alfabeto cirílico, griego y variantes latinas compatibles; no equivale a una transliteración completa de todos los alfabetos.


El detector de spam normaliza y compara texto por puntos de código Unicode; el porcentaje de símbolos no cuenta por separado los pares sustitutos de caracteres suplementarios.
