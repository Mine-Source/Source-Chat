# Laboratorio de preproducción de SourceChat

El workflow `.github/workflows/preproduction-integration.yml` crea un servidor temporal Paper 1.21.11 en GitHub Actions y descarga dependencias reales. No modifica ni necesita un servidor del usuario.

## Dependencias descargadas

- Paper 1.21.11 (build estable publicada por PaperMC; SHA-256 verificado).
- LuckPerms (release compatible con Paper 1.21.11 desde Modrinth; SHA-1 verificado).
- Vault 1.7.3 (release oficial de MilkBowl/Vault).
- EssentialsX (release compatible con Paper 1.21.11; SHA-1 verificado) como proveedor real de economía para Vault.
- PlaceholderAPI (release compatible con Paper 1.21.11; SHA-1 verificado).
- SourceChat construido en el mismo job con Java 21.

Los plugins se descargan durante la ejecución, no se guardan ni redistribuyen dentro del repositorio. El workflow falla si no encuentra un release compatible o si un hash no coincide.

## Escenarios automatizados

1. Arranque y habilitación conjunta de las cinco piezas (Paper, LuckPerms, Vault, EssentialsX, PlaceholderAPI y SourceChat).
2. LuckPerms: creación de un grupo y asignación de permisos a un usuario real del servidor.
3. PlaceholderAPI: ejecución de `/papi parse` sobre la expansión `%sourcechat_language%`.
4. Vault + EssentialsX: entrega de saldo inicial, consulta desde `/coins`, pago con `/pay` y verificación del saldo recibido.
5. Multijugador: ocho clientes Minecraft offline-mode con Mineflayer, dos perfiles de permisos y seis emisores de chat.
6. Permisos de moderación: un jugador sin `sourcechat.filter.stats` no debe obtener estadísticas; el usuario al que LuckPerms concede el permiso sí debe poder consultarlas.
7. Carga: cinco minutos de mensajes sintéticos benignos en español e inglés, con una cadencia por cliente que respeta el cooldown configurado.
8. Evidencia: logs de Paper, señales de estabilidad, once muestras de heap Java espaciadas 30 segundos, muestras de TPS/MSPT de Paper y resumen de clientes/mensajes como artefacto descargable.

## Discord

El repositorio no contiene tokens ni webhooks. Si se configura `SOURCECHAT_DISCORD_WEBHOOK`, el laboratorio activa el envío saliente. Si se configuran `SOURCECHAT_DISCORD_TOKEN` y `SOURCECHAT_DISCORD_CHANNEL_ID`, activa el Gateway y verifica que Discord autentique y conecte el bot al canal. El token se lee solo desde una variable de entorno y nunca se escribe en config.yml. Para el Gateway hay que habilitar Message Content Intent en el portal de Discord. Sin esos secretos, las pruebas reales correspondientes se marcan como omitidas. Las pruebas unitarias existentes cubren validación de URLs, escaping, limitación entrante y política de `Retry-After`; no equivalen a validar el Gateway con un bot real.

Nunca subas tokens a archivos, commits, issues ni logs. Configura los secretos desde Settings → Secrets and variables → Actions. La conexión Gateway valida autenticación e intents; no envía un mensaje entrante desde una segunda cuenta ni certifica el flujo de mensajes de una comunidad.

## Límites y honestidad de resultados

- La carga sintética de cinco minutos no reproduce el comportamiento de una comunidad real ni sustituye un benchmark de horas/días con Spark. Las muestras de heap y MSPT permiten observar tendencias durante esa ventana, pero no certifican estabilidad prolongada.
- El corpus benigno sirve para detectar fallos groseros y regresiones, no para aprobar falsos positivos/negativos de vocabularios multilingües. No se usan insultos ni amenazas reales en la prueba de carga.
- Las transiciones de escrow de SourceMail tienen pruebas deterministas de cada estado y ventana de recuperación. Los snapshots de mail.yml escriben el temporal mediante FileChannel y fuerzan su contenido antes del reemplazo; el fsync del directorio se intenta cuando la plataforma lo permite. Este laboratorio no mata la JVM exactamente entre cada escritura del inventario y cada fsync; para esa prueba destructiva se necesita un harness de inyección de fallos en la capa de persistencia, que no debe improvisarse manipulando el inventario de un servidor en ejecución.
- Las pruebas automatizadas también fuerzan un fallo antes del reemplazo (ruta temporal ocupada por un directorio) y verifican que el snapshot anterior permanece intacto; otra prueba comprueba que un payload UTF-8 con acentos, cirílico y emoji se escribe completo. Son pruebas de fallo de E/S en el límite del archivo, no equivalen a `SIGKILL`, pérdida de energía ni a una transacción real de inventario Bukkit.
- Se añadió un harness de proceso hijo que ejecuta `Runtime.halt` sin shutdown hooks en tres fronteras de persistencia: durante una escritura temporal parcial, después de forzar el temporal y antes del reemplazo, y después del reemplazo atómico y antes del fsync del directorio. La regresión verifica que una caída durante la escritura o antes del reemplazo conserva el snapshot anterior, y que una caída posterior al reemplazo deja el snapshot nuevo completo. Esto simula terminación abrupta de la JVM en esos puntos, pero no reproduce pérdida de energía, cachés del dispositivo, fallos del sistema de archivos ni cada ventana de mutación del inventario Bukkit.
- Las credenciales reales de Discord, la configuración exacta del servidor final y la evaluación humana del filtro siguen siendo datos externos que el repositorio no puede inventar.
- Un workflow verde demuestra únicamente los escenarios descritos aquí. No significa que SourceChat esté certificado para producción.

## Ejecución

Se ejecuta automáticamente al subir commits a `feature/**` y puede lanzarse manualmente desde Actions. Cada ejecución conserva un artefacto `sourcechat-preproduction-lab` durante 14 días.
