# Menús y permisos

## 1. Abrir los menús

- `/sourcechat`: menú principal.
- `/sourcechat admin`: administración.
- `/sourcechat menus`: lista de menús cargados.
- `/sourcechat menu <nombre>`: abre un menú por su identificador.
- `/sourcechat reload`: vuelve a cargar los archivos.

Los menús se configuran en `plugins/SourceChat/menus/`. El menú principal de ejemplo es `hub.yml`.

## 2. Cómo editar un menú sin romperlo

Haz una copia del archivo. Abre el YAML y cambia una cosa a la vez. Guarda, ejecuta `/sourcechat reload` y abre el menú para comprobarlo.

Ejemplo de menú de cofre:

```yaml
title: "<gradient:#8B5CF6:#22D3EE><bold>Mi comunidad</bold></gradient>"
type: CHEST
rows: 3
background: BLACK_STAINED_GLASS_PANE
items:
  web:
    slot: 13
    material: PAPER
    name: "<aqua><bold>Nuestra web"
    lore:
      - "<gray>Haz clic para visitar la página"
    actions:
      - "[message] <aqua>Visita https://mi-servidor.example"
      - "[close]"
```

Sustituye la URL de ejemplo. Este fragmento es un ejemplo de estructura: intégralo en el archivo correspondiente y conserva las opciones globales que ya tengas.

## 3. Posiciones (slots)

En un cofre, los slots empiezan en 0, desde la esquina superior izquierda:

| Fila | Slots |
|---|---|
| 1 | 0–8 |
| 2 | 9–17 |
| 3 | 18–26 |
| 4 | 27–35 |
| 5 | 36–44 |
| 6 | 45–53 |

Puedes usar `slot: 13` o varias posiciones con `slots: [10, 12, "14-16"]`. No coloques botones fuera del tamaño del inventario. Los tipos distintos de cofre tienen tamaños fijos y pueden requerir recolocar los botones.

## 4. Opciones de un botón

- `material`: material de Minecraft, por ejemplo `PAPER`, `DIAMOND`, `PLAYER_HEAD`.
- `amount`: cantidad.
- `name` y `lore`: nombre y descripción con MiniMessage.
- `glow`: brillo visual.
- `model-data`: CustomModelData de un resource pack.
- `head`: `self` para la cabeza del jugador o textura base64.
- `enabled: false`: oculta el botón.
- `view-permission`: oculta el botón a quien no tenga ese permiso.
- `click-permission`: vuelve a comprobar el permiso al hacer clic.
- `conditions`: condiciones para mostrar/permitir el botón.
- `sound`: sonido al pulsar.

Ejemplo con permiso:

```yaml
items:
  staff-panel:
    slot: 22
    material: COMMAND_BLOCK
    name: "<red>Panel del personal"
    view-permission: "sourcechat.mod"
    click-permission: "sourcechat.mod"
    actions: ["[menu] admin"]
```

Ocultar un botón no sustituye la comprobación de permisos. Usa siempre `click-permission` para acciones restringidas.

## 5. Acciones disponibles

Las acciones integradas documentadas incluyen:

- `[close]`: cerrar el menú.
- `[menu] nombre`: abrir otro menú.
- `[message] texto`: enviar mensaje al jugador.
- `[actionbar] texto`: mostrar ActionBar.
- `[sound] sonido`: reproducir sonido.
- `[command] comando`: ejecutar como jugador.
- `[console] comando`: ejecutar como consola; requiere habilitación global explícita.
- `[nick]` y `[nickreset]`: gestionar apodo.
- `[help]`: abrir ayuda.
- `[refresh]`: actualizar datos visuales.
- `[toggle] mentions|sounds|messages|chat`: cambiar preferencias.
- `[lang] es|en`: cambiar idioma.

Variables de texto disponibles en menús incluyen `<player>`, `<coins>`, `<wins>`, `<points>`, `<streak>`, `<online>` y `<language>`.

Para la mayoría de botones utiliza acciones de jugador, mensajes y navegación. No habilites acciones de consola sin revisar cada comando.

## 6. Seguridad de menús

- `[console]` está desactivado por defecto.
- La habilitación global de acciones de consola requiere una decisión consciente del administrador.
- Revalida permisos al hacer clic; no confíes únicamente en ocultar el botón.
- No aceptes nombres, comandos o argumentos introducidos por jugadores sin validarlos.
- No copies menús de terceros sin revisar cada acción.

## 7. Permisos y grupos

Los permisos se asignan con LuckPerms u otro plugin compatible. Ejemplos:

```text
/lp group default permission set sourcechat.use true
/lp group vip permission set sourcechat.format.vip true
/lp group helper permission set sourcechat.mod true
/lp group admin permission set sourcechat.admin true
```

Ajusta los nombres de grupos a los que existan en tu servidor. Los permisos de administrador y moderación deben entregarse solo a personal de confianza. No asignes `sourcechat.admin` al grupo `default`.

### Permisos frecuentes

| Permiso | Uso | Recomendación |
|---|---|---|
| `sourcechat.use` | Funciones básicas | Jugadores |
| `sourcechat.admin` | Administración completa | Administradores de confianza |
| `sourcechat.mod` | Moderación | Moderadores autorizados |
| `sourcechat.spy` | SocialSpy | Personal estrictamente autorizado |
| `sourcechat.spy.commands` | Espiar comandos | Personal muy limitado |
| `sourcechat.delete` | Borrar mensajes | Moderadores |
| `sourcechat.logs` | Consultar registros | Moderadores autorizados |
| `sourcechat.logs.restricted` | Leer logs de canales restringidos | Solo personal autorizado |
| `sourcechat.delete.restricted` | Borrar mensajes restringidos | Solo personal autorizado |
| `sourcechat.mention.everyone` | Mencionar a todos | Staff/eventos |
| `sourcechat.minimessage` | Formato avanzado en chat | Rangos que lo necesiten |
| `sourcechat.nick.color` | Colores en apodos | VIP o staff |
| `sourcechat.games.start` | Iniciar minijuegos | Staff |
| `sourcechat.mail.attach` | Adjuntar objetos | Según las reglas del servidor |
| `sourcechat.filter.stats` | Consultar estadísticas del diccionario de moderación | Moderadores autorizados |
| `sourcechat.filter.lexicon` | Editar paquetes de idioma y excepciones del diccionario | Responsables de moderación de confianza |
| `sourcechat.bypass.filter.toxicity` | Omitir el filtro de amenazas e intimidación | Solo casos justificados y personal de confianza |

Los valores predeterminados exactos están declarados en `plugin.yml`. Consulta la tabla completa del [README](../README.md).

## 8. Canales privados y privacidad

Los canales con permiso no deben considerarse públicos. Revisa también los permisos de consulta y borrado de logs restringidos. No otorgues SocialSpy ni permisos de lectura de canales privados por comodidad: son accesos a comunicaciones de jugadores.

Prueba con una cuenta que no tenga permisos, una cuenta VIP y una cuenta de staff. Comprueba qué ve cada una, qué puede pulsar y qué comandos puede ejecutar.
