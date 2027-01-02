# Bloque 4.7 — rendimiento, concurrencia, seguridad y estrés

**Estado:** completado  
**Fecha:** 2027-01-02  
**Commit de código probado:** `e5879d4361217d7318f5e3cfa484581cb12f5590`  
**Versión:** `4.2.0-rc.1`  
**Plataformas:** Paper 1.21.11, Purpur 1.21.11 y Spigot 1.21.11  
**Toolchain:** Java 21 · Maven 3.9.6+ · JUnit 6.1.3

## 1. Hallazgo y corrección

La auditoría del executor encontró que `FutureTask.cancel()` no retira por sí solo una tarea que ya está encolada dentro de `ThreadPoolExecutor`. Cuando una evaluación de moderación expiraba antes de empezar, la tarea cancelada podía seguir ocupando una plaza de la cola hasta que un worker la retirara. Bajo una ráfaga, eso podía provocar rechazos de trabajo nuevo aunque parte de la cola ya fuera inútil.

Corrección aplicada:

- `ChatRuleExecutor.cancel(Future<?>, boolean)` cancela la tarea y, si también es una tarea ejecutable encolada, la retira inmediatamente mediante `ThreadPoolExecutor.remove`.
- `PaperChatListener.handleAsyncChat` utiliza el executor propietario para cancelar las evaluaciones expiradas, liberando capacidad sin mover trabajo de moderación al hilo principal.
- Si la tarea ya empezó, la cancelación conserva la interrupción solicitada; si ya terminó, la retirada no altera el resultado.
- Se mantienen los límites de producción: máximo 4 workers y cola acotada (128 por defecto).

## 2. Pruebas de regresión y estrés determinista

Se añadieron dos pruebas a `ChatRuleExecutorTest`:

1. **Liberación inmediata de cola:** mantiene un worker ocupado, encola una segunda evaluación, la cancela y comprueba que la cola vuelve a cero; inmediatamente admite una tarea sustituta sin esperar a que el worker consuma la cancelada.
2. **Estrés concurrente:** ocho productores concurrentes envían 1.600 evaluaciones. El test comprueba que todas terminan, la cola nunca supera 128, los workers activos nunca superan 4 y no queda trabajo pendiente al terminar.

Estas pruebas son deterministas y no requieren un servidor público ni credenciales. El conjunto mantiene pruebas separadas para saturación/rechazo, cierre del executor, cancelación al apagar y límites de configuración.

## 3. Resultados automatizados

- [Build & Release — run 53279350153](https://github.com/Mine-Source/Source-Chat/actions/runs/53279350153): **success**.
  - Maven `verify`: **291 pruebas, 0 fallos, 0 errores, 0 omitidas**.
  - Auditoría del grafo de dependencias y APIs empaquetadas: correcta.
  - Smoke test de Paper 1.21.11: correcto.
  - No se publicó release.
- [Functional certification — run 53279350164](https://github.com/Mine-Source/Source-Chat/actions/runs/53279350164): **success** en Paper, Purpur y Spigot, con tres clientes de laboratorio por plataforma.
- [Platform compatibility — run 53279350197](https://github.com/Mine-Source/Source-Chat/actions/runs/53279350197): **success** en Paper, Purpur y Spigot 1.21.11.

## 4. Matriz funcional observada

| Plataforma | Resultado verificado |
|---|---|
| Paper 1.21.11 | Chat, canales, comandos/permisos, GUI, moderación BLOCK/REPLACE, FAQ y flujos privados, SourceMail escrow/reclamación única, persistencia y reconexión: aprobado |
| Purpur 1.21.11 | Mismas comprobaciones funcionales Paper: aprobado |
| Spigot 1.21.11 | Backend nativo cargado; tres clientes; menú de 72 slots; canales local/global; alternancia de visibilidad; preferencia persistida y reconexión: aprobado |

Spigot no ofrece en este backend nativo los módulos Paper-only. Los campos de permisos avanzados, filtros, ChatBots y SourceMail no se declaran como capacidades certificadas en Spigot.

Artefactos de evidencia:

- [Resumen funcional Paper](https://github.com/Mine-Source/Source-Chat/actions/runs/53279350164/artifacts/18457777894)
- [Resumen funcional Purpur](https://github.com/Mine-Source/Source-Chat/actions/runs/53279350164/artifacts/18457608724)
- [Resumen funcional Spigot](https://github.com/Mine-Source/Source-Chat/actions/runs/53279350164/artifacts/18457844755)
- [Smoke Paper](https://github.com/Mine-Source/Source-Chat/actions/runs/53279350197/artifacts/18458910522)
- [Smoke Purpur](https://github.com/Mine-Source/Source-Chat/actions/runs/53279350197/artifacts/18458661435)
- [Smoke Spigot](https://github.com/Mine-Source/Source-Chat/actions/runs/53279350197/artifacts/18457608883)

## 5. Alcance y límites de esta certificación

- Los servidores de prueba fueron efímeros y aislados en GitHub Actions; no se conectó a producción ni a servidores públicos de terceros.
- La prueba nueva de carga es un estrés concurrente determinista del executor (8 productores/1.600 tareas), no una simulación de miles de jugadores conectados durante horas.
- El workflow antiguo de estabilidad de dos horas está marcado en el repositorio como laboratorio histórico que no debe ejecutarse para la certificación final; no se presenta como ejecutado en esta etapa.
- La matriz de crash real de SourceMail que estaba pendiente al cerrar 4.7 se ejecutó posteriormente en el Bloque 4.8: E1–E5/C1–C6 y replay/segundo reinicio aprobados en Paper y Purpur. Ver `SOURCEMAIL_CRASH_RECOVERY.md`.
- El soak de dos horas no se cuenta como ejecutado; el laboratorio previo acreditó 15 minutos y 1.290 mensajes benignos ES/EN. Una ventana de horas/días queda como validación extendida, no como resultado afirmado.

## 6. Archivos modificados

- `src/main/java/dev/minesource/sourcechat/ChatRuleExecutor.java`
- `src/main/java/dev/minesource/sourcechat/PaperChatListener.java`
- `src/test/java/dev/minesource/sourcechat/ChatRuleExecutorTest.java`

## 7. Cierre

- [x] Cancelación retira inmediatamente evaluaciones que aún ocupan la cola.
- [x] El timeout del pipeline usa la cancelación consciente del executor.
- [x] Cola y workers siguen acotados.
- [x] Prueba de regresión de cancelación y reemplazo de tarea aprobada.
- [x] Estrés de 8 productores/1.600 evaluaciones aprobado.
- [x] 291 pruebas Maven aprobadas.
- [x] Paper, Purpur y Spigot certificados en sus respectivas capacidades.
- [x] Smoke tests de las tres plataformas aprobados.
- [x] Release estable 4.1.1 preservada; no se publicó una release nueva.

**Decisión:** etapa 4.7 cerrada. El crash recovery de SourceMail quedó certificado después en 4.8. La candidata 4.2.0-rc.1 sigue sin declararse lista para producción hasta resolver los límites externos enumerados en la auditoría final 4.8.
