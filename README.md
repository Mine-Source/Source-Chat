# SourceChat

**Chat, comunicación y moderación para servidores Minecraft Paper.**  
Una solución modular de Mine Source, diseñada para administradores que quieren configurar y operar el chat desde archivos claros y menús dentro del juego.

| Compatibilidad | Requisito |
|---|---|
| Servidor | Paper **1.21.11** |
| Java | **21** |
| Versión documentada | **4.2.0-rc.1** |
| Idiomas incluidos | Español e inglés |
| Integraciones opcionales | Vault, PlaceholderAPI, LuckPerms y Discord |

> **Importante:** SourceChat es un plugin de chat. No sustituye una economía, un sistema de permisos ni un plugin proxy. Vault permite integrarse con una economía externa; por ejemplo, SourceEconomy.

## Descargar

- **[Consultar compilaciones verificadas en GitHub Actions](https://github.com/Mine-Source/Source-Chat/actions/workflows/build.yml)**
- [Ver todas las versiones y notas de lanzamiento](https://github.com/Mine-Source/Source-Chat/releases)
- [Consultar la lista de verificación antes de producción](PREPRODUCTION_CHECKLIST.md)

## Documentación para propietarios y administradores

La documentación está organizada por tareas. Si es tu primera instalación, sigue este orden:

1. **[Instalación y puesta en marcha](docs/INSTALACION-PRODUCCION.md)** — requisitos, instalación, primer inicio, integraciones y actualización.
2. **[Configuración general](docs/CONFIGURACION.md)** — archivos YAML, idioma, chat, canales, formatos, economía y placeholders.
3. **[Módulos](docs/MODULOS.md)** — qué hace cada módulo, cómo activarlo, configurarlo y probarlo.
4. **[Menús y permisos](docs/MENUS-Y-PERMISOS.md)** — personalizar interfaces, acciones, permisos y acceso seguro.
5. **[Operación y soporte](docs/OPERACION-Y-SOPORTE.md)** — comandos, copias de seguridad, diagnóstico, mantenimiento y solución de problemas.
6. **[Pruebas de preproducción](PREPRODUCTION_CHECKLIST.md)** — verificaciones que deben realizarse en un servidor de staging antes de abrir al público.

**[Abrir el índice completo de documentación](docs/README.md)**

## ¿Qué incluye?

- Formatos de chat configurables y mensajes interactivos.
- Canales y mensajería privada.
- Moderación local del sistema de chat, filtros y protección contra spam.
- Anuncios programados y mensajes de entrada/salida.
- Minijuegos y funciones sociales en el chat.
- Menciones, emojis y respuestas automáticas.
- SourceMail para correo entre jugadores.
- Integración opcional con Discord.
- Sincronización de nombres, apodos y tab.
- Menús configurables y mensajes en español e inglés.
- Integración opcional con Vault y PlaceholderAPI.

**Límite con SourceAdmin:** HelpOP, reportes y chat privado del staff son herramientas administrativas que se trasladaron a SourceAdmin. SourceChat no depende de SourceAdmin: sus funciones de chat, canales, mensajes privados, SourceMail, filtros y moderación local siguen funcionando si SourceAdmin no está instalado. SourceChat no registra `/helpop`, `/staffchat`, `/mute` ni `/unmute`. Las sanciones globales pertenecen al plugin especializado que el administrador elija; todavía no existe un adaptador universal que sincronice el estado de esos proveedores con los mensajes privados o SourceMail. `/chatmute` y `/chatunmute` solo controlan las comunicaciones locales de SourceChat.

Los cosméticos y la economía no se gestionan como sistemas propios de SourceChat: los cosméticos corresponden a **SourceCosmetics** y la economía se integra mediante Vault con el proveedor instalado.

## Instalación rápida

1. Descarga el artefacto `SourceChat` de una ejecución exitosa de [GitHub Actions](https://github.com/Mine-Source/Source-Chat/actions/workflows/build.yml). Para una versión estable, usa [Releases](https://github.com/Mine-Source/Source-Chat/releases).
2. Comprueba que el servidor utiliza Paper 1.21.11 y Java 21. Para compilar desde código fuente necesitas JDK 21 o superior y Maven 3.9.6 o superior.
3. Copia `SourceChat-4.2.0-rc.1.jar` en `plugins/`.
4. Inicia el servidor y espera a que SourceChat genere `plugins/SourceChat/`.
5. Revisa los archivos de configuración y cambia los textos, enlaces, reglas, recompensas y datos de demostración.
6. Concede los permisos administrativos adecuados y prueba las funciones en un servidor de staging.
7. Cuando termines de editar la configuración, usa `/sourcechat reload`. Para instalar o actualizar el JAR, reinicia el servidor.

No copies una configuración de demostración directamente a producción. Configura primero los permisos, canales, filtros, anuncios, integraciones y políticas de privacidad de tu comunidad.

## Integraciones

| Integración | ¿Es obligatoria? | Uso |
|---|---:|---|
| Vault | No | Conectar SourceChat con el proveedor de economía del servidor. |
| PlaceholderAPI | No | Resolver placeholders de otros plugins. |
| LuckPerms | No | Administrar permisos y grupos (se recomienda un gestor de permisos). |
| Discord | No | Requiere configurar el webhook o las credenciales del bot, según el modo utilizado. |
| SourceCosmetics | No | Mostrar el acceso a cosméticos cuando el plugin está instalado. |

La presencia de una integración no significa que esté configurada automáticamente. Sigue la guía de instalación y la guía específica del módulo antes de habilitarla para jugadores.

## Comandos de inicio

| Comando | Propósito |
|---|---|
| `/sourcechat` | Abrir el menú principal. |
| `/sourcechat admin` | Abrir el panel administrativo, si tienes permiso. |
| `/sourcechat reload` | Recargar la configuración. |
| `/sourcechat info` | Consultar información del plugin. |

La disponibilidad de subcomandos depende de los permisos asignados. Consulta [Menús y permisos](docs/MENUS-Y-PERMISOS.md) y [Operación y soporte](docs/OPERACION-Y-SOPORTE.md) antes de otorgar permisos administrativos.

## Seguridad y operación

- Haz una copia de seguridad de `plugins/SourceChat/` antes de actualizar o cambiar archivos.
- No publiques tokens, secretos de Discord ni datos privados.
- Prueba permisos, menús, filtros, correo y acciones de consola con cuentas de prueba.
- No uses `/reload` de Bukkit para actualizar plugins; reemplaza el JAR con el servidor detenido y vuelve a iniciarlo.
- La comprobación automatizada de CI no sustituye las pruebas con jugadores reales ni la validación de tus integraciones.

Consulta la [guía de migración a SourceAdmin](docs/MIGRACION-SOURCEADMIN.md) para conocer los comandos y permisos que cambiaron. Revisa también la [lista de preproducción](PREPRODUCTION_CHECKLIST.md) para las pruebas que siguen requiriendo un servidor real.

## Desarrollo y contribuciones

- Código fuente: [Mine-Source/Source-Chat](https://github.com/Mine-Source/Source-Chat)
- Historial de cambios: [Releases](https://github.com/Mine-Source/Source-Chat/releases)
- Reportar un problema: [Issues](https://github.com/Mine-Source/Source-Chat/issues)

Al reportar un fallo, incluye la versión de SourceChat, versión de Paper, versión de Java, mensaje relevante de consola y pasos para reproducirlo. Oculta nombres, direcciones, UUID y credenciales privadas.

---

**Mine Source · SourceChat 4.2.0-rc.1 (preproducción)**  
La documentación describe la versión indicada en esta página. Si tu JAR pertenece a otra versión, utiliza la documentación y notas de esa versión.


El puente Vault revalida el proveedor y el classloader de Vault antes de cada operación. Si Source-Economy u otro proveedor se recarga o se sustituye, SourceChat deja de usar la referencia anterior y vuelve a resolver el servicio; si Vault no está disponible, las recompensas monetarias se degradan sin bloquear el chat.


### Comandos y economía del ecosistema

SourceChat no registra /coins, /pay, /mailbox, /ping ni /rules. SourceEconomy posee los comandos de saldo/pago/buzón; SourceCore posee ping y reglas. SourceChat mantiene únicamente un consumidor Vault opcional para recompensas de chatgames, sin saldo local ni dependencia de esos plugins.
