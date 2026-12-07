# Operación, actualizaciones y solución de problemas

## 1. Comandos de administración

| Comando | Función |
|---|---|
| `/sourcechat` | Menú principal |
| `/sourcechat admin` | Panel de administración |
| `/sourcechat info` | Información y estado |
| `/sourcechat reload` | Recargar configuración |
| `/sourcechat check` | Autocomprobación de configuración |
| `/sourcechat module <nombre> on|off|toggle` | Control de módulos |
| `/sourcechat menus` | Listar menús |
| `/sourcechat menu <nombre>` | Abrir menú |
| `/sourcechat motd list` | Listar perfiles MOTD |
| `/sourcechat motd preview [perfil]` | Previsualizar bienvenida |
| `/sourcechat filter gui` | Panel gráfico de filtros |

Los comandos administrativos requieren los permisos correspondientes. En consola, omite la barra inicial si tu panel lo requiere.

## 2. Actualizar SourceChat

1. Lee el changelog de la nueva versión.
2. Haz copia de seguridad de `plugins/SourceChat/` y datos del servidor.
3. Detén Paper correctamente.
4. Guarda el JAR actual en una ubicación de rollback.
5. Sustituye el JAR por la nueva versión.
6. Inicia el servidor y revisa la consola.
7. Ejecuta `/sourcechat check`.
8. Prueba chat, menús, permisos e integraciones.
9. Conserva la copia hasta completar la validación.

Las configuraciones nuevas se migran según el esquema de versión. Los archivos personalizados de menús y anuncios no se deben asumir sobrescritos automáticamente. Lee las notas de actualización y compara los archivos nuevos antes de adoptar diseños de fábrica.

## 3. Copias de seguridad

Antes de actualizar o cambiar configuraciones importantes, respalda:

- `plugins/SourceChat/`
- Datos de jugadores del servidor.
- Archivos de configuración de plugins integrados (LuckPerms, Vault provider, Discord bridge, etc.).
- El JAR anterior y su versión.

No edites archivos de datos mientras el servidor está ejecutándose, especialmente `mail.yml` y los archivos de perfiles. Usa el mecanismo del plugin y detén el servidor para restaurar una copia.

## 4. Diagnóstico paso a paso

### El plugin no carga

- Comprueba que estás usando Paper 1.21.11 y Java 21.
- Confirma que el JAR está en `plugins/`.
- Lee el primer error de SourceChat en la consola.
- Comprueba que no hay una segunda copia del JAR con otra versión.
- No uses Spigot puro.

### Los cambios no aparecen

- Confirma que guardaste el archivo correcto.
- Ejecuta `/sourcechat reload`.
- Lee la consola por si hay errores YAML.
- Ejecuta `/sourcechat check`.
- Comprueba que el módulo relacionado está activo.

### Un menú no aparece o un botón no funciona

- Comprueba el nombre del archivo y del menú.
- Revisa `enabled`, `view-permission`, `click-permission` y `conditions`.
- Comprueba que el slot existe en el tamaño del inventario.
- Comprueba que el botón tiene `actions`.
- Revisa que el módulo requerido está habilitado.

### Un filtro bloquea mensajes legítimos

- Ejecuta `/sourcechat filter test <texto>`.
- Revisa el archivo del módulo correspondiente.
- Añade excepciones precisas; no desactives todo el sistema para corregir una regla.
- Prueba con mensajes reales de tu comunidad antes de sancionar automáticamente.

### Discord no recibe mensajes

- Confirma que `modules.discord: true`.
- Revisa la URL del webhook y el canal configurado.
- Comprueba que el evento `chat` está habilitado.
- Verifica que el webhook sigue activo en Discord.
- No compartas la URL en capturas ni logs públicos.

### PlaceholderAPI no muestra variables

- Confirma que PlaceholderAPI está instalado.
- Ejecuta `/papi reload`.
- Comprueba el identificador `sourcechat` y la variable exacta.
- Reinicia el servidor si la expansión quedó en un estado inconsistente.

### SourceMail no entrega o no adjunta un objeto

- Comprueba `sourcechat.mail.use` y `sourcechat.mail.attach`.
- Comprueba límites, cooldown y espacio disponible.
- Revisa errores de persistencia en consola.
- No borres ni edites `mail.yml` manualmente mientras el servidor está encendido.
- Conserva los logs y el archivo de datos para investigar.

## 5. Seguridad operacional

- No compartas tokens de Discord, URLs de webhook ni archivos con secretos.
- No concedas permisos administrativos a grupos generales.
- No actives `allow-console-actions` sin revisar cada acción.
- No habilites SocialSpy de contenido salvo que exista una necesidad legítima y una política de privacidad clara.
- No actives `command-mode: allowlist` hasta haber probado todos los comandos necesarios.
- Mantén el JAR actualizado y conserva copias de seguridad.
- No utilices el servidor de producción para experimentar con fallos de escritura o transacciones.

## 6. Rendimiento

Desactiva módulos que no utilices. Mide el impacto con la carga real del servidor y las reglas que vayas a habilitar. La percepción de rendimiento en una instalación vacía no sustituye una prueba con jugadores conectados.

Para pruebas de carga, registra MSPT/TPS, uso de CPU, memoria y actividad de disco antes y después de activar filtros y módulos. La lista técnica de staging está en [PREPRODUCTION_CHECKLIST.md](../PREPRODUCTION_CHECKLIST.md).

## 7. Reportar un problema

Incluye:

1. Versión exacta de SourceChat.
2. Versión de Paper y Java.
3. Plugins relacionados y sus versiones.
4. Pasos para reproducir el problema.
5. Resultado esperado y resultado real.
6. Fragmento relevante de consola, con tokens, IP privadas y datos personales ocultos.
7. Archivo de configuración mínimo que reproduce el problema, sin secretos.

No publiques `SOURCECHAT_DISCORD_TOKEN`, URLs de webhook, contraseñas ni datos privados de jugadores.
