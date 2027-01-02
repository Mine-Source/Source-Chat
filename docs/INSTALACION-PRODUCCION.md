# Instalación y preparación para producción

## 1. Requisitos

| Elemento | Requisito |
|---|---|
| Servidor | Paper 1.21.11 |
| Java | Java 21 |
| Última versión estable publicada | SourceChat 4.1.1 |
| Candidato en desarrollo | 4.2.0-rc.1; no usar en producción antes de certificación |
| Gestor de permisos | Recomendado: LuckPerms |
| Vault | Opcional; solo si quieres enlazar una economía externa |
| PlaceholderAPI | Opcional; para exponer placeholders a otros plugins |

SourceChat está desarrollado y probado para Paper. **Spigot puro no está soportado.** No instales dos plugins que intenten controlar simultáneamente el formato y envío del chat: pueden interceptarse o sobrescribirse.

Descarga el JAR estable desde [Releases de SourceChat](https://github.com/Mine-Source/Source-Chat/releases/tag/build-1275). Comprueba que el nombre y la versión del archivo coincidan con la versión que vas a instalar.

## 2. Antes de instalar

1. Detén el servidor correctamente.
2. Haz una copia de seguridad de la carpeta `plugins/`, los datos de jugadores y los archivos de configuración.
3. Confirma que el servidor inicia con Java 21 y Paper 1.21.11.
4. Si vienes de otro plugin de chat, decide qué plugin dejará de controlar el chat. No mantengas dos formateadores activos sin haber probado expresamente la compatibilidad.
5. Conserva el JAR anterior para poder volver atrás.

## 3. Instalación limpia

1. Descarga la versión estable `SourceChat-4.1.1.jar` desde [Releases](https://github.com/Mine-Source/Source-Chat/releases/tag/build-1275) y copia el JAR a `plugins/`. No utilices el candidato 4.2.0-rc.1 en producción antes de su certificación.
2. Inicia el servidor. No uses el comando vanilla `/reload`.
3. Revisa la consola: SourceChat debe habilitarse sin errores.
4. Comprueba que se creó `plugins/SourceChat/`.
5. Entra como administrador y ejecuta `/sourcechat`.
6. Abre el panel de administración y revisa los módulos.
7. Ejecuta `/sourcechat check` para recibir avisos sobre configuraciones que requieren atención.

Los archivos se generan desde los recursos incluidos en el JAR. No descargues configuraciones de terceros sin revisarlas.

## 4. Primeros ajustes obligatorios

Antes de permitir que entren jugadores:

- Cambia `language.default` a `es` o `en`, según el idioma principal.
- Reemplaza los enlaces de ejemplo de `custom-placeholders` (Discord, IP y spawn).
- Revisa los perfiles de bienvenida y los mensajes de entrada/salida.
- Revisa todos los anuncios de demostración y cambia sus textos e intervalos.
- Comprueba que los filtros no bloqueen términos legítimos de tu comunidad.
- Decide qué canales existirán y qué permisos tendrán.
- Revisa los comandos propios de `commands/`; elimina ejemplos que no correspondan a tu servidor.
- Configura Discord solo si realmente vas a utilizarlo.
- Desactiva módulos que no necesites.

La configuración de demostración incluye textos, direcciones y datos ficticios. **No abras el servidor al público con los ejemplos sin personalizar.**

## 4.5 Separación con SourceAdmin

HelpOP, reportes, sugerencias y chat privado del staff pertenecen a SourceAdmin. SourceChat no depende de SourceAdmin y conserva su funcionamiento completo cuando se instala solo. SourceAdmin tampoco necesita SourceChat. Instala ambos únicamente si quieres utilizar los dos conjuntos de funciones.

Las sanciones globales pertenecen al plugin especializado elegido por el servidor; SourceAdmin no mantiene un backend nativo de sanciones. SourceChat no sincroniza todavía el estado de esos proveedores con sus mensajes privados o SourceMail. `/chatmute` y `/chatunmute` son silencios locales de SourceChat, separados de las sanciones globales. Paper/Purpur aplican el silencio al chat público, mensajes privados y SourceMail (según `mail.block-muted-senders`); Spigot aplica el silencio al chat público dentro de su backend nativo. Los canales antiguos `admin` y `staff` se ignoran, pero sus archivos no se borran. Antes de actualizar, sigue la [guía de migración](MIGRACION-SOURCEADMIN.md).

## 5. Integraciones opcionales

### LuckPerms

Instala LuckPerms y asigna los permisos de SourceChat a grupos concretos. No entregues `sourcechat.admin` a rangos generales. Consulta [Menús y permisos](MENUS-Y-PERMISOS.md).

### Vault y economía

Vault es un puente, no una economía. Para usar el saldo de otro plugin, instala Vault y un proveedor compatible, por ejemplo SourceEconomy. En `config.yml` usa:

```yaml
economy:
  provider: auto
  symbol: "⛁"
```

`auto` detecta Vault si está disponible. `vault` exige el proveedor. `disabled` desactiva la integración económica. SourceChat no debe considerarse el propietario de la economía del servidor.

### PlaceholderAPI

Instálalo si otros plugins necesitan leer los placeholders `%sourcechat_...%`. La integración es opcional; SourceChat puede arrancar sin PlaceholderAPI.

## 6. Configuración segura de identidad

En `config.yml`:

```yaml
identity:
  mode: auto
```

Mantén `auto` salvo que conozcas exactamente las implicaciones de tu modalidad de autenticación. En servidores no premium, detrás de proxies o con plugins de login, prueba las identidades de jugadores desconectados antes de depender de funciones offline como SourceMail. La identidad debe ser coherente con el modo UUID/nombre que utiliza tu servidor.

## 7. Recargar cambios correctamente

Después de editar archivos:

1. Guarda el archivo.
2. Ejecuta `/sourcechat reload`.
3. Lee la consola, no te limites a comprobar que el comando respondió.
4. Si hay un error, corrige el archivo y vuelve a recargar.
5. Usa `/sourcechat check` para revisar advertencias.

Para actualizar el JAR, detén el servidor y reemplaza el archivo. No uses `/reload` de Bukkit/Paper para sustituir plugins.

## 8. Antes de abrir al público

- [ ] La versión de Paper y Java coincide con los requisitos.
- [ ] La consola no muestra errores de SourceChat.
- [ ] Se ejecutó `/sourcechat check` y se resolvieron las advertencias relevantes.
- [ ] Enlaces, IP, nombres, reglas y textos ficticios fueron sustituidos.
- [ ] Los módulos no utilizados están apagados.
- [ ] Los permisos se probaron con una cuenta normal, VIP, moderador y administrador.
- [ ] Se probó el chat global, local y staff con varias cuentas.
- [ ] Se probaron los filtros y se revisaron falsos positivos.
- [ ] Se probó correo, adjuntos y recuperación si SourceMail estará habilitado.
- [ ] Se probó Discord con credenciales reales, si se utilizará.
- [ ] Existe una copia de seguridad y un procedimiento de rollback.

**Importante:** pasar las pruebas automatizadas y el smoke test no sustituye las pruebas con jugadores reales, permisos reales y los plugins que tendrá tu servidor. Usa la [lista de verificación de preproducción](../PREPRODUCTION_CHECKLIST.md) como plan de staging.
