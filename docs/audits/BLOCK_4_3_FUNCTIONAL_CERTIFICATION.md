# SourceChat — certificación funcional (Bloque 4.3)

**Estado:** completada  
**Fecha:** 2 de enero de 2027  
**Commit de código validado:** `ea05599d45d12f84a613535425c295c330f1c5fb`  
**Versión del plugin:** `4.2.0-rc.1`  
**Plataformas:** Paper, Purpur y Spigot 1.21.11  
**Toolchain:** Java 21 · Maven · Mineflayer 4.35.0  
**Release estable preservada:** `4.1.1`

## 1. Resultado de CI

- [Functional certification — run 15](https://github.com/Mine-Source/Source-Chat/actions/runs/53270120235): **success**.
- [Build & Release — run 2293](https://github.com/Mine-Source/Source-Chat/actions/runs/53270120224): **success**.
- Maven `verify`: **266 pruebas, 0 fallos, 0 errores, 0 omitidas**.
- Los tres trabajos de servidor completaron correctamente con jugadores de prueba conectados.
- La compilación del servidor Spigot 1.21.11 mediante BuildTools completó correctamente.

## 2. Pruebas funcionales con jugadores

Cada servidor se inició en un entorno aislado de GitHub Actions, en modo offline, con tres clientes Mineflayer: administrador, jugador sin privilegios y observador.

| Función | Paper | Purpur | Spigot |
|---|---:|---:|---:|
| Arranque del backend correcto | Sí | Sí | Sí |
| Tres jugadores conectados | Sí | Sí | Sí |
| Menú gráfico abierto | Sí | Sí | Sí |
| Entrega en canal local | Sí | Sí | Sí |
| Difusión en canal global | Sí | Sí | Sí |
| Comando administrativo permitido al operador | Sí | Sí | No aplica al comando nativo limitado |
| Comando administrativo denegado al jugador sin permisos | Sí | Sí | No aplica al comando nativo limitado |
| Preferencia de perfil | Idioma inglés | Idioma inglés | Visibilidad del chat |
| Preferencia conservada tras reconexión | Sí | Sí | Sí |
| Preferencia serializada al apagar | Sí | Sí | Sí |

Detalles verificados:
- Paper/Purpur: `/sourcechat info` permitió acceso al operador y denegó el mismo comando al jugador normal.
- Paper/Purpur: `/sourcechat menu` abrió el menú de SourceChat (81 slots).
- Spigot: `/sourcechat menu` abrió el menú nativo (72 slots).
- Los tres backends entregaron mensajes entre clientes en canales local y global.
- Spigot: desactivar la visibilidad del chat impidió que el observador recibiera el mensaje; al reactivarla, la entrega se restauró.
- Paper/Purpur: cambiar el idioma a inglés se conservó tras salir y volver a entrar.
- Al apagar el servidor, se verificó en `plugins/SourceChat/data.yml` la escritura de `lang: en` en Paper/Purpur y `chat: false` en Spigot.

La API de Mineflayer usada para el laboratorio se fijó en 4.35.0, versión que incorpora soporte para Minecraft 1.21.11 (véase el historial oficial de Mineflayer: https://github.com/PrismarineJS/mineflayer/blob/master/docs/history.md).

## 3. Defectos encontrados y corregidos

La prueba funcional nativa de Spigot descubrió una excepción en `Logs.onCommand`: `Logs.isExcludedCommand` invocaba `Filters.commandRoot`, que pertenece al módulo Paper/Adventure. Esto producía `Could not pass event PlayerCommandPreprocessEvent` en Spigot.

Correcciones:
- `Logs` ahora normaliza comandos por sí mismo, incluidos alias con namespace como `minecraft:msg`, sin cargar `Filters`.
- `Logs.java` se añadió a la lista de clases compartidas protegidas por la prueba de límites Paper/Spigot.
- Se añadió prueba unitaria para comandos sensibles, comandos excluidos personalizados, namespaces y mensajes nulos.
- La matriz funcional ahora falla ante errores de eventos de SourceChat, excepciones de hilo y errores de linkage.
- Los mensajes de prueba usan contenido neutral en minúsculas para no activar reglas antispam o de moderación de la configuración por defecto.

Commits principales:
- `517510de0c6653d6053738f3198d6cb3fb0f53a6` — eliminar el enlace de Filters Paper-only en Logs.
- `ab1494c15303214738da4d18855aa3772e923342` — proteger la frontera Spigot con pruebas.
- `a79c22afb5350c05007e374de486a4c2ec2e3a8b` — reforzar sondas y detección de excepciones.
- `ea05599d45d12f84a613535425c295c330f1c5fb` — última ejecución funcional satisfactoria.

## 4. Evidencias

Run completo: https://github.com/Mine-Source/Source-Chat/actions/runs/53270120235

Artefactos:
- [JAR y resultados de pruebas](https://github.com/Mine-Source/Source-Chat/actions/runs/53270120235/artifacts/18454352932)
- [Paper — log y resumen funcional](https://github.com/Mine-Source/Source-Chat/actions/runs/53270120235/artifacts/18455050142)
- [Purpur — log y resumen funcional](https://github.com/Mine-Source/Source-Chat/actions/runs/53270120235/artifacts/18454206952)
- [Spigot — log y resumen funcional](https://github.com/Mine-Source/Source-Chat/actions/runs/53270120235/artifacts/18454338701)

## 5. Alcance y límites

- Las pruebas usan servidores temporales de GitHub Actions, no el servidor de producción ni el PC del usuario.
- La matriz prueba las rutas funcionales documentadas y el backend nativo Spigot; no representa una prueba exhaustiva de cada módulo, integración externa o interacción de GUI.
- Spigot conserva un subconjunto de funciones nativas y no ofrece paridad completa con los módulos Paper/Adventure.
- La etapa 4.3 no certifica moderación avanzada, SourceMail/Discord, carga prolongada ni estrés concurrente; esas áreas se cubren en las etapas siguientes del Bloque 4.

## 6. Criterio de salida

- [x] 266 pruebas automatizadas aprobadas.
- [x] Comandos administrativos y denegación de permisos en Paper/Purpur.
- [x] GUI abierta en Paper, Purpur y Spigot.
- [x] Entrega real de chat en canales local y global en las tres plataformas.
- [x] Preferencias de perfil conservadas y guardadas.
- [x] Reconexión del jugador verificada.
- [x] Backend Spigot libre del enlace Paper-only encontrado durante la auditoría.
- [x] Tres trabajos E2E completados con éxito.
- [x] Build & Release workflow completado con éxito.

**Decisión:** etapa 4.3 cerrada. No se publicó una nueva release. La versión estable `4.1.1` permanece intacta; `4.2.0-rc.1` sigue siendo candidata y no se declara estable hasta completar el resto de la certificación del Bloque 4.
