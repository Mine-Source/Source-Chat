# Separación de responsabilidades: SourceChat 4.2.0-rc.1 y SourceAdmin 1.1.0-rc.1

Esta migración separa las herramientas administrativas de las funciones sociales y de comunicación. Los dos plugins son independientes: **SourceChat no necesita SourceAdmin para iniciar ni para operar sus funciones propias**. Instala SourceAdmin únicamente si quieres sus herramientas administrativas.

## Propiedad de funciones y comandos

| Función | Propietario actual |
|---|---|
| Chat público, formatos, canales, filtros y menciones | SourceChat |
| Mensajes privados, conversaciones y preferencias sociales | SourceChat |
| SourceMail y su API pública | SourceChat |
| Silencio local del chat y por canal | SourceChat (`/chatmute`, `/chatunmute`, `/channelmute`, `/channelunmute`) |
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
- `/chatmute` es exclusivamente local a SourceChat. Bloquea el chat público, mensajes privados y SourceMail según la configuración local `mail.block-muted-senders`; no equivale a un ban/mute global del servidor.

## Permisos relevantes

- `sourcechat.mod`: herramientas locales de moderación del chat.
- `sourcechat.mail.use`: uso de SourceMail.
- `sourceadmin.helpop` y `sourceadmin.helpop.manage`: creación y administración de HelpOP.
- `sourceadmin.report` y `sourceadmin.report.manage`: reportes.
- `sourceadmin.staff.chat`: chat privado del staff.

Los permisos de un proveedor externo de sanciones deben configurarse en ese proveedor. No se traducen ni se heredan automáticamente desde SourceAdmin o SourceChat.

## Canales antiguos

SourceChat ignora los canales llamados `admin` o `staff`, tanto si aparecen en `config.yml` como si existe un archivo `channels/admin.yml` o `channels/staff.yml`. Los archivos no se borran: se conservan para que puedas revisarlos o respaldarlos antes de eliminarlos manualmente.

## Actualización segura

1. Haz una copia de `plugins/SourceChat/` y de los datos de los demás plugins.
2. Detén el servidor por completo.
3. Instala SourceChat `4.2.0-rc.1`.
4. Instala SourceAdmin `1.1.0-rc.1` solo si necesitas sus herramientas administrativas.
5. Inicia el servidor y comprueba que cada plugin funciona por separado.
6. Configura por separado los permisos de SourceChat, SourceAdmin y del proveedor de sanciones.
7. Prueba `/chatmute` y `/chatunmute`; prueba las herramientas administrativas solo si SourceAdmin está instalado.

No borres la carpeta de datos de SourceChat para actualizar.
