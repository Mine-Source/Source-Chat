# SourceChat 4.1 — Documentación oficial

> Plugin modular de chat, comunicación y moderación para Paper. Esta guía describe el comportamiento real de la versión del repositorio; las integraciones externas requieren sus propias credenciales y los ejemplos deben personalizarse antes de producción.

Antes de probar en un servidor, sigue la [lista de verificación de preproducción](PREPRODUCTION_CHECKLIST.md).

**Plugin de chat para servidores de Minecraft, por Mine Source.**
Versión 4.1 · Para **Paper 1.21.11** · Java 21 · Funciona en servidores premium y no premium (cracked).

Esta guía está escrita para personas que **nunca han configurado un plugin**. No necesitas saber programar: todo se cambia
escribiendo en archivos de texto o con menús dentro del juego. Si es tu primera vez, lee las secciones 1 a 5 en orden y después
usa el resto como consulta.

## Guía para administradores y propietarios de servidores

¿Vas a instalar SourceChat en un servidor real? Empieza por la **[documentación de producción](docs/README.md)**. Está organizada por tareas y explica la instalación, configuración, módulos, menús, permisos, actualizaciones y solución de problemas con ejemplos.

- [Instalación y preparación para producción](docs/INSTALACION-PRODUCCION.md)
- [Configuración general con ejemplos](docs/CONFIGURACION.md)
- [Guía de todos los módulos](docs/MODULOS.md)
- [Menús, botones y permisos](docs/MENUS-Y-PERMISOS.md)
- [Operación, actualizaciones y soporte](docs/OPERACION-Y-SOPORTE.md)
- [Pruebas obligatorias de preproducción](PREPRODUCTION_CHECKLIST.md)

**Ruta recomendada:** instalación → configuración → módulos que utilizarás → permisos → pruebas de staging. No publiques la configuración de demostración sin personalizarla.

---

---

## Perfil de demostración incluido

Una instalación nueva está preparada para que el administrador pueda descubrir las funciones sin construir toda la configuración desde cero. Los módulos locales vienen activados en `config.yml`: `namesync`, `games`, `announcements`, `tokens`, `mentions`, `joinquit`, `motd`, `filters`, `mail` y `chatbots`. Discord es la única excepción: permanece apagado hasta que el propietario añada un webhook o las credenciales reales del bot.

Los archivos de ejemplo incluyen anuncios informativos, canales, reglas, perfiles MOTD, filtros y asistentes de chat. Los nombres, enlaces, normas, recompensas y textos de muestra son **datos ficticios**, no servicios reales ni una comunidad ya configurada. Reemplázalos antes de abrir el servidor al público. Los anuncios de demostración tienen intervalos cortos para facilitar la comprobación inicial; aumenta esos intervalos en producción.

La activación no equivale a una integración externa lista: Vault y PlaceholderAPI solo se detectan si están instalados; Discord necesita credenciales; SourceCosmetics muestra su acceso únicamente cuando el plugin está presente. No pegues tokens ni secretos en el repositorio.

---

## Índice

1. [¿Qué es Source Chat y qué hace?](#1-qué-es-source-chat-y-qué-hace)
2. [Instalación paso a paso](#2-instalación-paso-a-paso)
3. [Tu primer día: lo que debes hacer](#3-tu-primer-día-lo-que-debes-hacer)
4. [Cómo se editan los archivos (YAML) — léelo antes de tocar nada](#4-cómo-se-editan-los-archivos-yaml)
5. [Cómo escribir textos con color (MiniMessage)](#5-cómo-escribir-textos-con-color-minimessage)
6. [Mapa de carpetas: qué archivo cambia qué](#6-mapa-de-carpetas-qué-archivo-cambia-qué)
7. [Módulos: encender y apagar partes del plugin](#7-módulos-encender-y-apagar-partes-del-plugin)
8. [El chat: formatos, canales y mensajes privados](#8-el-chat-formatos-canales-y-mensajes-privados)
9. [Cosas interactivas del chat: [item], @menciones, emojis y placeholders propios](#9-cosas-interactivas-del-chat)
10. [Moderación y filtros](#10-moderación-y-filtros)
11. [Anuncios automáticos](#11-anuncios-automáticos)
12. [MOTD: mensajes de entrada y despedida (con cabeza, imagen o GIF)](#12-motd-mensajes-de-entrada-y-despedida)
13. [Menús: cómo editarlos y crear los tuyos](#13-menús)
14. [Minijuegos del chat](#14-minijuegos-del-chat)
15. [Alcance de los minijuegos](#15-alcance-de-los-minijuegos)
16. [Cosméticos: ahora en el plugin SourceCosmetics](#16-cosméticos-ahora-en-el-plugin-sourcecosmetics)
17. [Apodos, nombre en el tab y monedas](#17-apodos-nombre-en-el-tab-y-monedas)
18. [Idiomas y textos del plugin](#18-idiomas-y-textos-del-plugin)
19. [Sonidos](#19-sonidos)
20. [Discord](#20-discord)
21. [PlaceholderAPI (variables para otros plugins)](#21-placeholderapi)
22. [Lista de comandos](#22-lista-de-comandos)
23. [Lista de permisos](#23-lista-de-permisos)
24. [Recetas: "quiero hacer X"](#24-recetas-quiero-hacer-x)
25. [Solución de problemas](#25-solución-de-problemas)
    - [Autocomprobación y protección contra errores](#25b-autocomprobación-y-protección-contra-errores-poka-yoke)
26. [Seguridad y rendimiento](#26-seguridad-y-rendimiento)
27. [Límites conocidos (lo que NO hace)](#27-límites-conocidos)
28. [Glosario](#28-glosario)

---

## 1. ¿Qué es Source Chat y qué hace?

Un **plugin** es un programa que se añade a tu servidor de Minecraft para darle funciones nuevas. **Source Chat** se encarga de **todo lo que tiene que ver con el chat** y reemplaza a varios plugins a la vez:

| Función | En palabras simples |
|---|---|
| **Formato del chat** | Cómo se ve cada mensaje: colores, degradados, rangos, texto al pasar el ratón, clic para escribir por privado. |
| **Canales** | Varios "chats": global, local (solo gente cerca), staff, comercio… Cada uno con sus reglas. |
| **Mensajes privados** | `/msg`, `/r`, conversaciones automáticas, ignorar jugadores. |
| **Cosas interactivas** | Escribes `[item]` y todos ven el objeto que llevas en la mano; `@Steve` avisa a Steve; `:heart:` pone ❤. |
| **Moderación** | Silenciar, limpiar chat, modo lento, borrar mensajes con un botón, registro de acciones. |
| **Filtros antispam** | Bloquea publicidad, insultos, exploits, spam y clientes tramposos. Con puntos y castigos automáticos. |
| **Anuncios** | Mensajes que salen solos cada cierto tiempo (chat, título, barra de acción, bossbar). |
| **Bienvenidas** | Mensaje al entrar y salir, con la **cabeza (skin) del jugador, una imagen o un GIF** al lado. |
| **Minijuegos** | Juegos de respuesta en el chat, trivia, acertijos y partidas sociales de grupo. |
| **Cosméticos** | La tienda de prefijos, tags y colores es el plugin aparte **SourceCosmetics**; Source Chat lo muestra solo (y funciona igual sin él). |
| **Apodos** | Cambiar tu nombre con colores; también se ve en el tab. |
| **Discord** | Lo que se escribe en el juego aparece en Discord y al revés. |
| **Idiomas** | Español e inglés incluidos; cada jugador elige el suyo. |
| **Menús** | Todo se puede manejar con menús, y **todos los menús los puedes rediseñar** desde archivos. |

**No necesita otros plugins para el chat.** PlaceholderAPI (variables) y Vault (puente a la economía externa de tu servidor, por ejemplo SourceEconomy) son opcionales. SourceChat no mantiene una cartera ni crea una economía interna.

**Idea clave de diseño:** *todo* se configura con archivos de texto. Nunca hace falta tocar código. Si algo está mal escrito, el plugin **no se rompe**: avisa en la consola y usa el valor de fábrica.

---

## 2. Instalación paso a paso

**Requisitos**
- Servidor **Paper 1.21.11** (no funciona en Spigot "puro" ni en Bukkit).
- **Java 21**.
- Permisos para subir archivos a tu servidor (por FTP, el panel de tu hosting, etc.).

**Pasos**
1. Consigue el archivo `SourceChat-4.1.1.jar` (si compilas desde GitHub, lo encuentras en la sección *Releases* del repositorio).
2. Copia ese `.jar` dentro de la carpeta `plugins/` de tu servidor.
3. **Reinicia** el servidor (no uses `/reload`).
4. En la consola debe aparecer que Source Chat se activó. Se crea la carpeta `plugins/SourceChat/` con todos los archivos de configuración.
5. Entra al juego y escribe `/sourcechat`: se abre el menú principal.

**Actualizar a una versión nueva**
- Reemplaza el `.jar` y reinicia. Los archivos que ya existen **nunca se pisan**: tus cambios están a salvo.
- Los archivos nuevos que traiga la versión se crean solos.
- `config.yml` recibe las opciones nuevas automáticamente (por eso tiene `config-version`; **no lo cambies**).
- Los archivos existentes de `menus/`, `announcements/`, `chatgames/` y `chat-bots.yml` **no se sobrescriben** para proteger tus ajustes. Si quieres adoptar el nuevo diseño y el perfil de demostración, haz copia de seguridad de esos archivos y copia desde el JAR los nuevos recursos de fábrica que quieras usar. `config.yml` sí migra a schema 14 y añade `modules.chatbots: true` sin borrar tus opciones.
- Si actualizas desde la 3.0: los minijuegos ahora se configuran en `chatgames/games.yml` (manda sobre el bloque `games:` antiguo de `config.yml`) y los menús en `menus/*.yml` (manda sobre `menu.yml`). Si tenías valores personalizados, pásalos a los archivos nuevos.

**Compilar tú mismo (opcional, para quien use GitHub)**
- Sube la carpeta del proyecto a un repositorio de GitHub. El archivo `.github/workflows/build.yml` ("Build & Release") compila solo cada vez que subes cambios y publica el `.jar` en *Releases*.
- Para una versión con nombre fijo: crea una etiqueta (por ejemplo `v4.1.1`).
- En GitHub: *Settings → Actions → General → Workflow permissions → Read and write permissions*.

---

## 3. Tu primer día: lo que debes hacer

Una lista corta para dejar el servidor listo:

1. **Hazte operador** (o dale el permiso `sourcechat.admin` a tu cuenta). Sin eso no verás los comandos de administración.
2. Escribe `/sourcechat` y mira el menú. Escribe `/sourcechat admin` para el **panel de administración** (encender módulos, recargar…).
3. **Cambia el idioma por defecto** si hace falta: `config.yml` → `language: default: es` (o `en`).
4. **Pon el nombre y los enlaces de tu servidor**: en `config.yml` → `custom-placeholders` cambia el enlace de Discord y la IP. Y en `config.yml` → `motd.profiles.default` cambia el texto de bienvenida.
5. **Revisa los anuncios** de la carpeta `announcements/`: los grupos de demostración se ejecutan cada 120 s (`server.yml`), 150 s (`features.yml`) y 240 s (`events.yml`), con inicio escalonado. Son intervalos deliberadamente frecuentes para pruebas; ajústalos antes de abrir el servidor al público.
6. **Decide qué módulos quieres** (sección 7). Apaga los que no uses.
7. **Prueba las bienvenidas** sin entrar y salir: `/sourcechat motd preview`.
8. Cada vez que edites un archivo: guarda y escribe **`/sourcechat reload`**. No hace falta reiniciar.

---

## 4. Cómo se editan los archivos (YAML)

Toda la configuración está en archivos `.yml` (formato **YAML**). Se abren con cualquier editor de texto: Bloc de notas, Notepad++, VS Code o el editor de archivos de tu panel de hosting. **No uses Word.**

### Las 8 reglas de oro del YAML

1. **La sangría se hace con ESPACIOS, nunca con tabulador.** Cada nivel son 2 espacios más. Es el error número uno.
2. Una opción se escribe `nombre: valor`. **Después de los dos puntos va un espacio.**
3. Los textos que tienen símbolos raros (`:`, `#`, `[`, `{`, `<`, `&`…) van **entre comillas**: `"así"`.
4. Una línea que empieza con `#` es un **comentario**: el plugin la ignora. Úsalos para tus notas.
5. Verdadero/falso se escribe `true` o `false` (en minúscula, sin comillas).
6. Una lista se escribe con guiones, una línea por elemento, todas con la misma sangría:
   ```yaml
   whitelist:
     - youtube.com
     - github.com
   ```
   o en una sola línea: `whitelist: [youtube.com, github.com]`
7. **`yes`, `no`, `on`, `off` sin comillas se leen como verdadero/falso.** Si los usas como nombre, ponlos entre comillas: `"yes"`, `"no"`.
8. No borres los dos puntos ni cambies el nombre de las opciones: solo cambia los **valores** (lo que va después).

### Ejemplo comentado

```yaml
interval-seconds: 300      # ← número: cada cuántos segundos sale un juego
min-players: 2             # ← número
vote:                      # ← un "bloque": lo que va debajo (con 2 espacios más) pertenece a él
  enabled: true            # ← verdadero/falso
  seconds: 15
title: "<gold>Mi menú"     # ← texto entre comillas
```

### ¿Cómo sé si me equivoqué?

- Escribe `/sourcechat reload`. Si hay un error, **la consola** (o los logs del servidor) te dice **el archivo y la línea**.
- El plugin **no se rompe**: sigue funcionando con los valores de fábrica de ese archivo.
- Puedes comprobar tu archivo en una web validadora de YAML (busca "YAML validator").

### Volver a empezar

Si destrozas un archivo: **bórralo** y reinicia el servidor. Se crea otra vez con los valores de fábrica. (Los menús de `menus/` son la excepción: sin su archivo, ese menú usa su diseño de fábrica integrado.)

### Recargar sin reiniciar

`/sourcechat reload` vuelve a leer **todos** los archivos. Todo se aplica al instante. Lo único que pide reinicio es actualizar el `.jar` del plugin.

---

## 5. Cómo escribir textos con color (MiniMessage)

Todos los textos del plugin usan **MiniMessage**: etiquetas entre `<` y `>`.

| Quiero… | Escribo |
|---|---|
| Color | `<red>Hola</red>` · `<#8B5CF6>Hola</#8B5CF6>` (cualquier color hexadecimal) |
| Negrita / cursiva / subrayado | `<bold>…</bold>` · `<italic>…</italic>` · `<underline>…</underline>` |
| **Degradado** | `<gradient:#8B5CF6:#22D3EE>Texto</gradient>` |
| Arcoíris | `<rainbow>Texto</rainbow>` |
| Salto de línea | `<newline>` |
| Texto al pasar el ratón | `<hover:show_text:'<gray>Mensaje'>Texto</hover>` |
| Clic: ejecutar comando | `<click:run_command:'/spawn'>Texto</click>` |
| Clic: escribir en el chat sin enviar | `<click:suggest_command:'/msg Steve '>Texto</click>` |
| Clic: abrir enlace | `<click:open_url:'https://discord.gg/ejemplo'>Texto</click>` |
| Clic: copiar al portapapeles | `<click:copy_to_clipboard:'play.ejemplo.net'>Texto</click>` |

Colores con nombre: `black dark_blue dark_green dark_aqua dark_red dark_purple gold gray dark_gray blue green aqua red light_purple yellow white`.

**Consejos**
- Cierra lo que abras: `<red>Hola</red>`. (Si te olvidas, muchas veces funciona igual, pero cerrar es más seguro.)
- Un texto con comillas simples dentro (`'...'`) debe ir en un valor entre comillas dobles `"..."`.
- También se aceptan los códigos antiguos `&a`, `&l` y `&#RRGGBB` en el chat de los jugadores con permiso.
- Generador visual de degradados: busca "MiniMessage viewer" en internet.

**Variables.** Dentro de los textos puedes usar variables entre `<` `>` que el plugin reemplaza. Por ejemplo `<player>` (nombre de quien entra), `<online>` (jugadores conectados), `<displayname>` (nombre con apodo y colores), `<message>` (el mensaje), `<coins>`, `<wins>`… Cada archivo dice cuáles admite en sus comentarios.

**PlaceholderAPI.** Si lo tienes instalado, en la mayoría de textos también funcionan variables como `%player_name%` de cualquier otro plugin.

---

## 6. Mapa de carpetas: qué archivo cambia qué

Todo está en `plugins/SourceChat/`:

```
plugins/SourceChat/
├─ config.yml            Ajustes generales: módulos, chat, canales, formatos, emojis, placeholders propios, apodos, imágenes, Discord
├─ chat-bots.yml         Respuestas automáticas para preguntas frecuentes
├─ menu.yml              Ajustes globales de los menús (acciones de consola, cambios rápidos de textos)
├─ sounds.yml            Sonidos de cada evento
├─ lang/                 TEXTOS que ven los jugadores
│   ├─ es.yml            Español
│   └─ en.yml            Inglés  (copia uno para añadir otro idioma)
├─ menus/                UN ARCHIVO = UN MENÚ (aquí rediseñas todos los menús)
│   ├─ hub.yml  prefs.yml
│   └─ lang.yml  games.yml  admin.yml  info.yml
├─ channels/             UN ARCHIVO = UN CANAL (trade, help, admin de ejemplo)
├─ formats/              Formatos de chat por permiso o mundo (vip, nether de ejemplo)
├─ announcements/        UN ARCHIVO = UN GRUPO DE ANUNCIOS (server, features, events)
├─ images/               Imágenes y GIF del MOTD (logo.png, ejemplo.gif de muestra)
├─ chatgames/
│   ├─ games.yml         TODOS los ajustes de los minijuegos del chat
│   └─ words / trivia / riddles / shopping / phrases .yml   Palabras, preguntas, acertijos…
├─ filters/              Filtros: security, advertisement, offense, client, user, punishments
├─ logs/                 Registros (filters.log, actions.log)
└─ (profiles, infractions…)  Datos de jugadores. NO los edites con el servidor encendido.
```

**Regla fácil:**
- ¿Quieres cambiar **cómo se ve un menú**? → `menus/`
- ¿**Qué dice** un mensaje del plugin (errores, avisos, nombres de juegos)? → `lang/`
- ¿**Cuándo y cómo salen** los minijuegos? → `chatgames/games.yml`
- ¿**Cómo se ve el chat**? → `config.yml` (formatos) y `formats/`
- ¿**Qué pasa cuando alguien entra**? → `config.yml` → `joinquit:` y `motd:`

---

## 7. Módulos: encender y apagar partes del plugin

En `config.yml`, sección `modules:`. Cada módulo se puede apagar por completo; apagado **no gasta recursos**, y si uno falla se apaga solo sin romper el chat.

| Módulo | Qué controla |
|---|---|
| `namesync` | Apodos y nombre en el tab |
| `games` | Minijuegos del chat y juegos sociales de grupo |
| `announcements` | Anuncios automáticos |
| `discord` | Integración opcional con Discord; requiere webhook y/o token propios (apagado hasta configurarlos) |
| `tokens` | `[item]`, `[inv]`, `[ender]`, `[pos]` |
| `mentions` | `@jugador` |
| `joinquit` | Anuncios públicos de entrada, primera entrada y salida |
| `motd` | Bienvenida privada (MOTD), independiente de Join/Quit |
| `filters` | Antispam, publicidad, ofensas, clientes y reglas propias |
| `mail` | SourceMail: buzón offline, recibidos/enviados, adjuntos transaccionales y API pública |
| `chatbots` | Asistentes privados de preguntas frecuentes (`chat-bots.yml`) |

**Desde el juego:** `/sourcechat module <nombre> on|off|toggle` o el panel `/sourcechat admin`. El panel separa visualmente el estado de los módulos de las herramientas de moderación. Para modificar Regex, condiciones avanzadas, grupos de comandos y acciones de filtros, edita los archivos YAML correspondientes; el panel no pretende sustituir esos controles avanzados.

Ejemplo de configuración completa de módulos locales:
```yaml
modules:
  namesync: true
  games: true
  announcements: true
  discord: false # activar solo después de configurar webhook/bot real
  tokens: true
  mentions: true
  joinquit: true
  motd: true
  filters: true
  mail: true
  chatbots: true
```

Los menús de `menus/` se conservan al actualizar para no destruir personalizaciones. En una instalación existente, haz una copia de esa carpeta y compara/traslada los nuevos archivos de menú del JAR; no se sobrescriben automáticamente.

---

## 8. El chat: formatos, canales y mensajes privados

### 8.1 Formato del chat

Es cómo se ve cada mensaje: `Prefijo Nombre › mensaje`. Se configura en `config.yml` → `chat.formats` o en archivos de `formats/`.

**Variables del formato:** `<channel>` `<prefix>` `<tag>` `<player>` `<displayname>` `<world>` `<time>` `<message>`

- `<displayname>` es el nombre con apodo y colores; `<player>` es el nombre real.
- `<channel>` es la etiqueta del canal (ej. `[Local]`).
- `<prefix>` y `<tag>` son los cosméticos que el jugador lleva puestos (los publica SourceCosmetics; sin él quedan vacíos).

**Cómo se elige el formato:** se usa el de **mayor prioridad** que cumpla el **permiso** y el **mundo** del jugador.

**Crear un formato nuevo** (ej. para donadores): crea `formats/donador.yml`:
```yaml
permission: "sourcechat.format.vip"    # quien tenga este permiso lo usa ("" = todos)
priority: 20                           # el número más alto gana
worlds: []                             # [] = todos los mundos; o ["world_nether"]
format: "<channel><prefix><tag><gold>★</gold> <yellow><displayname></yellow> <dark_gray>›</dark_gray> <white><message>"
```
Guarda y `/sourcechat reload`. Ahora los jugadores con el permiso `sourcechat.format.vip` (dalo con tu plugin de permisos, por ejemplo LuckPerms) verán ese formato.

También funcionan `hover` (texto al pasar el ratón) y `click` (clic para escribir por privado) como en los ejemplos de fábrica.

### 8.2 Canales

Un canal es un "chat" separado. De fábrica:

| Canal | Quién lo ve | Cómo se usa |
|---|---|---|
| `global` | Todos | Chat normal |
| `local` | Solo jugadores a 100 bloques | Escribe `!hola` o `/channel local` |
| `staff` | Solo quien tenga `sourcechat.staffchat` | Escribe `#hola`, `/staffchat` o `/staffchat hola` |
| `trade` | Todos (con espera de 15 s) | `$vendo diamantes` o `/channel trade` |
| `help`, `admin` | Ejemplos en `channels/` | — |

- `/channel <id>` cambia tu canal. `/channel` sin nada te dice cuál es tu canal actual y cuáles hay.
- Con el **atajo** (el símbolo `!`, `#`, `$`…) escribes en ese canal solo ese mensaje sin cambiar de canal.

**Crear un canal nuevo:** crea `channels/ventas.yml` (el nombre del archivo es el id del canal):
```yaml
display: "<dark_gray>[<gold>Ventas</gold>]</dark_gray> "   # etiqueta que se ve en <channel>
shortcut: "$"                # atajo para escribir sin cambiar de canal
permission: ""               # permiso para ver y escribir ("" = cualquiera)
radius: -1                   # -1 = sin límite de distancia; 100 = solo a 100 bloques
world-only: false            # true = solo quienes están en el mismo mundo
worlds: []                   # [] = todos los mundos
cooldown: 15                 # segundos que debe esperar cada jugador entre mensajes de este canal
# format: ""                 # formato propio de este canal (opcional)
```
También puedes declarar canales dentro de `config.yml` → `channels.list`. Si el mismo id está en ambos sitios, gana el archivo de `channels/`.

`channels.default` es el canal donde empieza cada jugador.

### 8.3 Mensajes privados

| Comando | Qué hace |
|---|---|
| `/msg <jugador> <mensaje>` (alias `/m`, `/w`, `/tell`) | Mensaje privado |
| `/r <mensaje>` | Responde al último que te escribió |
| `/conv <jugador>` | **Conversación automática:** todo lo que escribas va por privado a esa persona. `/conv off` para salir |
| `/ignore <jugador>` | Dejas de ver sus mensajes (repite para quitarlo) |
| `/togglemsg` | Activa o desactiva recibir privados |
| `/helpop <mensaje>` | Pide ayuda al staff (espera configurable: `helpop.cooldown-seconds`) |

El staff con `sourcechat.spy` puede **espiar** canales restringidos y privados con `/chatspy`; `/chatspy commands` espía comandos (permiso `sourcechat.spy.commands`). Los comandos de autenticación y los comandos de mensajería privada (`/msg`, `/reply`, `/conv` y alias) se excluyen del registro de comandos por privacidad; los mensajes privados solo se ven mediante el SocialSpy explícito.

### 8.4 Otros ajustes de `config.yml → chat`

| Opción | Qué hace |
|---|---|
| `cooldown-ms` | Milisegundos mínimos entre mensajes de un jugador (1200 = 1,2 s) |
| `block-duplicates` | Bloquea repetir el mismo mensaje |
| `caps.min-letters` / `caps.percent` | Anti-mayúsculas: si un mensaje de 8+ letras tiene más del 70 % en mayúsculas, se baja a minúsculas |
| `anti-link` | Bloquea enlaces (con `whitelist` de dominios permitidos) |
| `anti-flood.max-repeat` | `holaaaaaaa` → `holaaaa` (0 = desactivado) |
| `blocked-words` | Palabras prohibidas (expresiones regulares) |
| `log-size` | Cuántos mensajes recientes se guardan para `/sourcechat chatlog` y el borrado |

> Los filtros avanzados (publicidad disfrazada, insultos con trucos, puntos de infracción) están en `filters/` (sección 10).

### 8.5 Chat por mundo (grupos de mundos)

Para que cada mundo (o grupo de mundos) tenga su propio chat, en `config.yml`:

```yaml
world-chat:
  enabled: true
  apply-to: [global]          # canales que se separan por mundo
  unlisted: own               # own = un mundo que no esté en ningún grupo habla solo consigo mismo · shared = todos juntos
  groups:
    survival: [world, world_nether, world_the_end]   # estos tres mundos se escuchan entre sí
    lobby: [lobby]
```

- Los canales que **no** estén en `apply-to` (por ejemplo `trade` o `staff`) siguen siendo globales.
- Quien tenga `sourcechat.worldchat.bypass` (staff) escribe a todos los mundos y lee todos.
- Los espías (`/chatspy`) siguen viendo lo que pasa en los demás grupos.
- También puedes limitar **un canal** a ciertos mundos con `worlds: [lobby]` y/o `world-only: true` en `channels/<canal>.yml`.
- **Chat local por distancia:** `radius: 100` en el canal; en el formato puedes escribir `<radius>` para mostrar el radio.
- **Canal inicial:** `channels.join-channel: global` hace que todos empiecen en ese canal al entrar.
- **Espía automático:** `spy.auto-enable: true` activa el espía de chat al staff al entrar (`spy.auto-enable-commands` para comandos).

---

## 9. Cosas interactivas del chat

### 9.1 Tokens: `[item]`, `[inv]`, `[ender]`, `[pos]`

Los jugadores escriben estas palabras en el chat y se transforman en algo clicable:

| Escribe | Muestra |
|---|---|
| `[item]` | El objeto que llevas en la mano (con su nombre, encantamientos…). Al pasar el ratón se ve; al hacer clic se abre una **vista de solo lectura** |
| `[inv]` | Tu inventario (vista de solo lectura) |
| `[ender]` | Tu cofre de Ender (solo lectura) |
| `[pos]` | Tus coordenadas; al hacer clic se **copian** |

Permisos: `sourcechat.token.item`, `.inv`, `.ender`, `.pos` (dados a todos de fábrica). Se apagan todos con `modules.tokens: false`. Quien ve la vista **no puede llevarse nada**: es una copia. Las copias se guardan `tokens.snapshot-minutes` minutos (10 de fábrica).

### 9.2 Menciones `@jugador`

Escribe `@Steve` y Steve recibe un aviso con sonido y barra de acción; el nombre sale resaltado. En `config.yml` → `mentions:` cambias el `color` y el `sound`. Cada jugador puede desactivarlo en su menú de preferencias.

**Funciona con jugadores no premium, con nombres raros y con apodos:**
- Se busca entre los jugadores que **reciben el mensaje**, por nombre (da igual mayúsculas/minúsculas), por apodo, o por el principio del nombre si es único (`@Ste` → Steve; se apaga con `mentions.partial: false`).
- Los jugadores de Bedrock (`.Nombre`) y los nombres con `.`, `-` o `*` también valen. Un punto al final de la frase (`@Steve.`) no se confunde con el nombre.
- `@everyone` (o `@all`, `@todos`; se cambian en `mentions.everyone-keywords`) avisa a todos, solo a quien tenga `sourcechat.mention.everyone`.
- Solo se avisa a quien realmente ve el mensaje (canal, mundo, ignorados).

### 9.3 Emojis

En `config.yml` → `emojis:`. Cada línea es `":nombre:": "símbolo"`. Escribir `:heart:` pone ❤. Añade los tuyos:
```yaml
emojis:
  ":corona:": "♛"
```
Permiso: `sourcechat.emoji` (dado a todos de fábrica).

### 9.4 Placeholders propios clicables

Palabras mágicas que se convierten en un texto con ayuda y clic. Ya vienen `[discord]`, `[ip]` y `[spawn]`. Crea otros en `config.yml` → `custom-placeholders`:
```yaml
custom-placeholders:
  tienda:
    trigger: "[tienda]"                          # lo que escribe el jugador
    text: "<gold><bold>[Tienda]</bold></gold>"   # cómo se ve
    hover: "<gray>Click para abrir la tienda"    # texto al pasar el ratón
    click:
      action: run_command                        # open_url | run_command | suggest_command | copy_to_clipboard
      value: "/shop"
```

### 9.5 Borrar mensajes

El staff con `sourcechat.delete` ve un botón **[✖]** al final de los mensajes que puede moderar; con un clic se borra para todos. Los mensajes de canales restringidos requieren además `sourcechat.delete.restricted`. También: `/sourcechat delmsg <id|jugador>`. Modo configurable en `chat.delete.mode` (`auto`, `resend`, `signature`; déjalo en `auto`).

---

## 10. Moderación y filtros

### 10.1 Comandos de moderación

| Comando | Qué hace |
|---|---|
| `/mute <jugador> [tiempo] [motivo]` | Silencia. Tiempo: `10m`, `1h30m`, `2d`, `perm`. Sigue silenciado aunque se reinicie el servidor |
| `/unmute <jugador>` | Quita el silencio |
| `/channelmute <jugador> <canal> [tiempo\|perm]` | Silencia solo en un canal |
| `/channelunmute <jugador> <canal>` | Lo quita |
| `/clearchat` (`/cc`) | Limpia el chat de todos |
| `/lockchat` | Bloquea o desbloquea el chat |
| `/slowmode <segundos\|off>` | Modo lento global |
| `/broadcast <mensaje>` (`/bc`) | Aviso a todo el servidor |
| `/chatspy` | Espiar canales y privados |
| `/sourcechat chatlog [jugador] [n]` | Últimos mensajes con su id; los canales restringidos requieren `sourcechat.logs.restricted` |
| `/sourcechat actions` | Registro de acciones de moderación (también en `logs/actions.log`) |

Permiso para todo esto: `sourcechat.mod`. Los permisos `sourcechat.bypass.*` permiten saltarse filtros, bloqueo, etc.

### 10.2 Filtros (carpeta `filters/`)

Cada archivo es un **módulo de filtro**. Se activa con `enabled: true`.

| Archivo | Qué detecta |
|---|---|
| `security.yml` | Exploits (Log4Shell/JNDI), caracteres invisibles o de control, etiquetas MiniMessage y placeholders escritos por jugadores, comandos prohibidos (`op`, `stop`, etc. para quien no tenga permiso) |
| `advertisement.yml` | IPs y dominios, incluso disfrazados: `play . ejemplo . com`, `ejemplo(dot)com`, "ejemplo punto com". Tiene lista blanca (`whitelist`) |
| `offense.yml` | Insultos, tolerando símbolos, letras repetidas y trucos tipo `1d10t4`. Lista de palabras editable (`words:`) |
| `client.yml` | Spam típico de clientes tramposos y bots |
| `user.yml` | Comportamiento: largo máximo, exceso de símbolos, mensajes muy parecidos, demasiados mensajes seguidos, spam de comandos |
| `punishments.yml` | Puntos de infracción y castigos escalonados |

#### Cobertura lingüística de insultos

`offense.yml` permite seleccionar paquetes con `languages: [es, en]`. Hay diccionarios independientes para español, inglés, francés, alemán, portugués y ruso en `filters/languages/`. Para activar otros idiomas, añádelos a esa lista; las palabras personalizadas siguen en `words:`. Los patrones respetan límites de palabra Unicode para evitar censurar términos legítimos que solo contienen una secuencia parecida.

#### AntiSpam configurable

El módulo `user.yml` combina límite por ventana temporal, similitud, longitud, exceso de símbolos y detección de ciclos alternados como `A-B-A-B` y `A-B-C-A-B-C`. Cada categoría admite un peso distinto en `points-by-rule:`; los límites se validan al cargar. El modo adaptativo reduce gradualmente los límites de chat y comandos según los puntos acumulados y los restaura a medida que esos puntos decaen. Los mensajes bloqueados tienen textos ES/EN propios.

#### Protección de Regex

Todas las reglas Regex personalizadas se validan al cargar con límites de longitud y patrones sospechosos. Durante cada evaluación comparten un límite de accesos a caracteres (`regex-budget`), con un coste base y otro proporcional a la longitud del mensaje. Si se agota, SourceChat bloquea el mensaje de forma segura. **No es un timeout de CPU ni una garantía matemática contra ReDoS**: Java `Pattern` no ofrece cancelación segura por tiempo; por eso no se debe presentar este contador como medición exacta de CPU. Evita regex personalizadas complejas y prueba cada regla con mensajes adversariales antes de habilitarla.

#### Bloqueo avanzado de comandos

Además de `blocklist` y `allowlist`, `security.yml` admite `command-groups` por permiso y prioridad. Los grupos heredan políticas, admiten nombres exactos y comodines de prefijo (`plugin.*`, `admin*`), pueden añadir excepciones, ocultar o volver a mostrar sugerencias TAB, personalizar el mensaje, sonido, título/subtítulo, puntos, alertas y comandos de consola. Los sonidos usan claves namespaced de Adventure, por ejemplo `minecraft:block.note_block.bass`. La herencia está limitada y los ciclos o padres inexistentes hacen que se use la política global segura. `hide-tab-commands` oculta sugerencias sin impedir ejecutar el comando.
La ocultación de TAB es una medida de presentación, no un control de acceso: el bloqueo de ejecución y los permisos deben proteger los comandos sensibles.

El filtro de publicidad combina los TLDs mantenidos en `filters/default-tlds.yml` con los valores de `filters/advertisement.yml`; usa `use-default-tlds: false` si quieres controlar la lista completamente.
La whitelist admite dominios completos o rutas concretas: por ejemplo `discord.com/invite/TU_CODIGO` permite tu invitación sin abrir todas las invitaciones de Discord. Los dominios de invitación no están permitidos por defecto en una instalación nueva.

#### SocialSpy con controles de privacidad

- `/chatspy`: canales y mensajes privados.
- `/chatspy commands`: comandos, respetando la lista de exclusión de autenticación y privacidad. `/msg`, `/reply`, `/conv` y alias no se registran como comandos; para auditar privados se requiere el SocialSpy explícito.
- `/chatspy content`: texto de carteles, libros y yunques. Requiere `content-spy.enabled: true` en `security.yml` y el permiso `sourcechat.spy.content`; está desactivado por defecto. `sourcechat.spy.content.bypass` excluye a un jugador del registro.

**Cómo funcionan los puntos:** cada vez que un filtro bloquea algo, el jugador suma puntos (`points:`). Los puntos **bajan solos** con el tiempo (`decay-per-minute`). Al llegar a ciertos totales se aplican castigos, en `punishments.yml`:

```yaml
thresholds:
  - points: 6
    actions: ["warn"]                 # aviso
  - points: 12
    actions: ["mute:2m", "warn"]      # silencio de 2 minutos
  - points: 25
    actions: ["mute:15m"]
  - points: 50
    actions: ["kick"]                 # expulsión
```
Acciones posibles: `warn`, `mute:<duración>`, `kick`, `command:<comando de consola con %player%>`.

**Reglas propias** (en `rules:` de cualquier filtro):
```yaml
rules:
  no-spoilers:
    regex: "\\bspoiler\\b"     # la palabra a buscar (expresión regular; si no sabes, escribe la palabra tal cual)
    action: replace            # block = bloquea · replace = censura con *** · warn = solo avisa
    replace: "***"
    points: 1
    priority: 20               # prioridad dentro del módulo: mayor número se evalúa primero (-10000..10000; empate conserva el orden YAML)
    alert: true                # avisa al staff
    # message: "<red>No hagas spoilers"
    # commands: ["kick %player% Spoilers"]
    # whitelist: ["spoiler alert"]
```
Por seguridad, las expresiones regulares demasiado largas o peligrosas se rechazan. Las prioridades solo ordenan reglas dentro de su módulo; el orden global de módulos permanece fijo (security → client → advertisement → offense → user) para que las protecciones críticas no puedan quedar relegadas por una regla personalizada.

**Comandos de filtros:** `/sourcechat filter toggle <módulo>` · `reload` · `log [jugador]` · `points <jugador>` · `clear <jugador>` · `test <texto>` (prueba un texto sin enviarlo). Los avisos al staff los ven quienes tengan `sourcechat.alerts`.

> Los filtros protegen el chat, los comandos, carteles, libros, yunque y autocompletado. No pueden interceptar mensajes que otros plugins envíen por su cuenta.

### 10.3 Registros (logs)

Los registros se escriben en `plugins/SourceChat/logs/` desde un hilo aparte. Por privacidad, los canales restringidos no se guardan en `chat-*.log` salvo que actives explícitamente `logs.chat-restricted: true`:

| Archivo | Qué guarda |
|---|---|
| `chat-AAAA-MM-DD.log` | Mensajes de canales públicos: hora, mundo, canal, jugador y mensaje. Los canales restringidos se excluyen por defecto (`logs.chat-restricted: false`) |
| `commands-AAAA-MM-DD.log` | Todos los comandos que ejecutan los jugadores |
| `signs-AAAA-MM-DD.log` | Texto de los carteles, con jugador y coordenadas |
| `filters.log` | Publicidad, insultos, spam, etc. detectados por los filtros (con la regla) |
| `actions.log` | Acciones de staff (mutes, borrados...) |

```yaml
logs:
  enabled: true
  chat: true
  commands: true
  signs: true
  keep-days: 30         # borra los registros diarios con más días (0 = nunca)
  max-file-mb: 20       # filters.log y actions.log pasan a .old.log al llegar a este tamaño
  excluded-commands: [login, l, log, logout, register, reg, unregister, auth, authme, nlogin, loginsecurity, librelogin, xauth, advancedlogin, fastlogin, loginplugin, password, changepassword, changepass, changepw, setpassword, setpw, resetpassword, resetpw, passwd, pass, pw, premium, cracked, 2fa, totp, otp, pin, captcha, verify, verification, recovery, recover, email, changeemail, setemail, verifyemail, emailverify, msg, m, w, tell, whisper, reply, r, conv, mail, correo, mailbox]
```

`excluded-commands` permite ampliar los comandos que nunca se guardan. SourceChat también excluye de forma permanente comandos conocidos de autenticación, cambio/recuperación de contraseña, MFA, verificación por correo y mensajería privada; esa protección no se puede desactivar desde YAML. Añade los comandos específicos de tu plugin de autenticación si utiliza otros nombres.

### 10.4 Anti-bot y recién llegados

```yaml
antibot:
  enabled: true
  min-distance: 1.0                 # bloques que debe moverse antes de poder hablar
  block-commands: true
  allowed-commands: [login, l, register, reg, 2fa]
newbie:
  enabled: true
  minutes: 10                       # tiempo jugado total antes de poder hablar
  block-chat: true
  blocked-commands: [msg, tell, w, m, r, reply, whisper]
```

- **Anti-bot:** nadie escribe ni usa comandos hasta moverse un poco tras entrar. Viene apagado: si usas plugin de login, añade sus comandos a `allowed-commands`.
- **Recién llegados:** durante los primeros minutos de juego no pueden hablar ni usar los comandos de la lista. Permiso para saltárselo: `sourcechat.bypass.newbie` / `sourcechat.bypass.antibot`.

### 10.5 Caracteres raros y gramática

En `config.yml` → `chat:`

```yaml
chat:
  anti-unicode:
    enabled: true
    action: remove      # remove = quita los caracteres raros · block = no deja enviar el mensaje
  grammar:
    capitalize: true    # "hola a todos" -> "Hola a todos"
    final-dot: false    # añade "." al final de mensajes largos
    min-length: 12
```

Quien tenga `sourcechat.bypass.filter` queda exento. La gramática solo cambia lo que se ve; no afecta a las respuestas de los minijuegos.

### 10.6 Colores en carteles

Con el permiso `sourcechat.sign.color`, al escribir un cartel `&a`, `&#ff8800` o `<gradient:red:blue>` se convierten en color (apágalo con `signs.colors: false`). Los filtros revisan el cartel antes.

---

## 11. Anuncios automáticos

Cada archivo de `announcements/` es un **grupo** de anuncios que salen en rotación. Vienen tres de ejemplo: `server.yml`, `features.yml`, `events.yml`.

```yaml
group:
  enabled: true
  interval: 120          # segundos entre anuncios de este grupo
  start-delay: 20        # segundos de espera tras arrancar el servidor
  random: false          # false = en orden · true = aleatorio
  min-players: 1         # jugadores mínimos para que salgan
  category: info         # los jugadores pueden silenciar la categoría: /sourcechat notify info
  permission: ""         # "" = todos · "!permiso" = solo quien NO lo tiene
  worlds: []             # [] = todos los mundos

messages:
  bienvenida:                       # nombre del anuncio (el que quieras)
    priority: 10                    # más alto = sale antes / más a menudo
    chat:                           # líneas en el chat
      - "<gradient:#8B5CF6:#22D3EE><bold>¿Nuevo aquí?</bold></gradient> <gray>Escribe /sourcechat"
    title: "..."                    # (opcionales) título, actionbar, bossbar, sound, commands
    actionbar: "<aqua>Hay <online> jugadores"
    sound: "block.note_block.harp 0.6 1.2"
```
Cada anuncio puede combinar **chat, title, actionbar, bossbar, sound y commands**. Para crear otro grupo, **copia un archivo** de la carpeta y cámbiale el nombre.

**Comandos:** `/announce list` · `now <id>` · `send <tipo> <texto>` · `add <id> <tipo> <texto>` · `remove <id>` · `toggle <id>` · `interval <seg>` · `random on|off` · `on|off` · `reload`. Tipos: `chat`, `actionbar`, `title`, `bossbar`; para varias líneas sepáralas con `||`. Permiso: `sourcechat.announce`.

Cada jugador puede silenciar una categoría con `/sourcechat notify <categoría>` (por ejemplo para no ver consejos).

---

## 12. Entrada/salida pública y MOTD privado

SourceChat separa estas funciones para que no se mezclen:

- **Join/Quit:** anuncios públicos que ven los jugadores cuando alguien entra, entra por primera vez o sale.
- **MOTD:** bienvenida privada que recibe únicamente el jugador que acaba de entrar. Incluye mensajes, título, actionbar, bossbar, sonido, toast, comandos e imagen.

**Todo se configura en un solo lugar:** `plugins/SourceChat/config.yml`. Ya no necesitas editar archivos `motd/*.yml`.

### 12.1 Anuncios públicos Join/Quit

Se controlan con `modules.joinquit` y el bloque `joinquit:`.

```yaml
modules:
  joinquit: true

joinquit:
  log-to-console: true
  profiles:
    default:
      priority: 0
      permission: ""
      join:
        messages:
          - "<green><displayname> entró al servidor"
        first-messages:
          - "<gold><displayname> se une por primera vez. ¡Bienvenido!"
        players: {}
      quit:
        messages:
          - "<red><displayname> salió del servidor"
        players: {}
    vip:
      priority: 50
      permission: "sourcechat.joinquit.vip"
      join:
        messages:
          - "<gold>★ <displayname> ha llegado"
        first-messages: []
        players: {}
      quit:
        messages:
          - "<gold>★ <displayname> se despide"
        players: {}
    staff:
      priority: 100
      permission: "sourcechat.joinquit.staff"
      join:
        messages:
          - "<red>[STAFF] <displayname> está en línea"
        first-messages: []
        players: {}
      quit:
        messages:
          - "<red>[STAFF] <displayname> salió"
        players: {}
```

- Gana el perfil con mayor `priority` cuyo `permission` tenga el jugador.
- `joinquit.profiles.<perfil>.join.messages` y `joinquit.profiles.<perfil>.quit.messages` admiten varias alternativas; se elige una al azar.
- `joinquit.profiles.<perfil>.join.first-messages` se usa solo la primera vez que entra. Déjalo en una línea corta porque es público.
- `join.players` y `quit.players` permiten definir un mensaje para un nombre exacto.
- Variables: `<player>`, `<displayname>`, `<online>`.
- `log-to-console: false` evita repetir estos anuncios en la consola.

### 12.2 MOTD: bienvenida privada

Se controla por separado con `modules.motd`. El bloque `motd.profiles` usa los mismos IDs y prioridades, pero sus opciones son exclusivamente para la bienvenida privada.

```yaml
modules:
  motd: true

motd:
  delay-ticks: 10
  profiles:
    default:
      priority: 0
      permission: ""
      messages:
        - "<gradient:#8B5CF6:#22D3EE>━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━</gradient>"
        - "<white>¡Bienvenido, <player>!"
        - "<gray>Abre el menú con <aqua>/sourcechat</aqua>"
      title:
        title: "<gradient:#8B5CF6:#22D3EE><bold>¡BIENVENIDO!</bold></gradient>"
        subtitle: "<gray>Hola, <white><player>"
        fade-in: 10
        stay: 50
        fade-out: 20
      actionbar: "<aqua>Hay <online> jugadores en línea"
      bossbar:
        text: "<gold>¡Disfruta tu estancia!"
        color: PURPLE
        overlay: PROGRESS
        seconds: 6
      sound: "entity.player.levelup 0.5 1.8"
      commands: []
      image:
        enabled: true
        source: player
        hat: true
        width: 8
        height: 8
        position: left
        gap: 2
        text:
          - ""
          - "<gradient:#8B5CF6:#22D3EE><bold>¡BIENVENIDO!</bold></gradient>"
          - "<gray>Hola, <player>"
          - ""
    vip:
      priority: 50
      permission: "sourcechat.motd.vip"
      messages:
        - "<gold>Gracias por apoyar el servidor, <player>."
      title:
        title: "<gold><bold>★ VIP ★</bold>"
        subtitle: "<yellow>¡Qué bueno verte!"
      actionbar: "<gold>Tu rango VIP está activo"
      sound: "ui.toast.challenge_complete 0.7 1.0"
      toast:
        icon: GOLDEN_APPLE
        frame: challenge
        title: "<gold>★ Bienvenido VIP"
        description: "<yellow><player>"
      image:
        enabled: false
    staff:
      priority: 100
      permission: "sourcechat.motd.staff"
      messages:
        - "<red>Panel de staff: <white>/sourcechat admin"
      actionbar: "<red>Modo staff"
      sound: "block.note_block.chime 0.8 1.3"
      image:
        enabled: false
```

Opciones de cada perfil MOTD:

| Opción | Función |
|---|---|
| `messages` | Mensajes privados de bienvenida |
| `title` | Título, subtítulo y tiempos en ticks |
| `actionbar` | Texto sobre la barra de objetos; admite animaciones `{phase}` |
| `bossbar` | Barra temporal con color, overlay y duración |
| `sound` | Sonido privado para quien entra |
| `toast` | Notificación tipo logro |
| `commands` | Comandos de consola; `%player%` se sustituye por el jugador. `[book] ayuda` abre un libro de `commands/` |
| `image` | Cabeza/skin, logo local o imagen URL dibujada en el chat |

**Imágenes:**
- `source: player`: cara de la skin.
- `source: file` + `value: "logo.png"`: archivo dentro de `plugins/SourceChat/images/`.
- `source: url` + `value: "https://…"`: imagen de internet si `images.allow-urls: true`.
- `width` (2-48), `height` (0-40; 0 = automático), `position`, `gap`, `character`, `transparent-color`, `frame` y `text-offset` controlan el dibujo.
- La imagen MOTD siempre es privada. No hay opción para anunciarla a todo el servidor.
- Los límites globales de descarga y caché están en `config.yml` → `images:`. La descarga se realiza en segundo plano y tiene límite de tiempo y tamaño.

### 12.3 Perfiles, permisos y prueba

- Join/Quit VIP: `sourcechat.joinquit.vip`; Join/Quit staff: `sourcechat.joinquit.staff`.
- MOTD VIP: `sourcechat.motd.vip`; MOTD staff: `sourcechat.motd.staff`.
- Los permisos antiguos `sourcechat.welcome.vip/staff` y los permisos `sourcechat.motd.vip/staff` asignados antes de esta separación siguen reconocidos para los anuncios Join/Quit.
- Para crear un perfil personalizado, copia un bloque dentro de `joinquit.profiles` o `motd.profiles`, cambia el ID, el permiso y la prioridad.
- Los dos módulos se pueden activar/desactivar de forma independiente.
- `/sourcechat motd list` lista los perfiles MOTD.
- `/sourcechat motd preview [perfil]` muestra la bienvenida solo a quien ejecuta el comando. No ejecuta los comandos configurados.
- Guarda `config.yml` y ejecuta `/sourcechat reload`.

**Migración:** al actualizar desde versiones que usaban `motd/*.yml`, SourceChat copia automáticamente los perfiles a `config.yml`. Las carpetas antiguas se conservan como respaldo y ya no se leen. Haz una copia de seguridad antes de actualizar.

**Importante:** este MOTD es la bienvenida después de entrar. No modifica el nombre ni la descripción del servidor en el listado multijugador; eso se configura en `server.properties`.

### 12.5 Mensajes de muerte editables (`deaths.yml`)

Cada causa de muerte tiene uno o varios textos (se elige uno al azar): `player` (lo mata otro jugador), `mob` (una criatura), `fall`, `drowning`, `fire`, `lava`, `void`, `explosion`, `starvation`, `suffocation`, `lightning`, `poison`, `wither`, `contact`, `freeze`, `suicide` y `default`. Variables: `<player> <displayname> <killer> <weapon> <world> <x> <y> <z>`.

- `enabled: false` deja los mensajes de Minecraft; `hide-messages: true` oculta todos; `disabled-worlds: [mundo]` excluye mundos.
- Si una causa no está en la lista se usa `default`.

### 12.6 MOTD de la lista multijugador

SourceChat ya no modifica el mensaje que aparece antes de entrar al servidor. El texto del listado multijugador se configura fuera de este plugin, en `server.properties` mediante la propiedad `motd`. SourceChat se ocupa únicamente del MOTD de entrada descrito en esta sección.

### 12.7 Comandos propios: `/discord`, `/ayuda` con libro, `/web`... sin programar

La carpeta `commands/` crea comandos nuevos. Vienen de ejemplo `discord.yml` (`/discord` y `/web`), `ayuda.yml` (`/ayuda`, abre un **libro**) e `info.yml` (`/info`). Si otro plugin ya registra uno de esos nombres, SourceChat respeta al propietario existente y el comando propio queda disponible con namespace, por ejemplo `/sourcechat:ayuda` o `/sourcechat:info`. No reemplaces comandos de WorldEdit, Essentials u otros plugins.

```yaml
commands:
  discord:
    aliases: [dc]
    permission: ""         # vacío = todos
    cooldown: 3            # segundos de espera por jugador
    sound: "entity.experience_orb.pickup 1 1.4"
    message:
      - "<gradient:#5865F2:#8B5CF6><bold>✦ NUESTRO DISCORD ✦</bold></gradient>"
      - "<click:open_url:'https://discord.gg/tuserver'><aqua><u>discord.gg/tuserver</u></aqua></click>"
    actionbar: "<aqua>discord.gg/tuserver"
    title: { title: "<bold>Discord", subtitle: "<gray>Mira el chat", fade-in: 5, stay: 40, fade-out: 10 }
    book:                  # opcional: abre un libro
      title: "Guía"
      author: "Server"
      pages:
        - |
          <dark_purple><bold>Guía</bold>
          <click:run_command:'/discord'><dark_aqua><u>/discord</u></dark_aqua></click>
    run: ["[player] spawn"]   # opcional: comandos al usarlo
```

| Opción | Para qué sirve |
|---|---|
| `aliases` | Otros nombres del comando |
| `permission` | Permiso para usarlo (vacío = todos) |
| `cooldown` | Espera entre usos (permiso `sourcechat.bypass.cooldown` la salta) |
| `message` | Una línea o lista en el chat (solo la ve quien lo usa) |
| `actionbar` / `title` / `sound` | Texto sobre la barra, título en pantalla y sonido |
| `book` | Libro con `title`, `author` y `pages` (hasta 50 páginas) |
| `run` | `[player] comando` lo ejecuta el jugador; `[console] comando` solo si activas `custom-commands.allow-console-actions` |
| `override` | `true` reemplaza un comando que ya exista (si no, se registra como `/sourcechat:nombre`) |
| `enabled` | `false` lo apaga sin borrarlo |

- Variables: `<player> <displayname> <online> <max> <world> <args>`. Admiten colores, degradados, `<click:...>` y `<hover:...>`.
- `/sourcechat reload` recarga los cambios. Un comando **nuevo** funciona al instante, pero aparece en el autocompletado del cliente tras reiniciar o al reentrar.
- Para apagar todo el sistema: `custom-commands.enabled: false` en `config.yml`.

**Libros: dónde más se pueden abrir**

| Dónde | Cómo |
|---|---|
| Al escribir el comando | `/ayuda` (el comando tiene `book:`) |
| Al entrar al servidor | en `config.yml` → `motd.profiles.default.commands: ["[book] ayuda"]` |
| Desde un botón de un menú | acción `[book] ayuda` en `menus/*.yml` |
| El staff a otro jugador | `/sourcechat book ayuda NombreJugador` |

**Reglas de los libros:** hasta 50 páginas; el cliente muestra unas 14 líneas y ~250 letras por página (si te pasas, `/sourcechat check` te avisa de qué página). Dentro de un libro funcionan colores, degradados, `<click:run_command:'/cmd'>`, `<click:open_url:'...'>` y `<hover:...>`. Usa un bloque `|` de YAML para escribir cada página con saltos de línea reales. Minecraft no deja abrir un libro en una página concreta.

**A prueba de errores en los comandos propios:**
- Si guardas un archivo con un error de YAML, **tus comandos no desaparecen**: se mantiene la última versión que funcionaba y se te avisa.
- Una opción mal escrita (`mesage`) se detecta y te sugiere la correcta (¿quisiste decir `message`?).
- Comandos críticos (`stop`, `op`, `ban`, `reload`, `sourcechat`...) **no se pueden reemplazar** con `override`.
- Los sonidos con nombre inválido, comandos que no hacen nada, nombres repetidos y los `run` de más de 10 acciones se avisan o se limitan.
- Un comando no puede llamarse a sí mismo en bucle.

### 12.8 Reglas, ping y listas

| Comando | Qué hace | Archivo |
|---|---|---|
| `/rules [página]` | Reglas con páginas y botones « » | `rules.yml` (`pages:`, una lista por página) |
| `/ping [jugador]` | Tu ping (verde/amarillo/rojo) | — |
| `/players` | Jugadores en línea (sin los que estén en vanish) | — |
| `/staff` | Staff en línea; quién cuenta como staff: `lists.staff-permission` | `config.yml` |

---

## 13. Menús

### 13.1 Idea general

**Cada menú del plugin es un archivo de la carpeta `menus/`.** Los editas, guardas y haces `/sourcechat reload`. Si cometes un error, la consola te avisa y el menú usa su diseño de fábrica. Si borras el archivo de un menú, ese menú usa su diseño de fábrica.

Menús incluidos:

| Archivo | Menú |
|---|---|
| `hub.yml` | Menú principal (`/sourcechat`) |
| `prefs.yml` | Preferencias del jugador (menciones, sonidos, privados…) |
| `lang.yml` | Selector de idioma con banderas |
| `games.yml` | Games Hub (minijuegos) |
| `admin.yml` | Panel de administración |
| `info.yml` | Información (abre con `/sourcechat menu info`; no reclama `/info`) |

Ver lista cargada: `/sourcechat menus`. Abrir uno: `/sourcechat menu <nombre>`.

### 13.2 Qué puedes cambiar de un menú

**Ajustes del menú (arriba del archivo):**

| Opción | Qué hace |
|---|---|
| `title` | Título. MiniMessage o `lang:clave` para un texto traducible |
| `type` | **Forma del inventario** (ver tabla abajo) |
| `rows` | Filas, de 1 a 6 (solo para `type: CHEST`) |
| `background` | Material que rellena los huecos vacíos (ej. `GRAY_STAINED_GLASS_PANE`; `""` = sin relleno) |
| `border` | Material del marco exterior (cofres de 3+ filas) |
| `open-sound` | Sonido al abrir: `"entity.experience_orb.pickup 1 1.2"` (sonido, volumen, tono) |
| `permission` | Permiso para abrir el menú (vacío = todos) |
| `open-command` | Comandos que abren este menú, sin barra: `[tienda, vip]`. Solo funcionan si ese comando **no existe ya** en el servidor (para no tapar otros plugins; por ejemplo `/shop` ya lo usa Source Chat) |

**Tipos de inventario (`type`):**

| Tipo | Forma | Huecos |
|---|---|---|
| `CHEST` (de fábrica) | Cofre | 9 × `rows` (9 a 54) |
| `HOPPER` | Tolva | 5 (slots 0-4) |
| `DROPPER` / `DISPENSER` | Lanzador / dispensador | 9 (3×3) |
| `WORKBENCH` | Mesa de crafteo | 10 |
| `ANVIL`, `FURNACE`, `BARREL`, `SHULKER_BOX`, `ENDER_CHEST`, `ENCHANTING`, `GRINDSTONE`, `LOOM`, `STONECUTTER`… | Otros | Tamaño fijo del tipo |

También valen nombres en español: `COFRE`, `TOLVA`, `DISPENSADOR`, `LANZADOR`, `HORNO`, `YUNQUE`. Si el tipo no existe o no sirve, se usa `CHEST` y la consola avisa.
Estos tipos **solo sirven como pantalla de botones**: una mesa de crafteo no craftea, un yunque no repara; los ítems no se pueden sacar.

**Cada botón (dentro de `items:`)** — el nombre del bloque es el **id** del botón:

| Opción | Qué hace |
|---|---|
| `slot` / `slots` | **Posición.** Se cuenta desde 0 arriba a la izquierda. Varias: `slots: [10, 12, "14-16"]` |
| `material` | Ítem (`DIAMOND`, `PLAYER_HEAD`…). Lista: minecraft.wiki/w/Java_Edition_data_values |
| `amount` | Cantidad (1-64) |
| `name` / `lore` | Nombre y descripción (MiniMessage). `lang:clave` para texto traducible |
| `glow` | `true` = brillo de encantamiento |
| `model-data` | Número de CustomModelData (resource packs) |
| `head` | `self` = tu cabeza · o textura base64 de una cabeza personalizada |
| `enabled` | `false` = el botón no aparece (sin borrarlo) |
| `view-permission` | Quien no tenga este permiso **no ve** el botón |
| `click-permission` | Permiso para **pulsarlo** (se vuelve a comprobar al hacer clic) |
| `conditions` | Lista de condiciones (abajo) |
| `sound` | Sonido al pulsar |
| `actions` / `left-actions` / `right-actions` | Qué ocurre al pulsar |

**Posiciones en un cofre** (para saber qué número poner en `slot`):
```
fila 1:   0  1  2  3  4  5  6  7  8
fila 2:   9 10 11 12 13 14 15 16 17
fila 3:  18 19 20 21 22 23 24 25 26
fila 4:  27 28 29 30 31 32 33 34 35
fila 5:  36 37 38 39 40 41 42 43 44
fila 6:  45 46 47 48 49 50 51 52 53
```
Un menú de 3 filas llega hasta el 26; de 6 filas, hasta el 53. Si pones un slot que no cabe, la consola te avisa.

**Condiciones (`conditions`):** `"permission:x"`, `"!permission:x"`, `"module:games"`, `"world:nombre"`, `"!world:nombre"`, `"pref:sounds"`, `"coins:100"`, `"wins:10"`.

**Acciones** (solo existen estas; no se puede ejecutar nada raro):

| Acción | Qué hace |
|---|---|
| `[close]` | Cierra el menú |
| `[menu] nombre` | Abre otro menú |
| `[message] texto` | Envía un mensaje al jugador |
| `[actionbar] texto` | Texto en la barra de acción |
| `[sound] sonido volumen tono` | Reproduce un sonido |
| `[command] comando` | El **jugador** ejecuta un comando (sin barra) |
| `[console] comando` | La **consola** ejecuta un comando. **Desactivado de fábrica**: requiere `allow-console-actions: true` en `menu.yml`. Usa `%player%` para el jugador |
| `[nick]`, `[nickreset]` | Cambiar o quitar apodo |
| `[help]`, `[refresh]` | Ayuda / refrescar |
| `[toggle] mentions\|sounds\|messages\|chat` | Alterna una preferencia |
| `[lang] es\|en` | Cambia el idioma |

Variables en los textos de menús: `<player>` `<coins>` `<wins>` `<points>` `<streak>` `<online>` `<language>`.

### 13.3 Botones de fábrica vs. botones tuyos

- Los botones que **ya vienen** en un archivo (por ejemplo `shop` en `hub.yml`) ya saben qué hacer. Para ellos solo cambia `slot`, `material`, `name`, `lore` o `enabled`.
- Si añades un botón con un **id nuevo**, es un botón tuyo y necesita `actions` para hacer algo.

### 13.4 Ejemplo: mover y cambiar un botón

En `menus/hub.yml`, para mover la tienda al slot 22 y darle otro aspecto:
```yaml
items:
  shop:
    slot: 22
    material: DIAMOND
    name: "<gold><bold>Tienda VIP"
    lore:
      - "<gray>Compra prefijos y colores"
```

### 13.5 Ejemplo: crear un menú nuevo desde cero

Crea `menus/vip.yml`:
```yaml
title: "<gradient:#F59E0B:#F43F5E><bold>Zona VIP</bold></gradient>"
type: HOPPER                     # tolva: 5 huecos (slots 0 a 4)
open-command: [vip]              # ahora /vip abre este menú
background: GRAY_STAINED_GLASS_PANE
open-sound: "block.ender_chest.open 0.5 1.4"
items:
  kit:
    slot: 1
    material: DIAMOND
    name: "<aqua>Kit VIP"
    lore: ["<gray>Solo para VIP"]
    click-permission: "servidor.vip"
    actions:
      - "[command] kit vip"
      - "[sound] entity.player.levelup 1 1.2"
      - "[close]"
  tienda:
    slot: 3
    material: GOLD_INGOT
    name: "<gold>Ir a la tienda"
    actions: ["[menu] shop"]
```
`/sourcechat reload` y abre con `/vip` (si ningún otro plugin usa ese comando) o con `/sourcechat menu vip`.

### 13.6 Notas importantes

- **`menus/` gana sobre `menu.yml`.** `menu.yml` es el formato antiguo (3.0) y sigue funcionando; si defines el mismo menú en ambos sitios, vale el de `menus/`.
- `menu.yml` también tiene `overrides:` para cambiar textos y materiales de los menús integrados por clave (`menu-*` de `lang/`), útil para retoques rápidos.
- Los botones **ocultos no son seguridad**: por eso `click-permission` se vuelve a comprobar al pulsar. Para cosas sensibles ponlo siempre.
- Los clics en menús **nunca dejan sacar ítems**.

---

## 14. Minijuegos del chat

### Frecuencia y recompensas automáticas

- De fábrica, aparece un minijuego de chat cada **5 minutos** (`chatgames/games.yml` → `interval-seconds: 300`), también con un solo jugador en el perfil de demostración.
- La votación dura 15 segundos. Puedes apagarla en `vote.enabled`.
- Las recompensas monetarias se entregan mediante `rewards.payout-command`, ejecutado desde consola. Por defecto usa Source-Economy: `eco give %player% %amount% coins` (usa el id de moneda `coins` de fábrica).
- Para otra economía, cambia ese comando. Placeholders disponibles: `%player%`, `%amount%` y `%reason%`. SourceChat no necesita Vault para pagar los premios.
- Los comandos extra de victoria (`rewards.commands`, por juego, dificultad y hitos) admiten también `%amount%`, `%game%`, `%difficulty%`, `%wins%` y `%points%`.


### 14.1 Cómo funcionan

Cada cierto tiempo (`interval-seconds`, 300 s de fábrica) y si hay jugadores suficientes (`min-players`), el plugin lanza un juego en el chat. **Quien responda primero gana monedas.** Los ganadores acumulan **victorias, puntos y rachas**.

De fábrica, antes de lanzar uno se hace una **votación** de 15 segundos con 3 opciones (`/chatgame vote 1-3`).

**Todo se configura en `chatgames/games.yml`.** Está comentado paso a paso. Después de editar: `/sourcechat reload`.

### 14.2 Los 19 juegos

| Id | Cómo se juega |
|---|---|
| `math` | Resolver una operación: `12 + 7 = ?` |
| `unscramble` | Ordenar letras: `ecreepr` → creeper |
| `type` | Escribir primero un código al azar |
| `trivia` | Preguntas de `trivia.yml` |
| `reverse` | Escribir la palabra al revés |
| `missing` | Adivinar la letra que falta: `cre_per` |
| `item` | Ordenar las letras del nombre de un ítem de Minecraft |
| `roman` | Convertir un número romano |
| `binary` | Convertir binario a decimal |
| `vowels` | Contar las vocales de una palabra |
| `guess` | Adivinar un número (con pistas "más alto / más bajo") |
| `sort` | Ordenar números de menor a mayor |
| `algebra` | Resolver una ecuación: `3x + 5 = 20` |
| `reaction` | Escribir una frase exacta lo más rápido posible (`phrases.yml`) |
| `clue` | Acertijos de `riddles.yml` |
| `shopping` | Memorizar una lista de objetos y responder por uno |
| `click` | Gana quien pulse primero un botón en el chat |
| `hover` | La respuesta está escondida al pasar el ratón por `[?]` |
| `action` | Retos: romper, colocar, matar o agacharse N veces |

Además hay **fiestas de chat** para el staff: `/chatgame party hotpotato` (patata caliente) y `/chatgame party chairs` (sillas musicales).

### 14.3 Ajustes generales (`games.yml`)

```yaml
interval-seconds: 300        # cada cuánto sale un juego solo (mínimo 30)
min-players: 1               # jugadores en línea necesarios (perfil de demostración)
answer-seconds: 30           # tiempo de respuesta general
default-difficulty: normal   # easy | normal | hard
hub-cooldown-seconds: 120    # espera entre partidas lanzadas desde el menú

vote:
  enabled: true              # true = se vota entre 3 juegos antes de lanzar
  seconds: 15

difficulties:                # lo que vale cada dificultad
  easy:   { reward-multiplier: 1.0, answer-seconds: 40 }
  normal: { reward-multiplier: 1.5, answer-seconds: 30 }
  hard:   { reward-multiplier: 2.5, answer-seconds: 20 }
```

### 14.4 Recompensas

```yaml
rewards:
  coins: 25                  # monedas base por victoria (0 = no dar monedas)
  commands: []               # comandos de consola al ganar; %player% = el ganador. Ej: "give %player% diamond 1"
  by-difficulty:             # comandos extra según la dificultad
    easy:   { commands: [] }
    normal: { commands: [] }
    hard:   { commands: ["give %player% emerald 2"] }
  milestones:                # comandos al llegar a N victorias en total
    10: ["give %player% emerald 5"]
    50: []
```
**Fórmula:** monedas finales = `coins` × multiplicador de dificultad × bonus de racha × booster × `reward-multiplier` del juego.

- Las recompensas de ChatGames, PartyGames y desafíos se entregan mediante `rewards.payout-command` (puedes conectarlas a SourceEconomy). Los comandos `/pay`, `/coins` y la administración de saldos son solo un puente Vault; si no hay proveedor Vault, fallan de forma segura. SourceChat no guarda saldos propios.
- **Racha:** ganar varios juegos seguidos aumenta la recompensa (`streak.bonus-per-win`: +10 % por victoria seguida; tope `max-bonus`; si pasan `window-minutes` sin ganar, vuelve a 1).
- **Desafíos diarios y semanales:** se consultan desde Games Hub → Desafíos. La GUI muestra progreso, barra visual, monedas, puntos, estado y cuenta atrás del reinicio. Al completar el objetivo se cobra automáticamente; si el comando de economía no se acepta, el jugador puede reintentar desde el menú. El diario se reinicia cada día y el semanal cada lunes (zona horaria del servidor). Valores de fábrica: 3 victorias → 100 monedas + 5 puntos al día; 15 victorias → 600 monedas + 25 puntos por semana. Se configuran en `chatgames/games.yml` → `challenges`.
- **Booster:** `/chatgame booster <jugador|all> <multiplicador 1-10> <duración>` (ej. `2 1h`).

### 14.5 Configurar cada juego (`kinds:`)

Opciones que sirven para **cualquier juego**:

| Opción | Qué hace |
|---|---|
| `enabled` | `true` / `false`: enciende o apaga el juego |
| `weight` | Probabilidad relativa. Un juego con `20` sale el doble que uno con `10`. `0` = nunca solo (el staff aún puede lanzarlo a mano) |
| `answer-seconds` | Tiempo propio de este juego |
| `coins` | Monedas base propias de este juego |
| `reward-multiplier` | Multiplica la recompensa de este juego (2.0 = el doble) |
| `commands` | Comandos de consola extra solo para este juego |

**Por dificultad:** casi todos los números se pueden poner distintos en `easy`, `normal` y `hard`. Lo que no pongas usa el valor general del juego, y si tampoco está, el de fábrica:

```yaml
kinds:
  math:
    enabled: true
    weight: 25                          # sale más a menudo
    easy:   { operations: [add, sub] }
    hard:   { a-max: 200, b-max: 30, operations: [add, sub, mul] }
  type:
    length: 8                           # largo del código (3-20)
  guess:
    max: 100                            # número máximo (5-999)
  action:
    actions: [break, place, sneak]      # quita "kill" si no hay mobs
    break: 15                           # cuántos bloques romper (1-500)
  shopping:
    items: 6                            # cuántos objetos se muestran (2-12)
    memorize-seconds: 7
```
Opciones propias de cada juego: `math` (`operations`, `a-min/a-max`, `b-min/b-max`), `type` (`length`), `roman` (`max`), `binary` (`max`), `guess` (`max`), `sort` (`count`), `algebra` (`x-max`, `a-max`, `b-max`, `subtraction`), `shopping` (`items`, `memorize-seconds`), `action` (`actions`, `break`, `place`, `kill`, `sneak`). Los demás solo usan las opciones generales. El archivo trae todas comentadas.

### 14.6 Fiestas de chat

```yaml
party:
  min-players: 3       # jugadores necesarios
  join-seconds: 25     # tiempo para apuntarse
  pass-seconds: 6      # patata caliente: segundos entre cada explosión
  sit-seconds: 4       # sillas musicales: segundos para sentarse
  reward: 150          # monedas para el ganador
```

### 14.7 Tus propias palabras, preguntas y acertijos

| Archivo | Se usa en | Formato |
|---|---|---|
| `words.yml` | unscramble, reverse, missing, vowels, guess | Lista `words:` con una palabra por línea |
| `trivia.yml` | trivia | `- { q: "¿Pregunta?", a: "respuesta1\|respuesta2" }` |
| `riddles.yml` | clue | igual que trivia |
| `shopping.yml` | shopping | Lista `items:` |
| `phrases.yml` | reaction | Lista `phrases:` |

Para respuestas alternativas separa con `|` (en trivia: `a: "lobo|wolf"`). Añade las tuyas siguiendo el mismo formato y `/sourcechat reload`.

### 14.8 Nombres y textos de los juegos

Lo que los jugadores **leen** (anuncios, "¡Ganó!", nombres de juegos, descripciones) está en `lang/es.yml` y `lang/en.yml`. Cámbialo allí (sección 18).

### 14.9 Comandos de minijuegos

| Comando | Quién | Qué hace |
|---|---|---|
| `/chatgame hub` | Todos | Abre el Games Hub (menú) |
| `/chatgame top` | Todos | Ranking de victorias |
| `/chatgame stats` | Todos | Tus estadísticas |
| `/chatgame types` | Todos | Juegos disponibles |
| `/chatgame vote <n>` | Todos | Votar el siguiente juego |
| `/chatgame start [juego\|random] [dificultad]` | Admin | Lanza un juego ahora |
| `/chatgame startvote` | Admin | Inicia una votación |
| `/chatgame stop` | Admin | Detiene el juego actual |
| `/chatgame party hotpotato\|chairs` | Admin | Fiesta de chat |
| `/chatgame booster …` | Admin | Multiplicador de recompensas |

Alias: `/cg`. Variables útiles para otros plugins: `%sourcechat_wins%`, `%sourcechat_game_active%`.

---

## 15. Alcance de los minijuegos

SourceChat se limita a experiencias que nacen del chat: retos de respuesta, trivia, acertijos y juegos sociales de grupo como Patata Caliente y Sillas Musicales. Los minijuegos independientes dentro de inventarios (puzles, memoria, ruleta, tragaperras y blackjack) no forman parte de SourceChat; encajan mejor en un plugin de juegos separado.

La actualización retira el acceso al Arcade desde los menús y comandos. Se conserva únicamente la rutina antigua que devuelve apuestas pendientes guardadas por versiones anteriores, para que una actualización no deje monedas retenidas sin recuperar.

---

## 16. Cosméticos: ahora en el plugin SourceCosmetics

Desde la versión 4.0 la **tienda de cosméticos** (prefijos, tags, color de nombre, color de chat, mensajes y títulos de entrada) ya no está dentro de Source Chat: es el plugin aparte **SourceCosmetics**, que funciona con Source Chat **y con cualquier otro plugin de chat**.

### 16.1 Cómo se llevan los dos plugins

- **No tienes que configurar nada.** Pon los dos `.jar` en `plugins/` y reinicia. Source Chat detecta SourceCosmetics y muestra solos los prefijos, tags, color de nombre, color de chat y mensajes de entrada/salida que cada jugador lleva puestos.
- **Sin SourceCosmetics todo sigue igual**, solo que `<prefix>` y `<tag>` salen vacíos y nadie puede comprar cosméticos.
- El botón **Tienda** del menú principal (`/sourcechat`) abre `/cosmetics` y solo aparece si SourceCosmetics está instalado.
- Al equipar algo, SourceCosmetics avisa a Source Chat con `/sourcechat refresh <jugador>` para que el tab se actualice al instante.

### 16.2 Traer tus compras de la versión 3.x

Si venías de Source Chat 3.x, tus compras y cosméticos **no se pierden**: siguen guardados en `plugins/SourceChat/`. Con los dos plugins instalados escribe una vez en el juego o en la consola:

```
/scosmetics import
```

Copia el catálogo (`cosmetics/*.yml`) y las compras/equipados de todos los jugadores a SourceCosmetics. Se puede repetir sin duplicar nada y no borra nada de Source Chat. Las monedas se quedan en Source Chat (las usan los minijuegos); la tienda las lee sola (moneda `auto`).

### 16.3 ¿Quieres usar otro plugin de chat?

Source Chat sigue siendo compatible con cualquier plugin: sus placeholders (`%sourcechat_prefix%`, `%sourcechat_displayname%`…) funcionan igual. Y SourceCosmetics trae sus propios placeholders (`%sourcecosmetics_prefix%`…) para cualquier chat. Todo está explicado en la guía de SourceCosmetics.

### 16.4 Para programadores

Source Chat lee los cosméticos de metadatos del jugador (`sourcecosmetics:prefix`, `:tag`, `:namecolor`, `:chatcolor`, `:joinmsg`, `:quitmsg`) con texto MiniMessage restringido (solo colores y estilos). Cualquier plugin que publique esos metadatos funciona, sin depender de ningún `.jar`.

---

## 17. Apodos, nombre en el tab y monedas

### 17.1 Apodos

`/nick <apodo>` cambia tu nombre visible; `/nick off` lo quita. Con permiso `sourcechat.nick.color`, el apodo puede llevar colores y degradados. Admins: `/nick <jugador> <apodo|off>`. `/realname <apodo>` muestra quién es.

El apodo y su color se reflejan en el **tab** (lista de jugadores). Ajustes en `config.yml`:
```yaml
namesync:
  tab: true                     # el apodo también se ve en el tab
  tab-format: "<prefix><name>"  # variables: <prefix> <tag> <name> <player>
  nametag: false                # prefijo/tag sobre la cabeza (puede chocar con otros plugins)
nick:
  min-length: 3                 # longitud visible mínima
  max-length: 16
  max-raw-length: 140           # longitud con etiquetas de color
  allowed-regex: "^[\\p{L}\\p{N}_ ]+$"   # caracteres permitidos
  unique: true                  # no se pueden repetir apodos
  blocked: ["admin", "owner", "staff", "mod"]   # apodos prohibidos
```
Permisos: `sourcechat.nick` (todos), `sourcechat.nick.others`, `sourcechat.nick.bypass`.

### 17.2 Premium y no premium (cracked)

`identity.mode` en `config.yml`: `auto` detecta si el servidor es premium (`online-mode`); `uuid` o `name` fuerzan cómo se reconoce a cada jugador. Para servidores no premium o detrás de un proxy, **`name` es lo más seguro**.

### 17.3 Monedas

| Comando | Qué hace |
|---|---|
| `/coins` | Ver tus monedas |
| `/pay <jugador> <cantidad>` | Enviar monedas |
| `/sourcechat coins <give\|take\|set\|balance> <jugador> [cantidad]` | Administrar (admin) |

`economy.provider`: `auto` (usa Vault si existe), `vault` (exige Vault) o `disabled` (desactiva el puente). No existe modo `internal`: SourceChat nunca crea ni mantiene saldos. `economy.symbol` es el símbolo visual (`⛁`). Si una instalación anterior tenía saldos de la cartera interna, se conservan en `legacy-internal-coins.yml` para revisión manual; nunca se acreditan automáticamente en Vault.

---

## 18. Idiomas y textos del plugin

- `language.default` (en `config.yml`): idioma por defecto del servidor.
- `language.per-player: true`: cada jugador elige el suyo con `/lang` (menú con banderas).
- Los textos están en `lang/es.yml` y `lang/en.yml`. **Cada línea es `clave: "texto"`**. Cambia solo el texto, no la clave:
  ```yaml
  welcome-message: "<gray>¡Hola, <white><player></white>!"
  ```
- Si falta una clave, se usa la copia que trae el `.jar`: **actualizar nunca deja textos vacíos**.
- **Añadir un idioma nuevo:** copia `lang/es.yml` a `lang/fr.yml`, traduce los textos, ajusta `meta-flag` (textura de la bandera) o `meta-icon`, y `/sourcechat reload`. Aparece solo en el menú `/lang`.
- Los textos que lleven `<variable>` (como `<player>`) **conserva esas variables**: el plugin las reemplaza.

---

## 19. Sonidos

`sounds.yml` define el sonido de cada evento con el formato `"id.del.sonido volumen tono"`:
```yaml
enabled: true            # false = silencio total
sounds:
  menu-click: "ui.button.click 0.6 1.2"
  mention: "block.note_block.bell 0.9 1.4"
  game-win: ""           # vacío o "none" = sin sonido
```
Eventos: `menu-open`, `menu-click`, `success`, `error`, `purchase`, `equip`, `reward`, `notify`, `pm`, `mention`, `announce`, `game-start`, `game-win`, `warn`, `join`. Lista de sonidos: minecraft.wiki/w/Sounds.json. Cada jugador puede apagar los sonidos en sus preferencias.

---

## 20. Discord

Apagado de fábrica (`modules.discord: false`).

### 20.1 Del juego a Discord (webhook)

1. En Discord: *Ajustes del canal → Integraciones → Webhooks → Nuevo webhook* → **Copiar URL**.
2. En `config.yml`:
   ```yaml
   modules:
     discord: true
   discord:
     webhook-url: "PEGA_AQUÍ_LA_URL"
   ```
3. `/sourcechat reload`.

Opciones: `username`, `avatar-url`, `chat-format` (`**{player}** › {message}`), `events` (`chat`, `alerts` = moderación/seguridad, `joins`), `channels` (canales del juego que se envían), y `embed:` para las alertas (color, título, pie, miniatura, campos con `{online}` `{max}` `{server}`). `discord.command-logs.enabled: true` envía los comandos de jugadores al webhook (puedes apagarlo con `false`); respeta `logs.excluded-commands` y excluye siempre comandos de autenticación, cambio/recuperación de credenciales, MFA, verificación y mensajería privada (`/login`, `/register`, `/authme:login`, `/nlogin`, `/librelogin`, `/totp`, `/resetpassword`, `/changeemail`, `/msg`, `/reply`, `/conv` y alias) para no registrar contraseñas, códigos, tokens ni conversaciones privadas. Las alertas de filtros ya se envían como avisos al personal y quedan registradas en `logs/filters.log`.

### 20.2 De Discord al juego (bot, opcional)

1. En el portal de desarrolladores de Discord crea un **bot**, activa **Message Content Intent** e invítalo a tu canal.
2. Pon el **token** del bot. **Mejor** como variable de entorno `SOURCECHAT_DISCORD_TOKEN` que escrito en el archivo.
3. En `config.yml`:
   ```yaml
   discord:
     inbound:
       enabled: true
       channels:
         "123456789012345678": "discord"   # id del canal de Discord: nombre que se ve en el juego
   ```

> **Nunca compartas el token del bot ni la URL del webhook.** Quien los tenga puede escribir en tu Discord.

---

## 21. PlaceholderAPI

Si tienes PlaceholderAPI, estas variables están disponibles para otros plugins (scoreboard, tab, hologramas…). Identificador: `sourcechat`.

| Variable | Devuelve |
|---|---|
| `%sourcechat_nick%` | Apodo (o nombre real) |
| `%sourcechat_displayname%` | Nombre con apodo y colores (formato clásico) |
| `%sourcechat_displayname_mini%` | Igual, en MiniMessage |
| `%sourcechat_displayname_plain%` | Sin colores |
| `%sourcechat_prefix%` / `_prefix_mini` | Prefijo equipado |
| `%sourcechat_tag%` / `_tag_mini` | Tag equipado |
| `%sourcechat_channel%` | Canal actual |
| `%sourcechat_coins%` | Monedas |
| `%sourcechat_wins%` | Victorias en minijuegos |
| `%sourcechat_language%` | Idioma |
| `%sourcechat_muted%` | `true`/`false` si está silenciado |
| `%sourcechat_ignored%` | Cuántos jugadores ignora |
| `%sourcechat_mentions%` `_sounds` `_messages` `_chat` | Sus preferencias (`true`/`false`) |
| `%sourcechat_game_active%` | `true` si hay un minijuego en curso |

Y al revés: en los textos de Source Chat puedes usar variables de **otros** plugins.

---

## 22. Lista de comandos

**Para todos**

| Comando | Alias | Uso |
|---|---|---|
| `/sourcechat` | `/schat` `/nchat` `/nc` | Menú principal |
| `/msg` | `/m` `/w` `/tell` `/whisper` | Privado |
| `/reply` | `/r` | Responder |
| `/conv <jugador\|off>` | | Conversación automática |
| `/ignore <jugador>` | `/unignore` | Ignorar |
| `/togglemsg` | `/tm` | Activar/desactivar privados |
| `/helpop <mensaje>` | | Pedir ayuda al staff |
| `/channel <id>` | `/ch` | Cambiar de canal |
| `/rules [página]` | `/reglas` | Reglas del servidor |
| `/discord` `/web` `/ayuda` `/info` | | Comandos propios de ejemplo (carpeta `commands/`); si hay conflicto, usa `/sourcechat:<nombre>` |
| `/ping [jugador]` | | Tu ping o el de otro (`sourcechat.ping.others`) |
| `/players` | `/online` `/plist` | Jugadores en línea |
| `/staff` | `/stafflist` | Staff en línea |
| `/chatgame …` | `/cg` | Minijuegos (sección 14) |
| `/cosmetics` y atajos (`/prefix`, `/tag`…) | | Ahora son de **SourceCosmetics** (sección 16) |
| `/nick` | `/nickname` | Apodo |
| `/realname <apodo>` | | Nombre real |
| `/coins` · `/pay` | | Monedas |
| `/lang` | `/idioma` `/language` | Idioma |
| `/sourcechat notify <categoría>` | | Silenciar una categoría de anuncios |

**Staff** (`sourcechat.mod` y similares)

`/mute` `/unmute` `/channelmute` `/channelunmute` `/clearchat` `/lockchat` `/slowmode` `/chatspy` `/broadcast` `/staffchat` (`/sc`) `/announce` (`/ann`, `/anuncio`) · `/sourcechat delmsg|chatlog|actions` · `/sourcechat filter …`

**Administración** (`sourcechat.admin`)

| Comando | Qué hace |
|---|---|
| `/sourcechat reload` | Recarga todos los archivos |
| `/sourcechat admin` | Panel de administración |
| `/sourcechat module <nombre> on\|off\|toggle` | Módulos |
| `/sourcechat refresh [jugador\|all]` | Vuelve a leer apodos y cosméticos (lo usa SourceCosmetics) |
| `/sourcechat coins …` | Monedas |
| `/sourcechat info` | Información del plugin |
| `/sourcechat game …` | Control de minijuegos |
| `/sourcechat motd list\|preview [perfil]` | Probar bienvenidas |
| `/sourcechat check` | Autocomprobación de la configuración (avisa de errores) |
| `/sourcechat book <nombre> [jugador]` | Abrir un libro de `commands/` a ti o a otro jugador |
| `/sourcechat menus` | Lista de menús cargados |
| `/sourcechat menu <nombre>` | Abrir un menú |

---

## 23. Lista de permisos

Asígnalos con tu plugin de permisos (LuckPerms, por ejemplo). Los que dicen "todos" ya vienen activos.

| Permiso | De fábrica | Para qué |
|---|---|---|
| `sourcechat.use` | todos | Comandos básicos |
| `sourcechat.admin` | OP | Administración total |
| `sourcechat.mod` | OP | Mute, clearchat, lockchat, slowmode, broadcast y panel de staff |
| `sourcechat.mention.everyone` | OP | Usar `@everyone` |
| `sourcechat.worldchat.bypass` | OP | Escribir/leer todos los mundos con el chat por mundo activo |
| `sourcechat.bypass.antibot` / `sourcechat.bypass.newbie` | OP | Saltarse el anti-bot / las restricciones de recién llegados |
| `sourcechat.sign.color` | OP | Colores en carteles |
| `sourcechat.rules` `sourcechat.ping` `sourcechat.list` | todos | `/rules` `/ping` `/players` `/staff` |
| `sourcechat.bypass.cooldown` | OP | Saltarse la espera de los comandos propios |
| `sourcechat.ping.others` | OP | Ver el ping de otros |
| `sourcechat.list.vanished` | OP | Ver jugadores en vanish en las listas |
| `sourcechat.staffchat` | OP | Canal de staff |
| `sourcechat.spy` · `sourcechat.spy.commands` | OP | Espiar chat/comandos |
| `sourcechat.announce` | OP | `/announce` |
| `sourcechat.helpop` · `.helpop.receive` | todos · OP | Pedir ayuda · recibir pedidos |
| `sourcechat.delete` | OP | Botón [✖] y `/sourcechat delmsg` |
| `sourcechat.logs` | OP | `chatlog` público y `actions` |
| `sourcechat.logs.restricted` | OP | Consultar canales restringidos en `chatlog` |
| `sourcechat.delete.restricted` | OP | Eliminar mensajes de canales restringidos |
| `sourcechat.alerts` | OP | Ver alertas de filtros |
| `sourcechat.minimessage` | OP | Usar colores/degradados al escribir |
| `sourcechat.emoji` | todos | Usar `:emoji:` |
| `sourcechat.token.item` `.inv` `.ender` `.pos` | todos | Usar cada token |
| `sourcechat.nick` | todos | Cambiarse el apodo |
| `sourcechat.nick.color` | OP | Colores en el apodo |
| `sourcechat.nick.others` · `.nick.bypass` | OP | Apodo de otros · saltarse límites |
| `sourcechat.format.admin` | OP | Formato de chat de admin |
| `sourcechat.format.vip` | nadie | Formato VIP (`formats/vip.yml`) |
| `sourcechat.joinquit.vip` · `sourcechat.joinquit.staff` | nadie | Perfiles públicos Join/Quit |
| `sourcechat.motd.vip` · `sourcechat.motd.staff` | nadie | Perfiles de bienvenida privada MOTD |
| `sourcechat.games.start` | OP | Lanzar juegos desde el Games Hub |
| `sourcechat.games.vote` | todos | Votar juegos |
| `sourcechat.bypass.filter` | OP | Saltarse todos los filtros |
| `sourcechat.bypass.filter.<módulo>` | OP | Saltarse uno (`security`, `client`, `advertisement`, `offense`, `user`) |
| `sourcechat.bypass.links` · `.lock` · `.clear` · `.ignore` · `.commands` | OP | Saltarse enlaces, bloqueo, limpieza, ignorados, bloqueo de comandos |
| `sourcechat.filter.list` `.log` `.points` `.clear` `.test` `.toggle` `.reload` | OP | Subcomandos de `/sourcechat filter` |

Los permisos que tú inventes para menús (`click-permission`), formatos, canales o perfiles también valen: Source Chat solo comprueba si el jugador los tiene.

---

## 24. Recetas: "quiero hacer X"

**Cambiar la bienvenida privada** → `config.yml` → `motd.profiles.default.messages`. Guarda y `/sourcechat reload`; pruébalo con `/sourcechat motd preview`.

**Mostrar la cara del jugador al entrar** → `config.yml` → `motd.profiles.default.image.source: player`. Para quitarla: `image.enabled: false`.

**Poner el logo de mi servidor en la bienvenida** → copia `logo.png` a `images/`, y en `config.yml` → `motd.profiles.default.image` usa `source: file`, `value: "logo.png"`, `height: 0`, `width: 16`.

**Cambiar el título del menú principal** → `menus/hub.yml`, línea `title:`.

**Cambiar un menú a tolva o a mesa de crafteo** → en el archivo del menú, `type: HOPPER` o `type: WORKBENCH` (y recoloca los `slot:` dentro de esos huecos).

**Mover un botón** → en el archivo del menú, cambia el `slot:` de ese botón.

**Esconder un botón** → `enabled: false` en ese botón.

**Hacer que un juego salga más seguido** → `chatgames/games.yml` → `kinds:` → el juego → `weight:` más alto.

**Apagar un juego** → `enabled: false` en ese juego.

**Dar un diamante al ganador de cada juego** → `games.yml` → `rewards:` → `commands: ["give %player% diamond 1"]`.

**Que los juegos salgan cada 10 minutos** → `interval-seconds: 600`.

**Poner un canal de comercio** → crea `channels/comercio.yml` (sección 8.2).

**Dar un formato especial a los VIP** → `formats/vip.yml` y dales el permiso `sourcechat.format.vip`.

**Prohibir una palabra** → en `filters/offense.yml`, añade la palabra a `words:`.

**Permitir un dominio en el chat** → en `filters/advertisement.yml`, añádelo a `whitelist:`.

**Crear 20 prefijos de golpe** → instala SourceCosmetics y usa `/scosmetics quick prefix` (pega los nombres separados por comas).

**Hacer un anuncio nuevo** → copia un archivo de `announcements/` y cambia sus `messages:`.

**Silenciar a alguien 1 hora** → `/mute Steve 1h spam`.

**Poner mi enlace de Discord clicable** → `config.yml` → `custom-placeholders` → `discord` → cambia `value:`. Los jugadores escriben `[discord]`.

**Cambiar de español a inglés por defecto** → `config.yml` → `language: default: en`.

---

## 25. Solución de problemas

| Problema | Qué hacer |
|---|---|
| El plugin no carga | Mira la consola al iniciar. Comprueba **Paper 1.21.11** y **Java 21**. No uses Spigot |
| `/sourcechat reload` dice que un archivo tiene errores | Abre el archivo que indica la consola. Casi siempre es una **sangría con tabulador**, unas comillas sin cerrar o un `:` sin espacio. Corrige y recarga. Si no lo encuentras, borra el archivo y reinicia para recuperar el de fábrica |
| Un menú sale con el diseño de fábrica | Su `menus/*.yml` tiene un error; la consola dice cuál y por qué |
| Un botón del menú no aparece | ¿`enabled: false`? ¿Un `view-permission` o `conditions` que no cumples? ¿Un `slot` fuera del tamaño del menú? |
| Un botón nuevo no hace nada | Le faltan `actions:` |
| Los cambios no se ven | Guarda el archivo y escribe `/sourcechat reload` |
| No sale la cara/imagen en la bienvenida | Revisa `images.enabled`, que el perfil tenga `image.enabled: true`, y que el servidor tenga internet para skins ajenas y URLs. Prueba `/sourcechat motd preview`. Sin imagen sale el mensaje normal |
| La imagen y el texto no se alinean | Ajusta `images.pad-ratio` y `text-offset` en el perfil |
| El GIF no se mueve | Normal: el chat no anima. Se muestra un fotograma |
| Los minijuegos no salen solos | ¿Módulo `games` activo? ¿Hay al menos `min-players` jugadores? ¿`interval-seconds` muy alto? ¿Todos los juegos con `weight: 0`? |
| `[item]` no funciona | ¿Módulo `tokens` activo? ¿Tiene el permiso `sourcechat.token.item`? ¿Lleva algo en la mano? |
| No veo el botón [✖] | Te falta `sourcechat.delete` |
| Mi apodo no se ve en el tab | Revisa `namesync.tab: true` y que no haya otro plugin de tab que lo sobrescriba |
| Un jugador no puede comprar | Es de SourceCosmetics: mira su guía (monedas, `/scosmetics check`) |
| Los colores no funcionan en el chat | Los jugadores necesitan `sourcechat.minimessage` (o equipar un color de SourceCosmetics) |
| Discord no recibe nada | `modules.discord: true`, URL del webhook bien pegada, `events` incluye `chat`, y el canal está en `discord.channels` |
| Los filtros bloquean demasiado | Baja `points`, añade excepciones (`whitelist`) o da `sourcechat.bypass.filter` al staff. Prueba textos con `/sourcechat filter test <texto>` |
| Algo raro con otro plugin de chat | Source Chat reemplaza a los plugins de chat/formato. No uses dos a la vez |

**Antes de pedir ayuda, reúne:** el mensaje de error de la consola, el archivo que editaste y la versión de Paper.

---

## 25b. Autocomprobación y protección contra errores (Poka-Yoke)

Source Chat está pensado para que sea difícil equivocarse y fácil darse cuenta cuando pasa:

- **`/sourcechat check`** (permiso `sourcechat.admin`) revisa toda tu configuración y te dice en lenguaje claro qué está mal y cómo arreglarlo. También se ejecuta solo al arrancar y al hacer `/sourcechat reload` (los avisos salen en la consola).
- Qué detecta: mundos mal escritos en el chat por mundo o en canales, canal inicial que no existe, imágenes de bienvenida que no están en `images/`, sonidos inválidos, `joinquit.profiles.*.join.first-messages` con varias líneas, `[book]` que apunta a un libro que no existe, causas de muerte mal escritas (con sugerencia), reglas vacías, `%variables%` de PlaceholderAPI sin PlaceholderAPI, YAML roto, opciones peligrosas activadas (`allow-console-actions`), anti-bot con plugin de login, logs que nunca se borran y libros con páginas demasiado largas.
- **Los valores se limitan solos** (tiempos, tamaños, páginas, acciones) para que un número absurdo no cause problemas.
- **Un archivo roto no tumba nada:** si un YAML tiene un error, se usan los valores de fábrica (o la última versión buena en `commands/`) y se escribe el error en la consola con el nombre del archivo.
- **Lo peligroso viene apagado:** `[console]` en menús y en comandos propios, anti-bot, chat por mundo y restricciones de nuevos requieren activarse a propósito.
- **Nada del texto de los jugadores se ejecuta como comando ni como formato:** lo que escriben se muestra como texto.

---

## 26. Seguridad y rendimiento

- **Los jugadores no pueden inyectar formato:** lo que escriben se limpia de etiquetas peligrosas y de placeholders (a menos que tengan `sourcechat.minimessage`).
- **Los menús no permiten sacar ítems**, y las acciones se comprueban de nuevo al hacer clic (permiso y condiciones).
- **`[console]` en menús está apagado** de fábrica.
- **Las expresiones regulares** de los filtros se validan contra construcciones que podrían congelar el servidor.
- **Las imágenes** se descargan en segundo plano, con límite de tamaño y tiempo, con caché, y se rechazan direcciones internas de red.
- **El token de Discord** mejor en una variable de entorno, nunca en un repositorio público.
- **Rendimiento:** apagar un módulo lo desconecta por completo. Los datos se guardan en segundo plano. Las operaciones lentas (red, disco) no se hacen en el hilo principal del servidor.
- **Copias de seguridad:** copia `plugins/SourceChat/` antes de actualizar o de cambios grandes.

---

## 27. Límites conocidos

Para que sepas qué esperar:

- **Solo Paper 1.21.11.** Spigot puro no está soportado.
- Los **menús de tipo mesa de crafteo, yunque, horno**, etc. son solo pantallas de botones: no calculan recetas ni permiten guardar ítems.
- Los **libros** de `/ayuda` los abre el servidor al jugador; el cliente decide el tamaño de página (unas 14 líneas), así que prueba cómo se ve.
- Los **GIF no se animan** en el chat (se muestra un fotograma). Las imágenes son dibujos de bloques de color y pierden detalle.
- Las **imágenes** están en las bienvenidas, **no** en los anuncios automáticos.
- La alineación texto/imagen depende un poco del cliente y del resource pack.
- La descarga de imágenes por URL resuelve el nombre de dominio dos veces; la protección contra direcciones internas es buena pero no perfecta frente a ataques avanzados de DNS (la URL solo la define el administrador).
- Los filtros no pueden interceptar mensajes que **otros plugins** envíen directamente.
- No hay editor web ni base de datos externa: todo son archivos YAML.
- **Consola:** el plugin no filtra el registro de la consola de Paper (requeriría tocar log4j, que es frágil). Lo que sí controlas: `joinquit.log-to-console`, y los logs propios van a archivos, no a consola.
- **Centrar mensajes:** no existe un centrado fiable porque el ancho del texto depende de la fuente del cliente y del resource pack.
- **Anti-bot:** frena bots simples que no se mueven; no sustituye a un plugin anti-bot de conexiones (proxy/firewall).
- El chat por mundo y los logs usan el nombre del mundo tal cual está en el servidor: respeta mayúsculas/minúsculas.
- Si actualizas desde la 3.0 y tenías ajustes personalizados de minijuegos o un menú `hub` propio en `menu.yml`, **pásalos a `games.yml` y `menus/hub.yml`** (los archivos nuevos mandan).

---

## 28. Glosario

| Término | Significado |
|---|---|
| **Plugin** | Programa que añade funciones a tu servidor |
| **Paper** | Tipo de servidor de Minecraft optimizado que usa este plugin |
| **YAML / `.yml`** | Formato de los archivos de configuración |
| **Sangría** | Espacios al principio de una línea que indican a qué bloque pertenece |
| **MiniMessage** | Sistema de etiquetas `<red>` `<gradient>` para dar formato al texto |
| **Placeholder / variable** | Palabra entre `< >` o `% %` que se reemplaza por un dato real |
| **PlaceholderAPI** | Plugin opcional que permite usar variables entre plugins |
| **Vault** | Plugin opcional que une las economías de varios plugins |
| **Permiso** | Una "llave" que se da a jugadores o rangos para permitirles algo |
| **LuckPerms** | Plugin popular para gestionar permisos y rangos |
| **Canal** | Un chat separado (global, local, staff…) |
| **Slot** | Posición de un hueco en un menú (empieza en 0) |
| **Módulo** | Parte del plugin que se puede encender o apagar |
| **Cooldown** | Tiempo de espera obligatorio entre usos |
| **Cosmético** | Objeto de la tienda (plugin SourceCosmetics) que cambia cómo se ve el jugador en el chat |
| **Token** | Palabra mágica del chat como `[item]` que se transforma |
| **Webhook** | Dirección que permite a un programa escribir en un canal de Discord |
| **Cracked / no premium** | Servidor que no verifica cuentas oficiales de Minecraft |
| **Ticks** | Unidad de tiempo del juego: 20 ticks = 1 segundo |
| **Regex** | Expresión regular: patrón avanzado para buscar texto |
| **Reload** | Volver a leer los archivos sin reiniciar el servidor (`/sourcechat reload`) |

---

*Source Chat — por Mine Source.*


## Bots de preguntas frecuentes

El archivo `chat-bots.yml` permite definir respuestas automáticas privadas. Activa `enabled: true` y configura cada entrada de `triggers:` con `match`, `mode` (`exact`, `contains` o `starts-with`), `response`, `permission` opcional y `cooldown-seconds`. Las coincidencias son literales, no expresiones regulares, para mantener un coste predecible. Las respuestas admiten MiniMessage y el placeholder `<player>`. La configuración de demostración viene activada: `enabled: true` en `chat-bots.yml` y `modules.chatbots: true` en `config.yml`. Incluye ejemplos ficticios de ayuda, reglas, minijuegos, correo y contacto con el staff. Las respuestas son privadas, usan coincidencias literales (no Regex), tienen cooldown por jugador y no ejecutan comandos. Personaliza las respuestas antes de abrir el servidor al público. Para apagar todo el subsistema, usa `/sourcechat module chatbots off`; para apagar un trigger concreto, cambia su `enabled` a `false`.

Ejemplo mínimo de un trigger propio:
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
      - "<aqua>Web</aqua> <gray>Configura aquí la dirección real de tu comunidad."
```

No uses respuestas que prometan enlaces, horarios, recompensas o servicios que el servidor no ofrezca. Mantén `mode` en `exact`, `contains` o `starts-with`; son coincidencias literales deliberadamente, no expresiones regulares.

## Protección de comandos

En `filters/security.yml`, `command-mode: blocklist` conserva el comportamiento habitual. Con `command-mode: allowlist`, solo se ejecutan los comandos incluidos en `allowed-commands`; el permiso `sourcechat.bypass.commands` permite al personal autorizado saltarse esta restricción. `hide-blocked-tab-completions: true` oculta también las sugerencias de comandos bloqueados. La lista se compara por nombre base, por lo que también cubre variantes con namespace como `/minecraft:op`.


## Panel gráfico de filtros

Abre `/sourcechat filter gui` o entra desde el panel de administración. El panel permite activar/desactivar los cinco módulos de filtros y abrir cada módulo para activar/desactivar reglas integradas y personalizadas. El click izquierdo abre reglas; el derecho alterna el módulo. Los cambios se guardan en `filters/*.yml` y se recargan inmediatamente. Los grupos de comandos, expresiones y acciones complejas siguen editándose en YAML para evitar que una GUI simplifique o altere reglas avanzadas.

## SourceMail — correo offline

SourceMail se activa desde el panel `/sourcechat` → administración → módulos (`SourceMail`). Ofrece buzón de entrada y enviados con GUI, mensajes para jugadores desconectados, lectura, eliminación por el destinatario, límites por buzón y globales, cooldown y persistencia en `mail.yml`. Los cambios se guardan mediante archivo temporal y reemplazo atómico; si la lectura o escritura falla, el módulo bloquea nuevas operaciones para evitar sobrescribir el buzón. Los destinatarios offline deben existir en la caché del servidor (modo UUID) o usar la identidad configurada para servidores no premium. El remitente puede ocultar su copia desde Enviados sin borrar la copia del destinatario; la eliminación desde Enviados tiene confirmación y se conserva tras reiniciar.

- `/mail inbox`: abrir bandeja.
- `/mail outbox`: ver enviados.
- `/mail send <jugador> <asunto> | <mensaje>`: enviar correo de texto.
- `/mail attach <jugador> <asunto> | <mensaje>`: adjuntar el objeto de la mano principal; el destinatario lo recoge desde el detalle del correo.
- `/mail read <uuid>` y `/mail delete <uuid>`: consultar/eliminar un correo propio recibido.
- `modules.mail`, `mail.max-per-player`, `mail.max-total`, `mail.max-body-length`, `mail.max-attachment-bytes`, `mail.max-total-attachment-bytes` y `mail.cooldown-seconds` limitan el servicio.
- Permisos: `sourcechat.mail.use`, `sourcechat.mail.attach`, `sourcechat.mail.bypass-ignore` y `sourcechat.mail.bypass-cooldown`.
- API para plugins: `SourceChat#mailApi()` permite enviar mensajes, adjuntar el objeto de la mano principal, reclamar adjuntos, consultar no leídos y obtener una instantánea inmutable de la bandeja. `SourceMailReceivedEvent` se dispara después de persistir un mensaje. **Todas las llamadas de la API, incluidas las consultas `inbox()` y `unreadCount()`, deben ejecutarse en el hilo principal de Paper**; las llamadas desde hilos asíncronos se rechazan para evitar carreras con el buzón.

Los adjuntos usan un protocolo de escrow en dos fases: el correo se registra como preparado, el objeto recibe un marcador PDC, se persiste el inventario del remitente, se retira el objeto y se confirma el adjunto. La recogida del destinatario usa un flujo equivalente. Si el servidor se interrumpe entre fases, SourceMail resuelve la transacción al reconectar el propietario: restaura el objeto o confirma la entrega sin duplicarlo. Los estados pendientes quedan guardados en `mail.yml` y se reconcilian al reconectar, reaparecer tras una muerte o ejecutar `/sourcechat reload`; los ítems marcados no pueden moverse, usarse ni soltarse mientras una transacción esté pendiente. el límite por defecto es 64 KiB serializados. La API `SourceMailAPI#sendAttachment` y `SourceMailAPI#claimAttachment` utilizan el mismo flujo. El evento `SourceMailReceivedEvent` incluye `hasAttachment()` y se dispara tras la confirmación.
