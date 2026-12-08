# Migración a SourceChat 4.2.0-rc.1 + SourceAdmin 1.1.0-rc.1

Esta versión separa las responsabilidades administrativas del sistema de chat. Para usar las funciones transferidas, instala ambos plugins en el mismo servidor Paper.

## Qué cambió

| Función | Antes | Ahora |
|---|---|---|
| Solicitar ayuda al staff | SourceChat `/helpop` | SourceAdmin `/helpop` |
| Chat privado del staff | SourceChat `/staffchat` y canal `admin`/`staff` | SourceAdmin `/staffchat` |
| Sanción global de mute | SourceChat `/mute` y `/unmute` | SourceAdmin `/mute` y `/unmute` |
| Silencio local de comunicaciones de SourceChat | No estaba separado | SourceChat `/chatmute` y `/chatunmute` |
| Silencio por canal | SourceChat `/channelmute` y `/channelunmute` | Sigue en SourceChat |

`/chatmute` solo afecta las comunicaciones gestionadas por SourceChat. No reemplaza una sanción global. Cuando está activo el proveedor nativo de SourceAdmin, aplica el permiso temporal interno `sourceadmin.muted`: SourceChat lo comprueba en chat público, mensajes privados, conversaciones y SourceMail (incluidas rutas API para remitentes conectados). El bloqueo de comandos de SourceAdmin sigue siendo una segunda barrera. Si SourceAdmin detecta LiteBans, AdvancedBan o LibertyBans, desactiva el proveedor nativo para evitar conflictos; todavía no hay adaptador API, así que usa el proveedor externo y no des por garantizado el bloqueo de comandos privados de SourceChat.

## Permisos principales

- `sourceadmin.helpop`: permite crear solicitudes HelpOP.
- `sourceadmin.helpop.manage`: permite al staff reclamar, responder y administrar solicitudes.
- `sourceadmin.staff.chat`: permite usar el chat privado de staff.
- `sourceadmin.punishments.mute`: permite aplicar mute y tempmute global.
- `sourceadmin.punishments.unmute`: permite retirar el mute global.
- `sourceadmin.report`: permite crear reportes.
- `sourceadmin.report.manage`: permite administrar reportes.
- `sourcechat.mod`: permite las herramientas locales de moderación del chat, incluido `/chatmute` y `/chatunmute`.

SourceChat conserva `sourcechat.staffchat` como permiso heredado para la lista pública `/staff`; ya no habilita un canal de staff.

Los permisos `sourceadmin.punishments.*` solo controlan el proveedor nativo de SourceAdmin. Si hay un proveedor externo instalado, configura sus propios permisos; SourceAdmin todavía no traduce permisos ni acciones entre proveedores.

## Canales antiguos

En instalaciones actualizadas, SourceChat ignora los canales llamados `admin` o `staff`, tanto si aparecen en `config.yml` como si existe un archivo `channels/admin.yml` o `channels/staff.yml`. Los archivos no se borran: se conservan para que puedas revisarlos o hacer una copia antes de eliminarlos manualmente.

## Actualización segura

1. Haz una copia de `plugins/SourceChat/` y `plugins/SourceAdmin/`.
2. Detén el servidor por completo.
3. Instala SourceAdmin `1.1.0-rc.1` y SourceChat `4.2.0-rc.1`.
4. Inicia el servidor y comprueba que ambos plugins se habiliten sin errores.
5. Asigna los permisos de SourceAdmin a los grupos de staff.
6. Prueba `/helpop`, `/staffchat`, `/mute`, `/unmute`, `/chatmute` y `/chatunmute` con una cuenta de prueba.
7. Verifica que un jugador con mute global no pueda usar `/msg`, `/m`, `/r`, `/conv`, `/mail`, `/correo` ni `/mailbox`.

No borres la carpeta de datos de SourceChat para actualizar.
