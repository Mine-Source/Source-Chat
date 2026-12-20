# Métricas del pipeline de chat

La primera unidad de la Fase 1 añade instrumentación agregada antes del rediseño de concurrencia. Su objetivo es localizar el coste real del flujo actual y conservar una referencia antes de cambiarlo.

## Consulta

Con permiso `sourcechat.admin`:

```text
/sourcechat metrics
/sourcechat pipeline
```

Los valores se acumulan desde el arranque del plugin y se reinician al reiniciar el servidor. No existe persistencia ni exportación automática en esta primera versión.

## Etapas medidas

| Etapa | Qué mide |
|---|---|
| Cola del scheduler | Tiempo entre solicitar la tarea síncrona y su inicio en el hilo principal. |
| Espera del evento asíncrono | Tiempo que el listener asíncrono permanece esperando el `Future`; incluye la cola y el procesamiento. |
| Procesamiento total | Duración de `handleChat`, incluidos los caminos que cancelan o consumen el mensaje. |
| Moderación | Filtros configurables, cooldown, duplicados, regex legacy, enlaces, flood, caps y Unicode. |
| Snapshot de reglas | Captura de reglas compiladas, mundo y bypasses/excepciones de permiso en el hilo principal. |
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
- **Esta separación todavía se invoca de forma síncrona desde el pipeline actual.** La revisión aún no se usa para aceptar/rechazar una tarea de worker porque no se ha creado ese executor; queda como precondición obligatoria antes del commit de cualquier resultado asíncrono.

La etapa `async event wait` cuantifica directamente el bloqueo actual en `Future.get`. No representa únicamente el tiempo que tarda el scheduler: se presenta también `scheduler queue` para separar la latencia hasta iniciar la tarea.

## Privacidad y coste

- No se registran mensajes, UUID, nombres, mundos, canales, permisos ni direcciones IP.
- El almacenamiento es fijo y acotado: un histograma por etapa.
- La captura usa `System.nanoTime()` y contadores atómicos; no crea una tarea por mensaje ni hace I/O.
- Las métricas sirven para comparar perfiles antes/después en la misma versión de servidor, JVM, hardware, plugins y carga.

## Siguiente unidad de arquitectura

Diseñar un executor dedicado con cola acotada, política explícita de saturación, ciclo de vida y rechazo seguro; adjuntar una revisión/version de configuración al snapshot para descartar resultados obsoletos después de un reload. El flujo futuro debe conservar el evento abierto hasta que la modificación de cancelación/mensaje/audiencia/renderer se aplique dentro del listener y no debe bloquear el hilo principal esperando al worker. Cuando el evento se dispare de forma síncrona, mantener un camino inline que evite bloquear el hilo principal sobre el mismo executor. No sustituir `Future.get` por `runTask` y retornar: el evento podría continuar antes del commit.
