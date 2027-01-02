# SourceChat — aceptación final de preproducción (Bloque 4.9)

**Estado:** en curso; no autoriza publicación  
**Fecha:** 2 de enero de 2027  
**Versión candidata:** `4.2.0-rc.1`  
**Versión estable preservada:** `4.1.1 / build-1275`  
**Rama:** `main`  
**Sin ramas adicionales ni PRs abiertos.** La API de Releases confirma que la última versión estable sigue siendo `build-1275` / `SourceChat-4.1.1.jar`; las versiones `4.2.0-rc.1` publicadas son pre-releases.

## 1. Propósito y criterio

Esta etapa reconcilia los resultados de los Bloques 4.1–4.8 con la evidencia más reciente, elimina contradicciones documentales y ejecuta la aceptación de la candidata actual. Una prueba histórica sobre un commit anterior no se atribuye a la candidata actual.

La publicación de 4.2.0 queda bloqueada hasta:
1. Completar en verde la certificación funcional Paper/Purpur/Spigot sobre el código candidato.
2. Completar el laboratorio de integración Paper con ocho clientes y dos horas de carga sobre la candidata.
3. Repetir la auditoría del JAR, dependencias y SHA-256 sobre el artefacto final.
4. Mantener explícitos los límites que necesitan cuentas, credenciales o infraestructura externas.

## 2. Evidencia ya aprobada

### Código, compilación y pruebas

- La suite previa completó 310 pruebas sin fallos.
- Se añadió una regresión adversarial multilingüe para normalización de acentos NFD/NFC, sharp-s, ancho completo, homógrafos cirílicos/griegos, controles de formato invisibles, leetspeak y separadores.
- [Functional certification — run 53302757538](https://github.com/Mine-Source/Source-Chat/actions/runs/53302757538) terminó en **success**: **312 pruebas, 0 fallos, 0 errores y 0 omitidas**; Paper, Purpur y Spigot completaron sus escenarios funcionales, y los crash E1 de Paper/Purpur pasaron.
- SHA-256 del JAR candidato corregido construido y auditado en ese run: `839fd8b1147823404ea409a5a9e20b76484b34c8f01f0e3c8f14ed0de55bee19`.
- El primer intento fallido de esta nueva prueba fue un error del fixture Java (se escribió una secuencia de escape literal); se corrigió usando `Normalizer.NFD` y `Character.toString(0x200B)`. No se modificó el motor de producción.

### Hallazgo de propiedad y despacho de comandos locales

La revisión de comandos encontró que `plugin.yml` registraba `/chatmute` y `/chatunmute`, pero `ModCommands` solo despachaba los nombres internos antiguos `mute`/`unmute`. Se corrigió con una normalización explícita compartida por ejecución y TAB; no se expusieron de nuevo los comandos globales `/mute`/`/unmute`.

- Código y prueba de despacho Paper/Purpur: commits `fe05e061`, `8de00656` y `6433da34`.
- Backend nativo Spigot y registro de auditoría: commits `3ba4a845`, `e71b0a4a`, `dae02d7e` y `acb45293`.
- La matriz funcional añade E2E para comprobar que el silencio bloquea chat público, mensajes privados y SourceMail, que `/chatunmute` restaura el chat y que ambos cambios se escriben en `logs/actions.log`: workflow commits `d97747b2`, `1ba3eba9` y `d65022cf`.
- La suite de build registró **312 pruebas, 0 fallos, 0 errores y 0 omitidas**. La ejecución funcional con el E2E actualizado y la aserción de `logs/actions.log` corregida terminó en **success** en [run 53302757538](https://github.com/Mine-Source/Source-Chat/actions/runs/53302757538). Paper/Purpur aprobaron silencio público/privado y bloqueo SourceMail; Spigot aprobó silencio público. Las tres plataformas registraron mute/unmute en `logs/actions.log`.

### SourceMail crash recovery

- Escrow E1–E5: 10/10 cortes Paper/Purpur, [run 53295494703](https://github.com/Mine-Source/Source-Chat/actions/runs/53295494703).
- Claim C1–C6: 12/12 cortes Paper/Purpur, [run 53296196399](https://github.com/Mine-Source/Source-Chat/actions/runs/53296196399).
- Replay y segundo reinicio: 22/22 escenarios Paper/Purpur, [run 53297788352](https://github.com/Mine-Source/Source-Chat/actions/runs/53297788352).
- Cada escenario mata el proceso real con `SIGKILL`, reinicia el mismo directorio y comprueba inventarios, `mail.yml`, marcador PDC, ausencia de duplicados y bloqueo del replay.
- La instrumentación se inyecta solo en un JAR temporal de laboratorio, nunca en el artefacto distribuible.

### Separación de plugins y plataformas

- [Platform compatibility — run 53302304258](https://github.com/Mine-Source/Source-Chat/actions/runs/53302304258) terminó en **success** sobre el código nativo actualizado: bootstrap Paper, Purpur y Spigot con `online-mode=true`, sin clientes autenticados. Esto valida el arranque en ese modo, no una sesión Microsoft/Mojang real.
- Spigot incorpora `SpigotModCommands`, un ejecutor Bukkit-only para `/chatmute` y `/chatunmute`, y un `ModLog` nativo para auditar ambas acciones. En Spigot el silencio se aplica al chat público; mensajes privados y SourceMail siguen siendo Paper/Purpur-only.
- `plugin.yml` no declara dependencia dura ni opcional de SourceAdmin, SourceCore, SourceEconomy u otros plugins Source.
- `CommandOwnershipTest` protege la propiedad de comandos; el workflow funcional ejecuta SourceChat sin instalar SourceAdmin.
- Paper/Purpur incluyen módulos avanzados; Spigot conserva el backend Bukkit/Bungee nativo. No se afirma paridad de filtros avanzados, SourceMail o ChatBots en Spigot.

## 3. Validación prolongada de la candidata actual

El workflow `.github/workflows/preproduction-integration.yml` se ejecuta manualmente o ante cambios de código/workflow relevantes en `main`. La corrida final de la candidata corregida terminó y sus artefactos fueron descargados y revisados:

- [Preproduction integration lab — run 53302304270](https://github.com/Mine-Source/Source-Chat/actions/runs/53302304270), HEAD de código `acb4529373a43a66abe379d2109fe19fd9713be9`: **success**.
- Paper 1.21.11, ocho clientes Mineflayer conectados; 10.248 mensajes benignos sintéticos ES/EN durante 7.200 segundos (dos horas de tráfico).
- SourceMail GUI E2E aprobado: adjunto retirado del emisor, reclamado exactamente una vez por el destinatario, repetición bloqueada y adjunto `committed` conservado tras `/sourcechat reload`.
- Permisos LuckPerms (denegación al invitado y acceso al administrador), Vault/Economy, EssentialsX y PlaceholderAPI comprobados; las pruebas de filtro benigno y regla de amenaza `warn-only` pasaron.
- Evidencia: 241 muestras de heap cada 30 segundos durante 2 h 00 min 35 s; 24 muestras de presión del executor; 360 filas de métricas de pipeline. TPS observado entre 19,7 y 20,0. Heap usado muestreado entre 413 y 966 MiB, con 423 MiB al final; Metaspace terminó cerca de 189 MiB. La memoria nativa registró 1.523.930 KiB comprometidos en la captura final.
- Revisión de `server.log`: cero `OutOfMemoryError`, cero `Can't keep up`, cero excepciones y cero `[ERROR]`; apagado limpio. El executor finalizó en `0/2` workers, cola `0/128`, cero rechazos y cero timeouts.
- El job ejecutó `mvn verify`: **312 pruebas, 0 fallos, 0 errores, 0 omitidas; BUILD SUCCESS**. El artefacto `sourcechat-preproduction-lab` (ID `18473091425`, SHA-256 `7ad1520b6f058255b28fffe6d2a46452199f59aa37c5c344b672ad12edafc9b2`) conserva logs y muestras hasta el 16 de enero de 2027.
- La corrida usó `online-mode=false` y clientes offline para carga; no acredita autenticación Microsoft/Mojang real ni transporte Discord externo. La corrida histórica de diciembre sobre `2e627f2` no sustituye esta evidencia.

## 4. Límites externos no simulados

| Área | Evidencia actual | Tratamiento |
|---|---|---|
| Autenticación online-mode con cuentas reales | Las matrices usan clientes offline; no se probó una sesión Microsoft/Mojang autenticada. | Requiere cuenta de prueba del operador y staging online-mode. |
| Discord Gateway/webhook real | Gateway y transporte saliente validados con mocks locales; no se usaron credenciales reales. | Requiere secretos del operador `SOURCECHAT_DISCORD_TOKEN` y/o `SOURCECHAT_DISCORD_WEBHOOK`, canal de prueba y permisos configurados. Discord permanece opt-in y desactivado por defecto. |
| Soak multidiario/comunidad real | Se ejecuta una ventana sintética de dos horas sobre la candidata; no representa una comunidad real ni varios días. | Validación extendida posterior al soak actual; no afirmar que está cubierta. |
| Pérdida física de energía o fallo del dispositivo | No reproducible en el runner efímero; `SIGKILL` no simula pérdida de energía ni garantiza fsync físico. | Limitación documentada; no afirmar certificación de durabilidad física. |
| Paper API snapshot | `1.21.11-R0.1-SNAPSHOT` compila y se audita; una futura resolución upstream puede cambiar. | Mantener revisión de dependencia en mantenimiento; no inventar una versión timestamped. |

Las pruebas actuales de moderación son corpus curado y regresiones deterministas, no una auditoría lingüística independiente ni una garantía de detección de toda expresión contextual. Los diez diccionarios son configurables y su cobertura depende de la comunidad/idioma.

### Procedimiento para cerrar las validaciones externas

Estas pruebas necesitan credenciales o un servidor bajo control del operador; no se deben enviar contraseñas ni tokens por el chat.

1. **Online-mode real:** desplegar el JAR candidato en un staging aislado con `online-mode=true`; entrar con una cuenta de prueba autorizada, comprobar UUID/perfil, desconectar, reiniciar y volver a entrar. Verificar que preferencias y silencios persisten sin crear perfiles duplicados.
2. **Webhook saliente:** definir `SOURCECHAT_DISCORD_WEBHOOK` como variable de entorno del proceso, habilitar el módulo Discord en un canal de prueba y enviar un mensaje en el canal global seleccionado. Confirmar entrega y que canales restringidos/privados no se publican con `include-restricted: false`.
3. **Gateway entrante:** definir `SOURCECHAT_DISCORD_TOKEN` como secreto del proceso; habilitar Message Content Intent y permisos mínimos del bot; configurar una ruta de canal con `trusted: true`, permiso explícito y `console: false`. Probar un mensaje autorizado, uno de canal no autorizado y uno que deba ser bloqueado por moderación.
4. Rotar/eliminar las credenciales de prueba después de la aceptación y adjuntar logs sanitizados, nunca tokens ni URLs de webhook.

Discord es opt-in: si el servidor no habilita el módulo, la ausencia de una E2E real no afecta al chat principal; sí debe completarse antes de activar esa integración en producción.

## 5. Criterios de publicación

- [x] Estable 4.1.1 / build-1275 preservada.
- [x] Matriz de crash recovery E1–E5/C1–C6 y replay/segundo reinicio aprobada en Paper/Purpur.
- [x] Pruebas adversariales adicionales de normalización multilingüe añadidas.
- [x] Workflow de soak de dos horas habilitado para cambios relevantes en `main`.
- [x] Matriz funcional actual Paper/Purpur/Spigot con E2E de mute y auditoría: **success**, [run 53302757538](https://github.com/Mine-Source/Source-Chat/actions/runs/53302757538).
- [x] Soak actual de dos horas con ocho clientes, sobre el código Spigot-native corregido: **success**, 10.248 mensajes, 241 muestras heap, 24 muestras executor, 360 filas pipeline y sin errores críticos; [run 53302304270](https://github.com/Mine-Source/Source-Chat/actions/runs/53302304270), artefacto [18473091425](https://github.com/Mine-Source/Source-Chat/actions/runs/53302304270/artifacts/18473091425).
- [x] Build, auditoría de dependencias/artefacto y SHA-256 del JAR candidato corregido: 312 pruebas y `839fd8b1147823404ea409a5a9e20b76484b34c8f01f0e3c8f14ed0de55bee19` en [run 53302757538](https://github.com/Mine-Source/Source-Chat/actions/runs/53302757538).
- [x] Compatibilidad Paper/Purpur/Spigot con `online-mode=true` en [run 53302304258](https://github.com/Mine-Source/Source-Chat/actions/runs/53302304258); no sustituye la sesión autenticada real.
- [x] Reconciliar el checklist histórico para que los puntos obsoletos queden marcados como cubiertos por evidencia posterior o como límites externos reales.
- [x] Auditar releases/branches/PRs: estable `build-1275` preservada, solo `main`, sin PRs abiertos; no se publicó una release nueva en esta fase.

## 6. Decisión final

<badge> Aceptación automatizada aprobada </badge>

**La certificación automatizada de preproducción de SourceChat 4.2.0-rc.1 queda cerrada como aprobada.** El crash recovery de SourceMail, las 312 pruebas, la matriz funcional Paper/Purpur/Spigot, el SHA-256 del JAR candidato, el bootstrap `online-mode=true` y el soak de dos horas con ocho clientes y artefactos revisados están en verde.

Los límites externos de la sección 4 permanecen explícitos: autenticación real Microsoft/Mojang, Discord real con credenciales del operador, soak multidiario/comunidad y durabilidad ante pérdida física de energía. El soak de dos horas usó clientes offline; no se atribuye autenticación real ni integración Discord a esa ejecución.

**No se publicó una release nueva.** La estable 4.1.1 / build-1275 permanece intacta. La publicación de 4.2.0 es una decisión separada y requiere autorización explícita del operador; este cierre de aceptación no la ejecuta.
