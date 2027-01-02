# Configuración general

La configuración principal está en `plugins/SourceChat/config.yml`. Los módulos especializados tienen sus propios archivos. Edita con un editor de texto y utiliza espacios, nunca tabuladores.

## 1. Reglas básicas de YAML

Correcto:

```yaml
language:
  default: es
  per-player: true
```

Incorrecto:

```yaml
language:
 default: es
    per-player: true
```

- Respeta los espacios de cada nivel.
- Escribe un espacio después de `: `.
- Usa `true` y `false` sin comillas para booleanos.
- Pon entre comillas los textos que contengan símbolos YAML.
- No borres claves que no entiendas: cambia primero el valor.
- No cambies `config-version`; lo utiliza la migración de configuración.

## 2. Idioma

```yaml
language:
  default: es
  per-player: true
```

- `default`: idioma inicial. La instalación incluye `es` y `en`.
- `per-player: true`: cada jugador puede seleccionar su idioma con `/lang`.
- `per-player: false`: todos utilizan el idioma predeterminado.

Para cambiarlo al inglés, cambia `default: es` por `default: en` y ejecuta `/sourcechat reload`.

Los textos traducibles se encuentran en `lang/es.yml` y `lang/en.yml`. Haz una copia antes de editar. Mantén las claves; cambia los textos.

## 3. Módulos

Ejemplo de la sección principal:

```yaml
modules:
  namesync: true
  games: true
  announcements: true
  discord: false
  tokens: true
  mentions: true
  joinquit: true
  motd: true
  filters: true
  mail: true
  chatbots: true
```

Cada opción activa o desactiva un subsistema. Discord permanece apagado de fábrica porque necesita configuración externa. También puedes administrar módulos desde el panel o con:

```text
/sourcechat module <nombre> on
/sourcechat module <nombre> off
/sourcechat module <nombre> toggle
```

No confundas apagar un módulo con borrar sus archivos: los ajustes se conservan para cuando lo vuelvas a activar.

## 4. Chat principal

Ejemplo de ajustes habituales:

```yaml
chat:
  enabled: true
  cooldown-ms: 1200
  block-duplicates: true
  caps:
    min-letters: 8
    percent: 70
  anti-link:
    enabled: true
    whitelist: ["youtube.com", "youtu.be", "github.com"]
  anti-flood:
    max-repeat: 4
  grammar:
    capitalize: false
    final-dot: false
    min-length: 12
```

- `cooldown-ms`: espera mínima entre mensajes; 1200 equivale a 1,2 segundos.
- `block-duplicates`: bloquea mensajes repetidos.
- `caps`: umbral de letras y porcentaje para detectar abuso de mayúsculas.
- `anti-link`: control básico de enlaces. Añade a `whitelist` los dominios legítimos.
- `anti-flood.max-repeat`: limita caracteres repetidos consecutivos; 0 lo desactiva.
- `grammar`: correcciones opcionales; déjalas desactivadas si no encajan con el estilo de tu comunidad.

No copies expresiones regulares de internet sin probarlas. Los patrones personalizados deben probarse con mensajes normales y adversariales.

## 5. Formatos del chat

La lista `chat.formats` se evalúa en orden. El primer formato cuyo permiso tenga el jugador se aplica. El permiso vacío `""` funciona como formato general.

Ejemplo de formato VIP:

```yaml
chat:
  formats:
    - permission: "sourcechat.format.vip"
      format: "<gold>[VIP]</gold> <gray><displayname></gray> <dark_gray>›</dark_gray> <white><message>"
    - permission: ""
      format: "<gray><displayname></gray> <dark_gray>›</dark_gray> <white><message>"
```

Placeholders principales del formato: `<channel>`, `<prefix>`, `<tag>`, `<player>`, `<displayname>` y `<message>`.

Los colores usan MiniMessage: `<gold>`, `<gradient:#8B5CF6:#22D3EE>...</gradient>`, `<bold>`, etc. Cierra las etiquetas cuando corresponda. No concedas `sourcechat.minimessage` a jugadores si no quieres que puedan utilizar formato avanzado.

## 6. Canales

La configuración vive en `channels.default` y `channels.list` de `config.yml`.

Ejemplo de canal de comercio:

```yaml
channels:
  default: global
  list:
    global:
      display: ""
    comercio:
      display: "<dark_gray>[<gold>COMERCIO</gold>]</dark_gray> "
      permission: "sourcechat.channel.comercio"
      shortcut: "$"
      format: "<channel><gold><player></gold> <dark_gray>›</dark_gray> <white><message>"
```

Los jugadores pueden cambiar con `/channel comercio` o el alias `/ch comercio`. Si configuras `shortcut: "$"`, pueden escribir `$vendo diamantes` para usar ese canal. El permiso controla quién puede acceder al canal; asígnalo al grupo correspondiente.

Otros ajustes de canal:

- `radius`: limita la distancia; `-1` significa sin límite. Los valores se limitan al rango `-1–100000`.
- `world-only`: limita el alcance al mismo mundo.
- `permission`: permiso de acceso, hasta 128 caracteres.
- `display`: etiqueta que aparece en el chat, hasta 1024 caracteres.
- `format`: formato específico, si quieres uno distinto; máximo 4096 caracteres.
- `shortcut`: atajo de hasta 8 caracteres, sin espacios, controles ni `/`. Los atajos duplicados se desactivan en el canal posterior.
- `cooldown`: espera adicional entre mensajes, de 0 a 86400 segundos.
- `worlds`: lista opcional de mundos; se conservan hasta 128 entradas válidas.

Se admiten hasta 128 canales y 128 formatos en total. Los valores fuera de rango se limitan o ignoran con un aviso en consola; los archivos personalizados no se sobrescriben. Si un permiso o una lista de mundos configurados es inválido, el canal queda bloqueado en lugar de volverse público. Los formatos por permiso admiten una prioridad de -10000 a 10000.

Prueba los canales con dos cuentas y con jugadores que no tengan el permiso. Revisa también los canales restringidos y sus permisos de registro/borrado.

## 7. Chat por mundo

El chat por mundo viene desactivado. Ejemplo:

```yaml
world-chat:
  enabled: true
  apply-to: [global]
  unlisted: own
  groups:
    survival: [world, world_nether, world_the_end]
    lobby: [lobby]
```

Los canales incluidos en `apply-to` se separan por grupos de mundos. En el ejemplo, Overworld, Nether y End comparten chat. Los mundos no listados quedan separados (`own`). El permiso `sourcechat.worldchat.bypass` permite al personal autorizado comunicarse entre todos los grupos.

Ajusta los nombres a los mundos reales del servidor: respeta mayúsculas y minúsculas.

## 8. Economía

```yaml
economy:
  provider: auto
  symbol: "⛁"
```

- `auto`: detecta Vault si existe.
- `vault`: utiliza el proveedor Vault instalado.
- `disabled`: desactiva la integración económica.

Vault requiere una economía compatible. Si utilizas SourceEconomy, comprueba que Vault detecta el proveedor después de iniciar ambos plugins. No asumas que instalar Vault por sí solo crea dinero.

## 9. Placeholders interactivos del chat

Puedes convertir un texto corto en un enlace o acción clicable:

```yaml
custom-placeholders:
  discord:
    trigger: "[discord]"
    text: "<#5865F2><bold>[Discord]</bold></#5865F2>"
    hover: "<gray>Entra a nuestra comunidad"
    click:
      action: open_url
      value: "https://discord.gg/INVITACION_REAL"
```

Sustituye la invitación por la real. El jugador escribe `[discord]` y aparece el texto configurado. Nunca dejes enlaces de ejemplo en producción.

## 10. Emojis y menciones

```yaml
emojis:
  ":smile:": "☺"
  ":heart:": "❤"
  ":star:": "★"

mentions:
  color: "#22D3EE"
  sound: "block.note_block.bell"
  partial: true
  everyone-keywords: [everyone, all, todos]
```

Los jugadores usan `:heart:` si tienen `sourcechat.emoji`. Las menciones utilizan `@Nombre`; la coincidencia parcial solo se aplica si no hay ambigüedad. El uso de `@everyone` requiere `sourcechat.mention.everyone`. No concedas ese permiso a todos.

## 11. Nombres y tabulador

El módulo `namesync` sincroniza los apodos y el nombre visible en la lista de jugadores. Si otro plugin de tabulador reescribe los mismos datos, decide cuál será el propietario de esa presentación y evita que ambos compitan.

## 12. Guardar y validar

Después de cambiar cualquier archivo:

1. Guarda el archivo.
2. Ejecuta `/sourcechat reload`.
3. Comprueba la consola.
4. Ejecuta `/sourcechat check`.
5. Prueba el comportamiento con una cuenta sin permisos administrativos.

La documentación completa de cada opción adicional está en el [README principal](../README.md).


## Límites de configuración de formato y mensajes

Para evitar cargas desproporcionadas o formatos que consuman memoria y tiempo de procesamiento:

- `custom-placeholders`: máximo 128 entradas.
- Trigger de placeholder: máximo 64 caracteres.
- Texto y hover de placeholder: máximo 1024 caracteres cada uno.
- Acción click: máximo 32 caracteres; valor click: máximo 2048 caracteres.
- Permiso de placeholder: máximo 128 caracteres.
- `emojis`: máximo 256 entradas; clave de máximo 32 caracteres y valor de máximo 64 caracteres.

Las entradas que exceden estos límites se ignoran y se registra una advertencia. El orden configurado se conserva para no cambiar la precedencia de reemplazo de placeholders.
