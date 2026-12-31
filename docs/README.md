# Centro de documentación de SourceChat

**Guías de usuario y administración para SourceChat 4.2.0-rc.1 · Paper 1.21.11 · Java 21**

Esta documentación está dirigida a propietarios y administradores de servidores. No necesitas programar: cada guía indica dónde se configura una función, qué significa cada ajuste importante, muestra ejemplos y advierte qué debes comprobar antes de producción.

## Ruta recomendada

| Paso | Guía | Cuándo usarla |
|---|---|---|
| 0 | [Migración de administración a SourceAdmin](MIGRACION-SOURCEADMIN.md) | Si actualizas desde una versión anterior o utilizas HelpOP, staff chat y sanciones globales. |
| 1 | [Instalación y preparación para producción](INSTALACION-PRODUCCION.md) | Antes de instalar o actualizar el plugin. |
| 2 | [Configuración general](CONFIGURACION.md) | Para adaptar el chat, idioma, canales y comportamiento general. |
| 3 | [Módulos](MODULOS.md) | Para activar y configurar cada sistema de SourceChat. |
| 4 | [Menús y permisos](MENUS-Y-PERMISOS.md) | Para diseñar interfaces y decidir qué puede hacer cada rango. |
| 5 | [Operación y soporte](OPERACION-Y-SOPORTE.md) | Para administrar, mantener, diagnosticar y recuperar el plugin. |
| 6 | [ChatBots y privacidad de Discord](CHATBOTS-DISCORD.md) | Para configurar respuestas FAQ con botones y evitar filtraciones de canales privados. |
| 7 | [API pública](API-PUBLICA.md) | Integrar otros plugins con los canales de SourceChat. |
| 8 | [Checklist de preproducción](../PREPRODUCTION_CHECKLIST.md) | Antes de abrir el servidor a jugadores reales. |

## Referencias del proyecto

- [README principal](../README.md): resumen del producto, descarga, instalación rápida y acceso a las guías. Es la portada, no una segunda guía extensa.
- [Configuración predeterminada del plugin](../src/main/resources/config.yml): referencia exacta de las opciones generales que distribuye esta versión.
- [Recursos de menús](../src/main/resources/menus/): archivos predeterminados de cada interfaz.
- [CHANGELOG](../CHANGELOG.md): cambios por versión.
- [Releases](https://github.com/Mine-Source/Source-Chat/releases): JAR y notas de publicación.

## Cómo utilizar los ejemplos

- Los fragmentos YAML son ejemplos parciales: colócalos dentro de la sección indicada y conserva la sangría.
- Los nombres, dominios, mensajes, recompensas y credenciales de ejemplo deben sustituirse por los de tu servidor.
- No copies tokens, contraseñas ni secretos en repositorios públicos.
- Haz una copia de seguridad antes de editar archivos.
- Después de cambiar configuración, utiliza `/sourcechat reload` cuando la guía indique que ese archivo admite recarga. Para actualizar el JAR, detén y reinicia el servidor.

## Alcance y honestidad de las pruebas

La documentación explica cómo configurar el plugin, pero no certifica por sí sola una instalación concreta. La CI y las pruebas automatizadas no sustituyen las pruebas de integración con tus plugins, las comprobaciones con permisos reales ni las pruebas con jugadores simultáneos. Completa siempre el checklist de staging antes de producción.

Si encuentras una instrucción que no coincide con los archivos de la versión instalada, informa la versión exacta de SourceChat y abre un [Issue](https://github.com/Mine-Source/Source-Chat/issues) con el archivo y la sección afectados.
