# SourceChat

**Chat, comunicación y moderación para servidores Minecraft Paper.**  
Una solución modular de Mine Source, diseñada para administradores que quieren configurar y operar el chat desde archivos claros y menús dentro del juego.

| Compatibilidad | Requisito |
|---|---|
| Servidores con certificación funcional automatizada | Paper **1.21.11**, Purpur **1.21.11**, Spigot **1.21.11** |
| Java | **21** |
| Código actual en main | **4.2.0-rc.1** (pre-release, no estable) |
| Idiomas incluidos | Español e inglés |
| Integraciones opcionales | Vault, PlaceholderAPI, LuckPerms y Discord |

La matriz automatizada ejecuta 311 pruebas unitarias y pruebas funcionales con tres clientes de laboratorio en Paper, Purpur y Spigot 1.21.11. En Paper/Purpur verifica moderación BLOCK/REPLACE, respuestas FAQ y flujos conversacionales privados, SourceMail y 16 pruebas de protección de objetos marcados: inventarios, hotbar, drag, ender chest, hoppers, drops, intercambio, interacción, daño, consumo, muerte y respawn. En Paper también se prueba que SourceMail falle cerrado cuando `players.disable-saving` está activo, el `.dat` del jugador no es válido o el directorio `playerdata` no permite escritura. El JAR de producción se valida separado del companion de pruebas, que nunca se incluye en él. El transporte saliente de Discord se prueba contra un mock HTTP local; no se usan credenciales ni servicios externos. En Spigot está disponible el backend nativo con un subconjunto de funciones; Mail, ChatBots y los filtros avanzados siguen siendo módulos Paper/Purpur. No se debe asumir paridad completa entre plataformas. La certificación de código e integridad de SourceMail está aprobada. La matriz de terminación abrupta E1–E5/C1–C6, con replay y segundo reinicio del mismo directorio, ya pasó en Paper y Purpur. La preproducción general conserva límites externos documentados: no se probó autenticación online-mode con cuentas reales, Discord E2E con credenciales reales ni soak multidiario; se amplió el corpus adversarial de normalización multilingüe y su aceptación se documenta junto con las limitaciones de cobertura lingüística en la auditoría 4.9.

> **Importante:** SourceChat es un plugin de chat. No sustituye una economía, un sistema de permisos ni un plugin proxy. Vault permite integrarse con una economía externa; por ejemplo, SourceEconomy.

## Descargar

- **[Descargar SourceChat 4.1.1 — versión estable](https://github.com/Mine-Source/Source-Chat/releases/download/build-1275/SourceChat-4.1.1.jar)**
- [Ver todas las versiones y notas de lanzamiento](https://github.com/Mine-Source/Source-Chat/releases)
- [Consultar la lista de verificación antes de producción](PREPRODUCTION_CHECKLIST.md)

## Documentación para propietarios y administradores

La documentación está organizada por tareas. Si es tu primera instalación, sigue este orden:

1. **[Instalación y puesta en marcha](docs/INSTALACION-PRODUCCION.md)** — requisitos, instalación, primer inicio, integraciones y actualización.
2. **[Configuración general](docs/CONFIGURACION.md)** — archivos YAML, idioma, chat, canales, formatos, economía y placeholders.
3. **[Módulos](docs/MODULOS.md)** — qué hace cada módulo, cómo activarlo, configurarlo y probarlo.
4. **[Menús y permisos](docs/MENUS-Y-PERMISOS.md)** — personalizar interfaces, acciones, permisos y acceso seguro.
5. **[Operación y soporte](docs/OPERACION-Y-SOPORTE.md)** — comandos, copias de seguridad, diagnóstico, mantenimiento y solución de problemas.
6. **[API pública](docs/API-PUBLICA.md)** — integrar plugins externos con los canales de SourceChat.
7. **[Pruebas de preproducción](PREPRODUCTION_CHECKLIST.md)** — criterios del laboratorio aislado de certificación antes de abrir al público.

**[Abrir el índice completo de documentación](docs/README.md)**

## ¿Qué incluye?

- Formatos de chat configurables y mensajes interactivos.
- Canales y mensajería privada.
- Moderación, filtros y protección contra spam, amenazas e intimidación; diez paquetes de vocabulario configurables.
- Anuncios programados y mensajes de entrada/salida.
- Minijuegos y funciones sociales en el chat.
- Menciones, emojis, FAQ interactivas y flujos conversacionales con variables persistentes.
- SourceMail para correo entre jugadores.
- Integración opcional con Discord.
- Sincronización de nombres, apodos y tab.
- Menús configurables y mensajes en español e inglés.
- Integración opcional con Vault y PlaceholderAPI.
- API Java pública y versionada para integraciones con canales.

Los cosméticos y la economía no se gestionan como sistemas propios de SourceChat: los cosméticos corresponden a **SourceCosmetics** y la economía se integra mediante Vault con el proveedor instalado.

## Instalación rápida

1. Descarga el JAR desde [Releases](https://github.com/Mine-Source/Source-Chat/releases).
2. Comprueba que el servidor utiliza una plataforma y versión compatibles y Java 21.
3. Detén el servidor y copia el JAR estable en la carpeta `plugins/`.
4. Inicia el servidor y espera a que SourceChat genere `plugins/SourceChat/`.
5. Revisa los archivos de configuración y cambia los textos, enlaces, reglas, recompensas y datos de demostración.
6. Concede los permisos administrativos adecuados y valida las funciones en un laboratorio aislado antes de producción.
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
- La matriz automatizada de compatibilidad valida el alcance descrito en sus pruebas; no sustituye la certificación funcional completa ni la validación de tus integraciones.

Consulta la [lista de preproducción](PREPRODUCTION_CHECKLIST.md), la [auditoría del laboratorio del Bloque 4.1](docs/audits/BLOCK_4_1_LAB_AUDIT.md), la [certificación funcional del Bloque 4.3](docs/audits/BLOCK_4_3_FUNCTIONAL_CERTIFICATION.md) y la [certificación de moderación y seguridad del Bloque 4.4](docs/audits/BLOCK_4_4_MODERATION_SECURITY.md) para conocer los criterios y límites de las pruebas.

La certificación de integraciones del Bloque 4.5 está documentada en [la auditoría de SourceMail, Discord y ChatBots](docs/audits/BLOCK_4_5_INTEGRATIONS.md). La auditoría de registros, historial, ChatSpy y persistencia del Bloque 4.6 está en [la certificación de persistencia y recuperación](docs/audits/BLOCK_4_6_PERSISTENCE_RECOVERY.md). La auditoría de rendimiento, concurrencia y estrés del Bloque 4.7 está en [la certificación de rendimiento y concurrencia](docs/audits/BLOCK_4_7_PERFORMANCE_CONCURRENCY_STRESS.md). La auditoría final 4.8, con la matriz E1–E5/C1–C6 de crash recovery e idempotencia aprobada, está en [la certificación final del Bloque 4.8](docs/audits/BLOCK_4_8_FINAL_CERTIFICATION.md). La aceptación final de preproducción de la candidata 4.2.0-rc.1, con el soak actual y los límites externos, se sigue en [la auditoría del Bloque 4.9](docs/audits/BLOCK_4_9_FINAL_ACCEPTANCE.md). El diseño del laboratorio de crash, las fronteras de corte y el hallazgo sobre confirmación de playerdata están en [la investigación del laboratorio de SourceMail](docs/audits/SOURCEMAIL_CRASH_LAB_RESEARCH.md).

## Desarrollo y contribuciones

- Código fuente: [Mine-Source/Source-Chat](https://github.com/Mine-Source/Source-Chat)
- Historial de cambios: [Releases](https://github.com/Mine-Source/Source-Chat/releases)
- Reportar un problema: [Issues](https://github.com/Mine-Source/Source-Chat/issues)

Al reportar un fallo, incluye la versión de SourceChat, versión del servidor, versión de Java, mensaje relevante de consola y pasos para reproducirlo. Oculta nombres, direcciones, UUID y credenciales privadas.

---

**Mine Source · SourceChat 4.2.0-rc.1 (código en desarrollo)**  
La última descarga estable que se conserva es 4.1.1. El candidato 4.2.0-rc.1 no debe tratarse como versión estable. La matriz de crash real e idempotencia de SourceMail ya pasó en Paper/Purpur; la candidata sigue sin publicarse hasta resolver los límites de preproducción externos documentados en la auditoría 4.8.
