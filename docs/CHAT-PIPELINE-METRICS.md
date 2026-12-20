# Métricas del pipeline de chat

La primera unidad de la Fase 1 añade instrumentación agregada antes del rediseño de concurrencia. Su objetivo es localizar el coste real del flujo actual y conservar una referencia antes de cambiarlo.

## Consulta

Con permiso `sourcechat.admin`:

```text
/sourcechat metrics
/sourcechat pipeline
```

Además de los percentiles, el comando muestra el número instantáneo de workers activos y la ocupación/capacidad de la cola. No representa un histórico; la etapa `rule-queue-wait` sí acumula la latencia de espera de cada tarea que llega a ejecutarse.

Los valores se acumulan desde el arranque del plugin y se reinician al reiniciar el servidor. No existe persistencia ni exportación automática en esta primera versión.

## Etapas medidas

| Etapa | Qué mide |
|---|---|
| Cola del scheduler | Tiempo entre solicitar la tarea síncrona y su inicio en el hilo principal. |
| Espera del evento asíncrono | Tiempo que el listener asíncrono permanece esperando el `Future`; incluye la cola y el procesamiento. |
| Procesamiento total | Duración de `handleChat`, incluidos los caminos que cancelan o consumen el mensaje. |
| Moderación | Filtros configurables, cooldown, duplicados, regex legacy, enlaces, flood, caps y Unicode. |
| Snapshot de reglas | Captura de reglas compiladas, mundo y bypasses/excepciones de permiso en el hilo principal. |
| Espera en cola del executor | Tiempo desde el envío hasta que un worker comienza a evaluar el snapshot. |
| Evaluación pura de reglas | Normalización, búsqueda regex con presupuesto, whitelists y transformación de texto sin llamadas Bukkit ni efectos secundarios. |
| Efectos de moderación | Registro de infracciones, puntos, alertas, comandos configurados y avisos de censura. |
| Antispam por jugador | Estado mutable de rate, similitud, secuencias y límites adaptativos asociado al UUID. |
| Automatización | Detección/respuesta de ChatBots, sesiones y despacho de intentos de minijuego. |
| Preparación del formato | Cosméticos, tokens, reemplazos, menciones, gramática y construcción del componente/renderer. |
| Renderizado | Ejecución real de `ChatRenderer` por destinatario, incluida la comprobación del botón de borrado. |
| Automatización | Detección/respuesta de ChatBots, sesiones y despacho de intentos de minijuego. |
| Preparación del formato | Cosméticos, tokens, reemplazos, menciones, gramática y construcción del componente/renderer. |
| Destinatarios | Evaluación de permisos, mundo, radio, chat oculto e ignore sobre la audiencia. |
| Registro y entrega | Historial de chat, logs locales, notificaciones de spy/menciones y envío a Discord. |

Las etapas internas son subconjuntos del procesamiento total y no deben sumarse como si fueran fases secuenciales independientes en todos los caminos. Los mensajes consumidos por prompt, conversación, chatbot o minijuego pueden no producir muestras de renderizado, audiencia o entrega.

El contador de `render` representa invocaciones del callback de Paper y normalmente se aproxima al número de destinatarios que reciben el mensaje; no es un conteo de mensajes. `format-setup` y `render` son etapas distintas: la primera prepara el renderer, la segunda mide la ejecución real por viewer.

## Interpretación

Cada etapa informa cantidad de muestras, p50, p95, p99 y máximo en milisegundos. Los percentiles proceden de un histograma logarítmico acotado con ocho subdivisiones por potencia de dos; son aproximaciones para diagnóstico, no un benchmark de precisión nanosegundo.

## Límite de arquitectura ya separado

- `Filters.RuleSnapshot` copia reglas compiladas, módulos habilitados, mundo, bypasses y excepciones de permiso. No contiene `Player`, perfiles, mundos Bukkit ni configuración mutable.
- `prepareRuleEvaluation(player, text, modules, ...)` es la fase principal de captura: procesa el control temprano de longitud del módulo `user`, toma el snapshot y devuelve `RulePreparation`. El listener conserva esta preparación mientras se evalúa el texto.
- `evaluatePreparedRules(text, snapshot)` es el límite puro y worker-safe; solo recibe texto, snapshot y contadores atómicos para métricas.
- `completeRuleEvaluation(player, preparation, result, ...)` es el commit principal: revalida la revisión, aplica efectos y procesa el antispam posterior.
- `Filters.Rule` hace inmutables sus listas y conjuntos internos. Las reglas sintéticas de infracción pueden conservar `pattern == null` porque no pasan por el evaluador regex.
- Cada snapshot incluye `rulesRevision`. El contador aumenta cuando se publica una nueva configuración de reglas; `isCurrentRuleSnapshot()` permite comprobar, en el hilo principal, que una evaluación de worker no quedó obsoleta por un reload.
- `Filters.evaluateRules(text, snapshot)` es pura: no recibe `Player`, no llama Bukkit ni persiste datos; devuelve el texto transformado, el bloqueo, la regla causante y los efectos ordenados.
- Los efectos (`hit`, puntos, historial, alertas, comandos y acción de censura) se aplican después en el hilo principal.
- El módulo `user` sigue en el hilo principal porque actualiza colas de rate/similitud por jugador y consulta puntos adaptativos.
- `prepareRuleEvaluation()` captura contexto en main, `evaluatePreparedRules()` evalúa en el worker dedicado y `completeRuleEvaluation()` valida la revisión y aplica efectos en main. El listener conserva el evento abierto hasta el commit.

La etapa `async event wait` cuantifica directamente el bloqueo actual en `Future.get`. No representa únicamente el tiempo que tarda el scheduler: se presenta también `scheduler queue` para separar la latencia hasta iniciar la tarea.

## Privacidad y coste

- No se registran mensajes, UUID, nombres, mundos, canales, permisos ni direcciones IP.
- El almacenamiento es fijo y acotado: un histograma por etapa.
- La captura usa `System.nanoTime()` y contadores atómicos; no crea una tarea por mensaje ni hace I/O.
- Las métricas sirven para comparar perfiles antes/después en la misma versión de servidor, JVM, hardware, plugins y carga.

## Executor acotado y orquestación del evento (primera implementación)

- `ChatRuleExecutor` usa dos workers como máximo y una cola fija de 128 trabajos. El rechazo usa `AbortPolicy`: nunca ejecuta el trabajo rechazado en el hilo que llama.
- El executor acumula contadores separados de tareas rechazadas por saturación/cierre y timeouts de evaluación worker; se muestran en `/sourcechat metrics`.
- Cada trabajo recibe únicamente `String` y `Filters.RuleSnapshot`, y devuelve `RuleEvaluation`. No captura `PreparedChat`, `Player`, `AsyncChatEvent`, `SourceChat`, scheduler ni servicios Bukkit.
- El timeout de evaluación worker es 2 segundos. Saturación, cierre, cancelación, excepción o timeout bloquean el mensaje; no se acepta una degradación a moderación omitida.
- El evento asíncrono dispone de un presupuesto global de 5 segundos compartido por preparación, evaluación y commit; el worker usa como máximo 2 segundos dentro de ese mismo presupuesto. El commit de cancelación/mensaje/renderer/audiencia sigue ejecutándose en la fase principal.
- Si la fase de commit principal empezó antes del deadline pero termina después, comprueba de nuevo el presupuesto dentro de la compuerta y cancela el evento antes de cerrarla; los efectos ya cometidos no pueden deshacerse, pero el mensaje no llega a publicarse.
- `ChatEventGate` serializa la mutación principal y el timeout. Una acción principal que ya está mutando el evento conserva el bloqueo hasta terminar; el listener no retorna mientras esa acción pueda modificarlo. Las tareas principales que lleguen tras el cierre se descartan.
- Si la evaluación es síncrona (el evento se dispara en el hilo principal), la ruta sigue inline y no espera al executor.
- `SourceChat.onDisable()` cierra el executor antes de detener filtros/servicios y cancela explícitamente los `FutureTask` que quedaron en cola.
- La referencia del executor es `volatile` porque el listener asíncrono la consulta mientras el hilo principal puede cerrarla.

**Limitación:** el límite de tiempo de un commit principal ya iniciado no puede forzar la terminación del hilo principal. Para garantizar que no exista una mutación tardía, el camino asíncrono espera a que esa sección crítica termine antes de devolver el evento. Esta decisión prioriza integridad sobre una latencia estrictamente limitada bajo un bloqueo del hilo principal.

## Siguiente unidad de arquitectura

Medir el comportamiento del executor y la ruta de evento bajo carga real, verificar saturación/rechazo y recuperación con reload/disable, y comprobar la matriz Paper/Purpur/Spigot. Después ajustar budgets/colas y solo entonces optimizar el snapshot/regex o ampliar el paralelismo. El laboratorio de dos horas debe recoger las métricas del HEAD actual, no de una versión anterior.
