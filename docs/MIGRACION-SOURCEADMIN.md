# Separación de responsabilidades: SourceChat 4.2.0-rc.1 y SourceAdmin 1.1.0-rc.1

Esta migración separa las herramientas administrativas de las funciones sociales y de comunicación. Los dos plugins son independientes: **SourceChat no necesita SourceAdmin para iniciar ni para operar sus funciones propias**. Instala SourceAdmin únicamente si quieres sus herramientas administrativas.

## Propiedad de funciones y comandos

| Función | Propietario actual |
|---|---|
| Chat público, formatos, canales, filtros y menciones | SourceChat |
| Mensajes privados, conversaciones y preferencias sociales | SourceChat |
| SourceMail y su API pública | SourceChat |
| Silencio local del chat y por canal | SourceChat (`/chatmute`, `/chatunmute`, `/channelmute`, `/channelunmute`) |
| Economía, saldos y pagos | SourceEconomy (`/balance`, `/pay`, `/mailbox`); SourceChat solo consume Vault opcionalmente para recompensas de chatgames |
| Utilidades generales y reglas del servidor | SourceCore (`/ping`, `/rules`); SourceChat no registra comandos duplicados |
| HelpOP, reportes y sugerencias | SourceAdmin |
| Chat privado del staff y herramientas de staff | SourceAdmin |
| Sanciones globales (ban, mute, kick, warn, etc.) | Plugin especializado elegido por el servidor |

SourceChat ya no registra `/helpop`, `/staffchat`, `/mute` ni `/unmute`. SourceAdmin no registra comandos globales de sanciones ni mantiene un backend nativo de sanciones. Su GUI de sanciones es una integración opcional con LiteBans y está desactivada por defecto; otros proveedores requieren adaptadores compatibles.

## Independencia e integración

- SourceChat funciona sin SourceAdmin, SourceCore ni otros plugins Source.
- SourceAdmin funciona sin SourceChat, SourceCore ni otros plugins Source.
- Ninguno lee permisos internos del otro ni utiliza un marcador compartido de mute.
- SourceChat no consulta `sourceadmin.muted` y no asume que existe un proveedor global de sanciones.
- Un plugin de sanciones externo conserva su propio enforcement, persistencia, comandos, permisos e historial. SourceChat no garantiza que sus sanciones bloqueen mensajes privados o SourceMail hasta que exista una integración oficial con ese proveedor.
- `/chatmute` y `/chatunmute` son silencios locales de SourceChat, no sanciones globales. En Paper/Purpur bloquean el chat público y los mensajes privados; también impiden enviar SourceMail cuando `mail.block-muted-senders: true`. En el backend nativo Spigot bloquean el chat público; los mensajes privados y SourceMail no forman parte de ese backend.
- Los comandos globales `/mute` y `/unmute` no existen en SourceChat. El estado de `/chatmute` se conserva internamente en el perfil del jugador (`data.yml`, vencimiento y motivo); `/chatunmute` lo elimina. Los silencios por canal se guardan por separado. No se comparte este estado con SourceAdmin ni con el proveedor global de sanciones.
- SourceChat ya no incluye canales administrativos `admin` o `staff` como valores predeterminados. Los nombres `admin` y `staff` siguen siendo IDs válidos para canales personalizados: SourceChat no los reserva ni los bloquea. Si el servidor conserva esos canales en sus propios archivos, se cargarán como canales configurados por el administrador; bórralos manualmente si ya no los necesitas.

## Permisos relevantes

- `sourcechat.mod`: herramientas locales de moderación del chat.
- `sourcechat.mail.use`: uso de SourceMail.
- `sourceadmin.helpop` y `sourceadmin.helpop.manage`: creación y administración de HelpOP.
- `sourceadmin.report` y `sourceadmin.report.manage`: reportes.
- `sourceadmin.staff.chat`: chat privado del staff.

Los permisos de un proveedor externo de sanciones deben configurarse en ese proveedor. No se traducen ni se heredan automáticamente desde SourceAdmin o SourceChat.

## Actualización segura

1. Haz una copia de `plugins/SourceChat/` y de los datos de los demás plugins.
2. Detén el servidor por completo.
3. Instala SourceChat `4.2.0-rc.1`.
4. Instala SourceAdmin `1.1.0-rc.1` solo si necesitas sus herramientas administrativas.
5. Inicia el servidor y comprueba que cada plugin funciona por separado.
6. Configura por separado los permisos de SourceChat, SourceAdmin y del proveedor de sanciones.
7. Prueba `/chatmute` y `/chatunmute`; prueba las herramientas administrativas solo si SourceAdmin está instalado.

No borres la carpeta de datos de SourceChat para actualizar.


## Compatibilidad de comandos con los demás plugins Source

SourceChat no registra `/coins`, `/pay`, `/mailbox`, `/ping` ni `/rules`. Esos comandos pertenecen al dominio de economía (SourceEconomy) y utilidades generales (SourceCore). SourceChat conserva su puente Vault opcional únicamente para recompensas de sus juegos de chat; no mantiene saldos ni exige que SourceEconomy esté instalado.
