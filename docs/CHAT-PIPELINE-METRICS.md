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
| Renderizado | Cosméticos, tokens, reemplazos, menciones, formato y renderer. |
| Destinatarios | Evaluación de permisos, mundo, radio, chat oculto e ignore sobre la audiencia. |
| Registro y entrega | Historial de chat, logs locales, notificaciones de spy/menciones y envío a Discord. |

Las etapas internas son subconjuntos del procesamiento total y no deben sumarse como si fueran fases secuenciales independientes en todos los caminos. Los mensajes consumidos por prompt, conversación, chatbot o minijuego pueden no producir muestras de renderizado, audiencia o entrega.

## Interpretación

Cada etapa informa cantidad de muestras, p50, p95, p99 y máximo en milisegundos. Los percentiles proceden de un histograma logarítmico acotado con ocho subdivisiones por potencia de dos; son aproximaciones para diagnóstico, no un benchmark de precisión nanosegundo.

## Límite de arquitectura ya separado

- `Filters.RuleSnapshot` es una copia inmutable de las reglas compiladas, módulos habilitados, mundo, bypasses y excepciones de permiso. Se captura en el hilo principal porque consulta permisos y mundo.
- `Filters.evaluateRules(text, snapshot)` es una función pura: no recibe `Player`, no llama Bukkit, no persiste datos y devuelve el texto final, la decisión y la lista ordenada de efectos.
- Los efectos (`hit`, puntos, historial, alertas, comandos y acción de censura) se aplican después en el hilo principal.
- El módulo `user` sigue en el hilo principal porque actualiza colas de rate/similitud por jugador y consulta puntos adaptativos.
- **Esta separación todavía se invoca de forma síncrona desde el pipeline actual.** No se ha enviado aún a un executor ni eliminado `Future.get`; primero debe validarse equivalencia y medirse por separado el snapshot, la evaluación y el commit de efectos.

La etapa `async event wait` cuantifica directamente el bloqueo actual en `Future.get`. No representa únicamente el tiempo que tarda el scheduler: se presenta también `scheduler queue` para separar la latencia hasta iniciar la tarea.

## Privacidad y coste

- No se registran mensajes, UUID, nombres, mundos, canales, permisos ni direcciones IP.
- El almacenamiento es fijo y acotado: un histograma por etapa.
- La captura usa `System.nanoTime()` y contadores atómicos; no crea una tarea por mensaje ni hace I/O.
- Las métricas sirven para comparar perfiles antes/después en la misma versión de servidor, JVM, hardware, plugins y carga.

## Siguiente unidad de arquitectura

Conservar estas medidas mientras se diseña el snapshot inmutable. Eliminar la espera bloqueante exige cambiar el contrato de procesamiento del evento con cuidado: no se debe devolver de `AsyncChatEvent` y modificar después su cancelación, mensaje, renderer o audiencia. Primero se delimitarán las decisiones puras, los datos que necesitan acceso Bukkit y el punto de commit síncrono del evento.
