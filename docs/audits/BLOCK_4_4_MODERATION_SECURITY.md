# SourceChat — moderación, filtros, antispam y seguridad (Bloque 4.4)

**Estado:** completada  
**Fecha:** 2 de enero de 2027  
**Commit certificado:** `acbffaec789cb7ff52e116a47072509d9bd48b5c`  
**Versión:** `4.2.0-rc.1`  
**Plataformas:** Paper 1.21.11, Purpur 1.21.11 y Spigot 1.21.11  
**Toolchain:** Java 21 · Maven · JUnit 6.1.3 · Mineflayer 4.35.0  
**Release estable preservada:** `4.1.1`

## 1. Resultado de certificación

- [Functional certification — run 20](https://github.com/Mine-Source/Source-Chat/actions/runs/53272791939): **success**.
- [Build & Release — run 2299](https://github.com/Mine-Source/Source-Chat/actions/runs/53272792012): **success**; la etapa de publicación fue omitida, sin crear una release.
- Maven `verify`: **273 pruebas, 0 fallos, 0 errores, 0 omitidas**.
- Los trabajos funcionales de Paper, Purpur y Spigot terminaron correctamente.
- Spigot 1.21.11 se construyó mediante BuildTools en el runner aislado.
- La release estable 4.1.1 no se modificó.

## 2. Cobertura de pruebas automatizadas

Se añadieron siete pruebas nuevas en `ModerationPolicyMatrixTest`:

1. Bloqueo de términos ofuscados con leetspeak.
2. Reemplazo de todas las coincidencias y conservación de offsets Unicode, incluyendo `ß` expandida y caracteres suplementarios.
3. Las reglas `WARN` conservan el mensaje y generan el efecto de alerta configurado.
4. Las reglas limitadas por mundo o permiso no se aplican fuera de su alcance.
5. El bypass de un módulo no desactiva las reglas de otros módulos.
6. El agotamiento del presupuesto compartido de regex bloquea el contenido de forma segura.
7. Más de 128 coincidencias de reemplazo provocan bloqueo seguro; no se entrega una sanitización parcial.

La suite existente amplía estos controles:

- `FiltersRegexTest`: 62 pruebas, incluyendo validación de regex, guardia de operaciones, normalización Unicode, ofuscación, whitelist de publicidad, validación IPv4/IPv6, límites del léxico, historial de infracciones y protección del CommandSpy.
- `ChatAbuseSimulationTest`: 3 simulaciones, con 100 jugadores virtuales conversando normalmente y flooders que repiten ciclos de dos y tres mensajes.
- También se ejecutan las pruebas de reglas, prioridad, privacidad, permisos, persistencia, límites de plataforma y protecciones de producción.

## 3. Pruebas funcionales de moderación

El laboratorio inicia Paper y Purpur con reglas temporales y deterministas de prueba:

| Caso | Paper | Purpur |
|---|---:|---:|
| Tres clientes conectados | Sí | Sí |
| Regla BLOCK impide que el mensaje llegue al chat | Sí | Sí |
| Regla REPLACE entrega `[redacted]` | Sí | Sí |
| El texto original no aparece en el registro de chat | Sí | Sí |
| Menú, permisos y canales continúan funcionando | Sí | Sí |
| Preferencia de perfil guardada y reconexión | Sí | Sí |

Las aserciones de BLOCK y REPLACE se realizan sobre el registro autoritativo del servidor después de apagarlo: el mensaje bloqueado no aparece; el mensaje reemplazado aparece como `please [redacted] now`, y el texto original no aparece. Esto evita depender de diferencias de representación del chat del cliente.

La primera iteración del test intentó detectar el reemplazo mediante el texto renderizado por Mineflayer. El motor aplicó el reemplazo correctamente —confirmado por el log del servidor—, pero la representación recibida por el cliente no coincidió con la cadena literal de la aserción. Se corrigió el test para verificar el resultado en el registro del servidor; no fue necesario alterar el motor de moderación.

## 4. Alcance por plataforma

### Paper y Purpur

El motor avanzado `Filters` se inicializa y se certificaron reglas de bloqueo y reemplazo en una sesión real con tres clientes. Las reglas de prueba se preparan antes del primer arranque y no cambian los recursos ni la configuración de producción del usuario.

### Spigot

Spigot inicia el backend Bukkit/Bungee nativo. Se verificaron tres jugadores, menú nativo de 72 slots, canales local/global, alternancia de visibilidad del chat, reconexión y persistencia de preferencias.

**Límite deliberado:** el módulo avanzado `Filters`, que depende de Paper/Adventure, no se carga en Spigot. Spigot conserva el subconjunto nativo documentado; no se declara paridad completa de moderación con Paper/Purpur ni se intenta cargar clases Paper en el runtime Spigot.

## 5. Evidencias

- [Ejecución completa de certificación funcional](https://github.com/Mine-Source/Source-Chat/actions/runs/53272791939)
- [Build & Release y smoke de Paper](https://github.com/Mine-Source/Source-Chat/actions/runs/53272792012)
- [JAR y resultados de Maven](https://github.com/Mine-Source/Source-Chat/actions/runs/53272791939/artifacts/18454249538)
- [Paper — log y resumen funcional](https://github.com/Mine-Source/Source-Chat/actions/runs/53272791939/artifacts/18455124724)
- [Purpur — log y resumen funcional](https://github.com/Mine-Source/Source-Chat/actions/runs/53272791939/artifacts/18456155034)
- [Spigot — log y resumen funcional](https://github.com/Mine-Source/Source-Chat/actions/runs/53272791939/artifacts/18454788694)

Los tres resúmenes funcionales reportan tres clientes conectados y éxito. Paper/Purpur reportan BLOCK/REPLACE; Spigot reporta explícitamente que la moderación avanzada no aplica en ese backend y certifica las funciones nativas.

## 6. Decisión y límites

- [x] 273 pruebas automatizadas aprobadas.
- [x] Normalización y evasión Unicode/leetspeak verificadas.
- [x] Reglas BLOCK, REPLACE y WARN verificadas en el motor de reglas.
- [x] Presupuesto regex y exceso de coincidencias fallan de forma segura.
- [x] Reglas por mundo, permisos y bypass de módulos comprobadas.
- [x] Simulaciones antispam y de conversación normal aprobadas.
- [x] BLOCK y REPLACE comprobados con jugadores en Paper y Purpur.
- [x] Backend nativo Spigot y sus límites comprobados.
- [x] Build & Release completado; publicación omitida.
- [x] Release estable 4.1.1 preservada.

Las pruebas se ejecutaron en servidores temporales de GitHub Actions; no se usó el servidor de producción ni el PC del usuario. Esta etapa no equivale a una prueba de carga comunitaria prolongada, auditoría externa de penetración ni certificación de todas las integraciones. Esas áreas se mantienen dentro del resto del Bloque 4.

**Decisión:** etapa 4.4 cerrada. No se publicó una nueva release. `4.2.0-rc.1` continúa siendo candidata hasta completar las etapas restantes del Bloque 4.
