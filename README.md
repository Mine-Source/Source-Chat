# Source Chat 3.1 — por Mine Source

Chat para **Paper 1.21+** (Java 21). Canales, ítems interactivos, tienda de cosméticos, filtros y antispam, anuncios,
minijuegos, menús, bienvenidas con imagen (skin, logo o GIF), Discord (salida y entrada) e idiomas. Sin dependencias obligatorias
(PlaceholderAPI y Vault son opcionales). Funciona en servidores premium y no premium.

## Novedades de la 3.1 — todo se configura con archivos YAML
- **Menús 100 % editables** (`menus/*.yml`): título, tipo de inventario (cofre, tolva, mesa de crafteo, dispensador…), tamaño, posición de cada ítem, material, nombre, descripción, permisos y acciones. Puedes crear menús nuevos con solo crear un archivo.
- **Minijuegos configurables** (`chatgames/games.yml` y `chatgames/arcade.yml`): activar/apagar cada juego, probabilidad, tiempos, rangos de dificultad, recompensas, comandos de premio, retos, fiestas de chat y todo el Arcade (apuestas, tope diario, enfriamientos, tableros).
- **Bienvenida con imagen**: cabeza con la skin del jugador, una imagen (PNG/JPG) o un GIF dibujados con bloques de color junto al texto (`joinquit/*.yml → image`). Vista previa con `/sourcechat welcome preview`.
- Cada YAML trae **comentarios paso a paso** pensados para quien no sabe programar.

> Estado: el código no se pudo compilar en el entorno donde se escribió (sin red). La compilación real ocurre en GitHub Actions.
> Probado solo con comprobaciones estáticas (sintaxis, YAML, claves de idioma y permisos). Verificado/objetivo: Paper 1.21.x.
> Spigot a secas no está soportado (se usa la API de Paper y Adventure).

## Instalación
1. Sube el repositorio a GitHub: el workflow *Build & Release* compila y publica `SourceChat-<versión>.jar` en Releases.
2. Pon el jar en `plugins/` y reinicia. Se crean solo los archivos que falten; **nunca se pisan tus cambios**.
3. Al actualizar, `config.yml` recibe las claves nuevas (migración por `config-version`) sin tocar tus valores.
4. Abre `/sourcechat`.

## Estructura de carpetas
```
plugins/SourceChat/
├─ config.yml              general, módulos, canales, formatos, imágenes (images), Discord
├─ menus/*.yml             UN ARCHIVO = UN MENÚ (hub, shop, prefs, lang, games, arcade, admin, category, confirm, info + los tuyos)
├─ menu.yml                ajustes globales de menús y formato antiguo de la 3.0 (sigue funcionando)
├─ images/                 imágenes y GIF para las bienvenidas (logo.png y ejemplo.gif de muestra)
├─ sounds.yml              sonidos por evento ("id volumen tono")
├─ lang/es.yml  en.yml     textos (copia uno para añadir un idioma)
├─ channels/*.yml          un archivo = un canal (trade, help, admin de ejemplo)
├─ formats/*.yml           formatos de chat por permiso y mundo (vip, nether de ejemplo)
├─ announcements/*.yml     un archivo = un grupo de anuncios
├─ joinquit/*.yml          perfiles de bienvenida/despedida por permiso
├─ chatgames/games.yml     TODOS los ajustes de los minijuegos del chat · arcade.yml: el Arcade
├─ chatgames/*.yml         palabras, trivia, acertijos, lista de compras y frases
├─ filters/*.yml           security, advertisement, offense, client, user, punishments
├─ cosmetics/*.yml         tienda (prefijos, tags, colores, mensajes, títulos)
├─ quick/                  deja aquí listas .txt/.yml: se procesan y pasan a quick/procesado/
├─ logs/filters.log        registro de infracciones
├─ logs/actions.log        registro de acciones de moderación
└─ profiles / infractions  datos (no editar con el servidor encendido)
```

## Módulos (`modules:` en config.yml o `/sourcechat module <n> on|off`)
cosmetics · namesync · games · announcements · discord · tokens · mentions · joinquit · filters.
Si uno falla se apaga solo y el chat sigue; apagado no consume recursos.

## Idiomas
`language.default: es` (o `en`). Cada jugador elige el suyo con `/lang` (menú con banderas). Para otro idioma copia `lang/es.yml`
a `lang/fr.yml`, traduce y `/sourcechat reload`. `meta-flag` = textura de cabeza (hash, URL o base64); vacío usa el banner de `meta-icon`.
Si falta una clave se usa la copia del jar: actualizar nunca deja textos vacíos.

## Filtros (carpeta `filters/`)
Cada módulo se activa con `enabled:` o `/sourcechat filter toggle <módulo>`.
- **security**: Log4Shell/JNDI/lookups, caracteres de control y de inversión, etiquetas MiniMessage y placeholders escritos por jugadores, comandos restringidos.
- **advertisement**: IPs y dominios, incluso `play . ejemplo . com`, `ejemplo(dot)com`, "punto", acentos/cirílico y caracteres invisibles. Whitelist de dominios.
- **offense**: palabras ofensivas tolerando símbolos, letras repetidas y leetspeak.
- **client**: spam típico de clientes modificados. **user**: cooldown, repetidos/similares, flood, símbolos, mayúsculas, longitud, spam de comandos.
- **punishments.yml**: puntos de infracción que decaen solos y castigos escalonados (`warn`, `mute:2m`, `kick`, `command:...`).
- **Reglas propias** en `rules:` de cada archivo (regex validadas contra ReDoS y con presupuesto de tiempo). Ejemplo:
```yaml
rules:
  no-spoilers:
    regex: "\\bspoiler\\b"
    action: replace      # block | replace | warn
    points: 1
    alert: true
```
Protege chat, comandos, carteles, libros, yunque y tab-complete. No intercepta mensajes que otros plugins envíen directamente.

## Canales y formatos
- **Canales**: `channels.list` de config.yml **y** un archivo por canal en `channels/` (el nombre del archivo es el id; el archivo gana si coincide).
  Opciones: `display`, `shortcut` (prefijo para escribir sin cambiar de canal, ej. `$ vendo`), `permission` (ver y escribir), `radius`, `world-only`, `worlds`, `cooldown` (segundos entre mensajes en ese canal) y `format` propio.
  Cambia de canal con `/channel <id>`. Vienen de ejemplo Global, Local, Staff (config) y Trade, Help, Admin (`channels/`).
- **Formatos**: `chat.formats` (config) y `formats/*.yml` con `permission`, `worlds`, `priority` y `format`. Gana el de mayor prioridad que cumpla permiso **y** mundo.
  Placeholders: `<channel> <prefix> <tag> <player> <displayname> <world> <time> <message>`.
- **Placeholders propios clicables** (`custom-placeholders`): texto, hover y click `open_url | run_command | suggest_command | copy_to_clipboard` (ej. `[ip]` copia la IP).
- **Conversación automática**: `/conv <jugador>` envía todo lo que escribas por privado a esa persona; `/conv off` sale. Un atajo de canal la omite un mensaje.

## Moderación
| Herramienta | Uso |
|---|---|
| Silencio global | `/mute <jugador> [tiempo] [motivo]`, `/unmute` |
| Silencio por canal | `/channelmute <jugador> <canal> [tiempo\|perm]`, `/channelunmute <jugador> <canal>` (se guarda en el perfil) |
| Borrar mensajes | Quien tenga `sourcechat.delete` ve un **[✖]** al final de cada mensaje, o `/sourcechat delmsg <id\|jugador>` |
| Historial | `/sourcechat chatlog [jugador] [n]` (últimos mensajes con su id) |
| Registro de acciones | `/sourcechat actions [n] [jugador]` + archivo `logs/actions.log` (mute, canal, clear, lock, borrado...) |
| Espía | `/chatspy` (canales restringidos y privados) · `/chatspy commands` (comandos) |
| Estado del chat | `/clearchat`, `/lockchat`, `/slowmode`, `/broadcast` |

**Modos de borrado** (`chat.delete.mode`): `auto` (por defecto) usa `deleteMessage` con la firma del chat de Minecraft si existe y, si no (servidores no premium o sin chat firmado), cae a `resend`, que limpia la pantalla de quienes lo vieron y reenvía el historial reciente sin ese mensaje; también puedes forzar `signature` o `resend`.
Limitación: en modo `resend` el historial reenviado es el que Source Chat guardó (`chat.log-size`); los mensajes de otros plugins que no pasen por Source Chat no se reenvían.

## Efectos visuales
- **Toasts** (notificaciones tipo logro) en anuncios y bienvenidas: bloque `toast: {icon, frame, title, description}`. Se hacen con un avance temporal que se revoca y elimina solo; si el servidor no lo admite se usa la ActionBar y se avisa una vez en consola. Desactivar: `toasts.enabled: false`.
- **Animaciones**: cualquier `title`, `subtitle` o `actionbar` que contenga `{phase}` se anima (valor de -1 a 1), por ejemplo `<gradient:#F59E0B:#F43F5E:{phase}>Texto</gradient>`. Duración: `fx.animation-seconds`.
- **Bienvenidas por jugador**: en `joinquit/*.yml` usa `join.players.<nombre>` y `quit.players.<nombre>`.
- Sonidos por evento en `sounds.yml`, bossbars, ActionBar, títulos, mensajes con hover/click en todo el chat.

## Anuncios (`announcements/*.yml`)
Un archivo por grupo con intervalo, orden, permiso (`"!perm"` = quien NO lo tiene), mundos, mínimo de jugadores y categoría
(los jugadores silencian categorías con `/sourcechat notify <categoría>`). Cada anuncio combina `chat`, `title`, `actionbar`,
`bossbar`, `toast`, `sound` y `commands`. Vienen ejemplos activos en `server.yml`, `features.yml` y `events.yml`. Gestión: `/announce`.

## Bienvenidas (`joinquit/*.yml`)
Gana el perfil de mayor `priority` cuyo `permission` tenga el jugador (`default.yml`, `vip.yml`, `staff.yml` de ejemplo; copia uno para crear otro).
Cada perfil admite mensajes aleatorios, primera conexión, líneas privadas, title, actionbar, bossbar, toast, sonido, comandos de consola, mensajes por jugador e **imagen**.

### Imagen junto al mensaje (cabeza, logo o GIF)
Bloque `join.image` del perfil. Se dibuja con bloques de color en el chat (no hace falta ningún mod) y tu texto va al lado, una línea por cada fila de la imagen:
```yaml
join:
  image:
    enabled: true
    source: player        # player = la skin de quien entra · file = archivo de images/ · url = dirección de internet
    # value: "logo.png"   # nombre del archivo o URL (solo con file/url)
    hat: true             # incluir la capa de pelo/sombrero de la skin
    width: 8              # ancho en bloques (2-48)
    height: 8             # alto en líneas (0 = automático según la forma)
    position: left        # left | right
    gap: 2                # espacio entre imagen y texto
    show-to: everyone     # everyone = lo ve todo el servidor · self = solo quien entra
    text:
      - ""
      - "<gradient:#8B5CF6:#22D3EE><bold>¡BIENVENIDO!</bold></gradient>"
      - "<gray>Hola, <white><player></white>"
```
- **Skin**: se lee de la propia skin del jugador (premium) y, si no se puede, de `images.player-provider` (para no premium). Si todo falla, sale el mensaje normal sin imagen.
- **GIF**: el chat de Minecraft **no puede animar**; se muestra un fotograma (`frame: first | random | <n>`).
- **Seguridad y rendimiento**: las descargas son asíncronas (no congelan el servidor), con caché, límite de tamaño y tiempo, y se rechazan direcciones internas. `images.allow-urls: false` desactiva internet y deja solo skins y archivos de `images/`.
- Ajustes globales en `config.yml → images`. Todas las opciones están explicadas dentro de `joinquit/default.yml`.
- Prueba sin entrar y salir: `/sourcechat welcome preview [perfil]` · lista de perfiles: `/sourcechat welcome list`.
- Si cambia el ancho de letra en tu resource pack y el texto se desalinea, ajusta `images.pad-ratio`.

## Discord
- **Salida**: pon la URL del webhook en `discord.webhook-url` y `modules.discord: true`. Nombre, avatar, color, `embed.title`, `embed.fields`, footer, miniatura y eventos (`chat`, `alerts`, `joins`) configurables. Las acciones de moderación (borrado, silencio de canal, clear, lock) salen como alerta.
- **Entrada** (opcional): crea un bot, activa *Message Content Intent*, invítalo y rellena `discord.inbound`. Usa la variable de entorno `SOURCECHAT_DISCORD_TOKEN` en lugar de escribir el token. Ignora bots/webhooks (sin bucles), limpia menciones y el texto nunca se interpreta como comando ni formato.

## Minijuegos y progresión
**Dónde se configura cada cosa** (sin tocar código):
| Quiero cambiar… | Archivo |
|---|---|
| Cada cuánto sale un juego, mínimo de jugadores, votación, dificultades, recompensas, racha, retos, fiestas | `chatgames/games.yml` |
| Activar/apagar un juego, su probabilidad (`weight`), tiempo, premio y rangos (números, largo, etc.) | `chatgames/games.yml → kinds:` |
| Palabras, preguntas de trivia, acertijos, lista de compras, frases | `chatgames/words.yml`, `trivia.yml`, `riddles.yml`, `shopping.yml`, `phrases.yml` |
| Arcade: apuestas, tope diario, enfriamiento, premio y tablero de cada juego | `chatgames/arcade.yml` |
| Posición, tamaño y aspecto de los menús (Games Hub, Arcade) | `menus/games.yml`, `menus/arcade.yml` |
| Nombres y textos que ven los jugadores | `lang/es.yml`, `lang/en.yml` |

Ejemplo — hacer las sumas más difíciles y que el juego de matemáticas salga más a menudo, en `games.yml`:
```yaml
kinds:
  math:
    enabled: true
    weight: 25
    hard: { a-max: 200, b-max: 30 }
```
Después de editar: `/sourcechat reload`. Cada archivo trae comentarios con todos los valores posibles. **Actualizando desde la 3.0:** `games.yml` manda sobre el bloque `games:` antiguo de `config.yml`; pasa allí tus valores personalizados.

**19 juegos de chat**: matemáticas, ordenar letras, escribir primero, trivia, al revés, letra faltante, ítem, romanos, binario, vocales, adivinar el número, ordenar números,
**álgebra** (`3x + 5 = 20`), **reacción** (frase exacta), **acertijo** (varias respuestas con `a|b`), **lista de compras** (memoriza y luego pregunta por un ítem),
**primer click** (botón en el chat, gana el primero), **pista oculta** (la palabra está en un hover) y **reto de acción** (romper, colocar, matar o agacharse N veces).
- Datos editables en `chatgames/` (`words`, `trivia`, `riddles`, `shopping`, `phrases`).
- **Votación**: cada intervalo se proponen 3 juegos con botones clicables (`/chatgame vote <1-3>`); desactívala con `games.vote.enabled: false`. Admin: `/chatgame startvote`.
- **Dificultad** (`easy|normal|hard`): rango de los problemas, tiempo y multiplicador de recompensa (`games.difficulties`).
- **Recompensa** = monedas base × dificultad × racha × booster, más comandos globales, por dificultad (`games.rewards.by-difficulty`) y por hito de victorias (`games.rewards.milestones`).
- **Puntos, victorias, racha y mejor racha**. **Desafíos** diario y semanal que se completan y pagan solos.
- **Boosters**: `/chatgame booster <jugador|all> <1-10> <duración>`.
- **Games Hub** (`/chatgame`): iniciar partida eligiendo tipo y dificultad, estadísticas, recompensas, desafíos, booster, top y acceso al Arcade. Iniciar requiere `sourcechat.games.start` y tiene enfriamiento; todo se valida al hacer click.
- Vault opcional (`economy.provider`); sin Vault se usan monedas internas.

### Arcade (`/chatgame arcade`, `chatgames/arcade.yml`, permiso `sourcechat.arcade`)
Juegos en menú, todos funcionales y con tareas canceladas al cerrar:
Memory Match, Lights Out, Sliding Puzzle, Color Sort, Whack-a-Mole, Memory Pattern, Reaction Grid, Present Pick (regalo con enfriamiento largo),
y con apuesta: **Slots** (retorno teórico ≈ 96,6 %), **Ruleta europea** (0-36; rojo/negro/par/impar 2x, docenas 3x, cero 36x; ≈ 97,3 %) y **Blackjack** (3:2, el crupier se planta en 17).
Los de habilidad pagan `reward × dificultad × booster` con **tope diario** (`daily-cap-coins`) y enfriamiento, ambos guardados en el perfil (sobreviven a reinicios); los de apuesta cobran al empezar. En Slots y Ruleta el resultado se decide y paga al instante (la animación es solo visual), así que cerrar el menú o una caída del servidor no pierden dinero. En Blackjack la apuesta queda registrada en el perfil mientras dura la mano: si te desconectas, apagas el servidor o este se cae, se te devuelve al volver; cerrar el menú a propósito equivale a rendirse.
Apuestas disponibles en `bets:` de `arcade.yml`. Cada juego se apaga con `games.<id>.enabled` y tiene su `reward`, `cooldown` y ajustes de tablero en ese archivo.

### Fiestas de chat (`/chatgame party hotpotato|chairs`, solo admin)
**Patata caliente** (el que la tiene debe pasarla con un click antes de que explote) y **Sillas musicales** (sentarse antes de tiempo elimina; hay una silla menos que jugadores). Inscripción con botón, mínimo de jugadores y premio en `games.party`.

## Menús (`menus/*.yml`)
**Un archivo = un menú.** Vienen todos los menús del plugin como archivos de ejemplo, ya listos para editar: `hub` (inicio), `shop`, `category`, `confirm`, `prefs`, `lang`, `games`, `arcade`, `admin` e `info`.
Edítalos, guarda y haz `/sourcechat reload`. Si te equivocas, la consola avisa y se usa el diseño de fábrica; para volver al original borra ese archivo (sin él se usa el diseño de fábrica). Lista de menús cargados: `/sourcechat menus`. Abrir uno: `/sourcechat menu <nombre>`.

**Qué se puede cambiar** (la lista completa está comentada al inicio de cada archivo):
| Opción | Para qué |
|---|---|
| `title` | Título (MiniMessage, degradados) o `lang:clave` traducible |
| `type` | Forma del inventario: `CHEST` (cofre), `HOPPER` (tolva, 5 huecos), `DROPPER`/`DISPENSER` (3×3), `WORKBENCH` (mesa de crafteo), `ANVIL`, `FURNACE`, `BARREL`… (también vale en español: `COFRE`, `TOLVA`, `HORNO`…) |
| `rows` | Filas del cofre (1-6). Solo con `type: CHEST`; los demás tipos tienen tamaño fijo |
| `background` / `border` | Relleno y marco |
| `open-command` | Comandos que abren el menú, p. ej. `[tienda, shop]` |
| `permission`, `open-sound` | Permiso para abrirlo y sonido al abrir |
| `items.<id>.slot` / `slots` | Posición (0 = arriba a la izquierda), varias a la vez: `[10, 12, "14-16"]` |
| `material`, `name`, `lore`, `amount`, `glow`, `model-data`, `head` | Aspecto del ítem |
| `enabled: false` | Oculta un botón sin borrarlo |
| `view-permission`, `click-permission`, `conditions`, `sound` | Quién lo ve, quién puede pulsarlo (se vuelve a validar al hacer click), condiciones y sonido |
| `actions` / `left-actions` / `right-actions` | Qué pasa al pulsar |

**Acciones** (solo existen estas, no se puede ejecutar nada raro): `[close] [menu] <nombre> [message] <texto> [actionbar] <texto> [sound] <sonido> [command] <comando como jugador> [nick] [nickreset] [help] [refresh] [toggle] mentions|sounds|messages|chat [lang] es|en`, y `[console] <comando>` solo con `allow-console-actions: true` en `menu.yml`.

**Botones de fábrica vs. botones tuyos:** los ítems con el nombre de fábrica ya hacen su función; solo cambia su `slot`, aspecto o `enabled`. Un ítem con un nombre nuevo es un botón tuyo y necesita `actions`.

**Crear un menú nuevo:** crea `menus/tienda-vip.yml`:
```yaml
title: "<gradient:#F59E0B:#F43F5E><bold>VIP</bold></gradient>"
type: HOPPER                 # tolva: 5 huecos (slots 0-4)
open-command: [vip]          # /vip lo abre
background: GRAY_STAINED_GLASS_PANE
items:
  kit:
    slot: 2
    material: DIAMOND
    name: "<aqua>Kit VIP"
    lore: ["<gray>Solo para VIP"]
    click-permission: "servidor.vip"
    actions: ["[command] kit vip", "[sound] entity.player.levelup 1 1.2", "[close]"]
```
Haz `/sourcechat reload` y abre con `/vip` o `/sourcechat menu tienda-vip`.
**Importante:** un archivo de `menus/` gana sobre el mismo menú definido en `menu.yml` (formato 3.0, que sigue funcionando). Si actualizas desde la 3.0 y tenías un `hub` propio en `menu.yml`, pásalo a `menus/hub.yml`. `overrides:` de `menu.yml` sigue valiendo para cambiar textos y materiales por clave `menu-*`.

## Comandos
| Área | Comandos |
|---|---|
| Jugador | `/sourcechat` (`/schat`), `/msg`, `/r`, `/conv`, `/ignore`, `/togglemsg`, `/helpop`, `/channel`, `/nick`, `/realname`, `/lang`, `/coins`, `/pay`, `/cosmetics`, `/chatcolor`, `/namecolor`, `/prefix`, `/tag`, `/joinmsg`, `/quitmsg`, `/jointitle`, `/chatgame top|stats|vote|arcade`, `/sourcechat notify` |
| Staff | `/mute`, `/unmute`, `/channelmute`, `/channelunmute`, `/sourcechat delmsg|chatlog|actions`, `/clearchat`, `/lockchat`, `/slowmode`, `/chatspy [commands]`, `/broadcast`, `/staffchat`, `/announce`, `/chatgame start|stop|startvote|party`, `/sourcechat filter ...` |
| Admin | `/sourcechat reload|module|quick|cosmetic|coins|info|game` |

## Permisos principales
`sourcechat.admin` · `sourcechat.mod` · `sourcechat.staffchat` · `sourcechat.announce` · `sourcechat.alerts` · `sourcechat.delete` · `sourcechat.logs` · `sourcechat.arcade` · `sourcechat.games.start` · `sourcechat.games.vote` · `sourcechat.format.vip` · `sourcechat.spy` · `sourcechat.spy.commands` ·
`sourcechat.filter.<log|points|clear|test|toggle|reload|list>` · `sourcechat.bypass.filter[.módulo]` · `sourcechat.bypass.commands` · `sourcechat.nick.color` · `sourcechat.minimessage`.

## Placeholders (PlaceholderAPI)
`%sourcechat_displayname%` (`_mini`, `_plain`) · `%sourcechat_prefix%` · `%sourcechat_tag%` · `%sourcechat_nick%` · `%sourcechat_coins%` · `%sourcechat_wins%` · `%sourcechat_language%` · `%sourcechat_channel%` · `%sourcechat_muted%` · `%sourcechat_game_active%`.

## Configuración rápida de cosméticos
`/sourcechat quick prefix` y escribe en el chat `Rey, Reina | 500, Dragón | 800 | red > gold`, o suelta un `.txt` en `quick/`.
Línea: `Nombre | precio | colores | rareza` (colores: `#hex`, nombres, `a > b` degradado, `rainbow`). Prueba sin comprar: `/sourcechat cosmetic test <jugador> <tipo> <id>`.

## Identidad y economía
`identity.mode: auto|uuid|name` (name para cracked/proxys). `economy.provider: auto|internal|vault`.

## Solución de problemas
- *"YAML inválido en X"*: el log indica el archivo; se usan los valores del jar hasta que lo corrijas.
- *La imagen/cabeza de la bienvenida no sale*: el servidor necesita internet para skins ajenas y URLs; revisa `images:` en config.yml y que `enabled: true` en el perfil. Sin imagen el mensaje sale normal. Pruébalo con `/sourcechat welcome preview`.
- *Un menú sale con el diseño de fábrica*: hay un error en su `menus/*.yml`; la consola indica archivo y motivo. Recuerda: sangría con espacios, y `"yes"`/`"no"` entre comillas si los usas como nombre.
- *Discord entrante no conecta*: revisa el token, el intent *Message Content* y los ids en `discord.inbound.channels`.
- *Módulo desactivado solo*: mira el error en consola; arregla y `/sourcechat module <n> on`.

## Seguridad y auditoría (resumen)
Revisión manual del código (sin compilar en el entorno de desarrollo):
- **Inyección de MiniMessage**: los jugadores solo usan el MiniMessage restringido (`Text.SAFE`) y sus textos se insertan siempre como `unparsed`/componentes. PlaceholderAPI se resuelve **token por token** y el resultado se escapa, así un nombre o un placeholder de otro plugin no puede meter etiquetas `<click>` ni `<hover>`. Corrección aplicada en este release.
- **Inyección de comandos**: ningún texto de jugador llega a la consola. Los botones del chat solo ejecutan comandos propios con argumentos controlados (`/sourcechat delmsg <id numérico>`, `/chatgame click <token>`) y cada uno revalida el permiso al ejecutarse. Los `commands:` de anuncios/recompensas/menús son de config (administrador) y `[console]` en menu.yml está desactivado por defecto.
- **GUI**: todo clic se valida en el momento (permiso, estado de la partida, saldo, cooldown); ocultar un botón no es protección. Los inventarios de Source Chat cancelan clics y arrastres.
- **Discord**: ignora bots y webhooks, el texto entrante nunca se ejecuta ni interpreta, el token puede ir por variable de entorno y los `allowed_mentions` van vacíos.
- **ReDoS**: las expresiones regulares de filtros se validan y se ejecutan con presupuesto de tiempo.
- **Rendimiento**: el chat asíncrono no usa la API de Bukkit para mutar estado; lo que lo necesita se pasa al hilo principal. Historial y registros tienen tope, todas las tareas se cancelan al cerrar menús o apagar módulos, y el archivo de acciones se escribe en segundo plano.
- **Datos**: YAML se valida al cargar, se usan los valores del jar si hay error, los perfiles se guardan de forma atómica y los archivos de usuario nunca se sobrescriben.

## Configurar desde cero (resumen)
1. Instala el jar, arranca y abre `/sourcechat`. Ya funciona con valores de demostración (canales, formatos, anuncios, bienvenidas, filtros, juegos y arcade).
2. Textos y colores: `lang/es.yml`. Canales: `channels/`. Formatos: `formats/`. Sonidos: `sounds.yml`.
3. Anuncios: `announcements/` y `/announce`. Bienvenidas: `joinquit/`.
4. Juegos: `games:` en config y `chatgames/`. Pon recompensas y apuestas a tu economía.
5. Moderación: da `sourcechat.mod` (y `sourcechat.delete`/`sourcechat.logs`) a tu staff.
6. Discord: webhook en `discord.webhook-url` y `modules.discord: true`.
7. `/sourcechat reload` aplica los cambios sin reiniciar.

## Limitaciones conocidas / no implementado
- No se pudo **compilar ni ejecutar** en el entorno de desarrollo; la validación fue estática. Compila en GitHub Actions y prueba en un servidor de pruebas antes de producción.
- Los textos están en `lang/es.yml` y `lang/en.yml` (equivalente a `messages_es/en`); no hay archivos `messages_*.yml` ni carpetas `rewards/` o `integrations/` separadas (las recompensas de juegos están en `chatgames/games.yml`; Discord sigue en `config.yml`).
- No hay hook de DiscordSRV (el bot propio cubre entrada y salida).
- Las fiestas de chat no usan arenas ni mundos; el reto de acción usa romper/colocar/matar/agacharse (no saltar, por fiabilidad).
- El borrado de mensajes en modo `resend` solo reenvía lo que pasó por Source Chat; en modo firma depende del chat firmado del cliente.
- Los toasts dependen de la API de avances temporales; si el servidor la rechaza se degradan a ActionBar.
- Los tipos de inventario no-cofre (mesa de crafteo, yunque, horno…) se usan solo como pantalla de botones: no calculan recetas ni guardan ítems, y su tamaño real lo fija Minecraft (no todos admiten todos los huecos).
- Los GIF se muestran como imagen fija (el chat no anima). Las imágenes se dibujan con bloques de color: en el chat pierden detalle frente a una foto real.
- Las imágenes están en las bienvenidas, no en los anuncios automáticos.
- La alineación texto/imagen depende del ancho de letra del cliente; `images.pad-ratio` ayuda a ajustarla.
- Las descargas de imagen resuelven el DNS dos veces: la protección contra direcciones internas es buena pero no a prueba de ataques de DNS rebinding (la URL solo la define el administrador).
