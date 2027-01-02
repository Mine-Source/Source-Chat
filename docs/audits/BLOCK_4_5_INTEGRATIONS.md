# SourceChat — certificación de integraciones (Bloque 4.5)

**Estado:** completada  
**Fecha:** 2 de enero de 2027  
**Commit de código probado:** `c3f6e2e47fdabbf5829943032773a4ae2cd68b86`  
**Versión:** `4.2.0-rc.1`  
**Plataformas:** Paper 1.21.11, Purpur 1.21.11 y Spigot 1.21.11  
**Toolchain:** Java 21 · Maven · JUnit 6.1.3 · Mineflayer 4.35.0  
**Release estable preservada:** `4.1.1`

## 1. Resultado

- [Build & Release — run 53274457178](https://github.com/Mine-Source/Source-Chat/actions/runs/53274457178): **success**.
- [Functional certification — run 53274457194](https://github.com/Mine-Source/Source-Chat/actions/runs/53274457194): **success** en Paper, Purpur y Spigot.
- [Platform compatibility — run 53274037160](https://github.com/Mine-Source/Source-Chat/actions/runs/53274037160): **success**; el código de plataforma no cambió después de esa certificación.
- Maven `verify`: **275 pruebas, 0 fallos, 0 errores, 0 omitidas**.
- El smoke test de Paper 1.21.11 terminó correctamente.
- La etapa de publicación fue omitida; no se creó una release nueva.

## 2. SourceMail — prueba funcional con jugadores

Paper y Purpur se probaron con tres clientes Mineflayer reales conectados al servidor aislado:

1. La consola entrega un diamante al inventario del remitente.
2. El remitente equipa el objeto y envía `/mail attach` al destinatario.
3. Se verifica que el objeto deja el inventario del remitente al comprometer el escrow.
4. Se recarga SourceChat mientras el correo comprometido sigue pendiente.
5. El destinatario abre la bandeja y el detalle del correo desde la GUI.
6. Se comprueba que el detalle contiene exactamente un diamante y la acción de reclamación.
7. El destinatario reclama el adjunto y recibe exactamente un diamante.
8. Se repite la acción de reclamación y se verifica que el inventario continúa teniendo exactamente uno.

Resultado: **Paper aprobado y Purpur aprobado**. Esto certifica el flujo normal de escrow, persistencia tras `/sourcechat reload` y reclamación idempotente en el laboratorio. No sustituye la matriz de terminación abrupta de JVM/servidor durante escrituras de playerdata; esa frontera de crash recovery permanece separada y está documentada en `SOURCEMAIL_CRASH_RECOVERY.md`.

La API pública `SourceMailAPI` continúa siendo Paper/Purpur-only. Se corrigió `docs/API-PUBLICA.md` para no presentar la API neutral como ausente de Spigot: `SourceChatPlatformAPI v1` sí está registrada en Paper, Purpur y Spigot; `SourceChatAPI` y `SourceMailAPI` dependen de Paper/Adventure y no se inicializan en Spigot.

## 3. ChatBots — privacidad y flujos

En Paper y Purpur, con tres jugadores conectados:

- El FAQ `help` responde al jugador que lo invoca.
- Un segundo jugador observador no recibe el texto de la respuesta.
- Un flujo conversacional de dos pasos se inicia por frase exacta.
- El primer paso captura el texto del jugador y el segundo confirma la variable capturada.
- El observador no recibe ni el inicio ni la respuesta final del flujo.

La prueba respeta el cooldown normal de chat de 1,2 segundos entre mensajes. No se redujo ni se desactivó el cooldown de producción para hacer pasar la certificación.

Spigot no inicializa los módulos Paper-only `ChatBots` y `SourceMail`; la matriz no declara esas capacidades en su backend nativo.

## 4. Discord — transporte local y límites de la certificación

Se extrajo `DiscordWebhookTransport` como límite HTTP pequeño e inyectable, utilizado por el envío saliente real de `Discord`. Dos pruebas de integración ejecutan el transporte contra un servidor HTTP mock en loopback:

- POST JSON: método, ruta, `Content-Type: application/json`, cuerpo de webhook y `allowed_mentions.parse=[]`; respuesta HTTP 204.
- Rate limit: respuesta HTTP 429 y extracción de `Retry-After`, conectada a la política de reintento existente.

No se usaron tokens, webhooks, cuentas ni servidores públicos de Discord. El validador de producción sigue aceptando únicamente endpoints HTTPS oficiales de Discord; el mock HTTP se llama directamente en la prueba de transporte y no se habilita como endpoint de configuración.

Las 18 pruebas de `DiscordGatewayTest` cubren confianza explícita de rutas, exclusión de bots y webhooks, moderación requerida cuando Filters está disponible, fallback sin moderación solo con opt-in explícito, límite concurrente de entrada, sanitización de menciones/caracteres de control, Unicode suplementario y frames fragmentados/sobredimensionados.

**Límite explícito:** no se ejecutó una sesión E2E con un bot conectado al servicio real de Discord. El mensaje entrante real y el handshake/flujo completo contra un Gateway externo requieren credenciales y un entorno de staging administrado por el operador; no se afirma que ese caso haya sido probado. El transporte saliente local y las políticas/controles del Gateway sí quedaron cubiertos por las pruebas indicadas.

## 5. Matriz funcional final

| Plataforma | Chat y GUI | FAQ y flujo privado | SourceMail escrow/claim | Resultado |
|---|---:|---:|---:|---|
| Paper 1.21.11 | Sí | Sí | Sí | Aprobado |
| Purpur 1.21.11 | Sí | Sí | Sí | Aprobado |
| Spigot 1.21.11 | Sí, backend nativo | No aplica | No aplica | Aprobado |

Artefactos de evidencia:

- [JAR y resultados de build](https://github.com/Mine-Source/Source-Chat/actions/runs/53274457178/artifacts/18455673445)
- [Paper](https://github.com/Mine-Source/Source-Chat/actions/runs/53274457194/artifacts/18456257936)
- [Purpur](https://github.com/Mine-Source/Source-Chat/actions/runs/53274457194/artifacts/18456297523)
- [Spigot](https://github.com/Mine-Source/Source-Chat/actions/runs/53274457194/artifacts/18455718514)

Los tres resúmenes funcionales confirman tres clientes conectados y éxito. Paper/Purpur incluyen FAQ, flujo y SourceMail; Spigot confirma menú nativo de 72 slots, canales, alternancia de visibilidad y persistencia.

## 6. Archivos y cambios

- `src/main/java/dev/minesource/sourcechat/DiscordWebhookTransport.java`: transporte HTTP aislado e inyectable.
- `src/main/java/dev/minesource/sourcechat/Discord.java`: el webhook saliente usa el nuevo transporte.
- `src/test/java/dev/minesource/sourcechat/DiscordWebhookTransportTest.java`: dos pruebas de integración contra loopback.
- `.github/workflows/functional-certification.yml`: E2E Paper/Purpur para FAQ, flujos privados y SourceMail escrow/claim; Spigot continúa con su conjunto nativo.
- `docs/API-PUBLICA.md`: matriz de disponibilidad correcta para las APIs por plataforma.
- `docs/CHATBOTS-DISCORD.md`: documentación de mocks locales, controles de Gateway y límite de pruebas externas.
- `README.md`: resumen de 275 pruebas y enlace a esta auditoría.

## 7. Cierre

- [x] 275 pruebas automatizadas aprobadas.
- [x] Discord webhook saliente comprobado contra HTTP mock local.
- [x] Discord Gateway: reglas de confianza, moderación, rate limit, sanitización y framing cubiertos por pruebas.
- [x] FAQ privada y flujo conversacional privado comprobados con jugadores.
- [x] SourceMail escrow, persistencia tras reload y reclamación única comprobados en Paper y Purpur.
- [x] Backend nativo Spigot certificado sin atribuirle módulos Paper-only.
- [x] Documentación de APIs y de integraciones actualizada.
- [x] Build y smoke de Paper correctos.
- [x] Release estable 4.1.1 intacta; no se publicó una versión nueva.

Las pruebas se ejecutaron en servidores temporales de GitHub Actions y mocks locales; no se utilizó producción, ni credenciales reales de Discord, ni el PC del usuario. La prueba de crash abrupto de SourceMail se aprobó posteriormente en el Bloque 4.8 (matrices E1–E5/C1–C6 e idempotencia Paper/Purpur). La E2E con Discord real sigue sin ejecutarse por falta de credenciales/webhook reales; el transporte y Gateway se validaron con mocks y pruebas de protocolo.

**Decisión:** etapa 4.5 cerrada. `4.2.0-rc.1` continúa como candidata hasta completar las etapas restantes del Bloque 4.
