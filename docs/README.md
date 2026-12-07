# Documentación de SourceChat

Bienvenido a la documentación para propietarios y administradores de servidores. Está escrita para configurar SourceChat sin programar, con ejemplos que puedes adaptar y advertencias para evitar errores en producción.

> **Versión documentada:** SourceChat 4.1.1 · Paper 1.21.11 · Java 21.  
> Si utilizas otra versión, revisa las notas de esa versión antes de copiar configuraciones.

## Empieza aquí

1. [Instalación y puesta en producción](INSTALACION-PRODUCCION.md) — requisitos, instalación, primer arranque y lista de tareas antes de abrir el servidor.
2. [Configuración general](CONFIGURACION.md) — idioma, chat, canales, economía, nombres, placeholders y ajustes principales.
3. [Módulos](MODULOS.md) — anuncios, bienvenida, filtros, minijuegos, correo, Discord, tokens, menciones y respuestas automáticas.
4. [Menús y permisos](MENUS-Y-PERMISOS.md) — personalizar interfaces, botones, acciones, rangos y seguridad.
5. [Operación y solución de problemas](OPERACION-Y-SOPORTE.md) — comandos, copias de seguridad, actualizaciones, diagnóstico y recuperación.

## Documentación de referencia

- [README completo](../README.md): referencia extensa de funciones, comandos, permisos, ejemplos y límites conocidos.
- [Lista de verificación de preproducción](../PREPRODUCTION_CHECKLIST.md): pruebas técnicas que deben ejecutarse en un servidor de staging antes de certificar una instalación real.
- [Changelog](../CHANGELOG.md): cambios por versión.

## Una regla importante

Los ejemplos usan nombres, direcciones y textos ficticios. Sustituye IP, enlaces, reglas, nombres de mundos, recompensas, credenciales y mensajes por los datos reales de tu comunidad. No publiques tokens de Discord, claves ni datos privados.

## Cómo leer esta documentación

- **Configuración**: opción que se cambia en un archivo YAML.
- **Comando**: acción que se ejecuta en el juego o consola.
- **Permiso**: autorización que se asigna con LuckPerms u otro gestor.
- **Módulo**: subsistema que puede activarse o desactivarse.
- Los ejemplos son fragmentos: conserva la sangría y colócalos dentro de la sección indicada; no reemplaces todo el archivo por un fragmento pequeño.
