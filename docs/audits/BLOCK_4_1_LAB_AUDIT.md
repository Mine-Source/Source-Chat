# SourceChat — auditoría y preparación del laboratorio de certificación

**Etapa:** Bloque 4.1 — completada  
**Fecha de auditoría:** 2 de enero de 2027  
**Commit auditado:** `1bb070f0d2bf02c8c54da1aad6a52fedb4b26aeb`  
**Versión del código:** `4.2.0-rc.1`  
**Versión estable preservada:** `4.1.1`  
**Rama:** `main`

## 1. Resultado de la inspección

El repositorio dispone de tres niveles distintos de validación:

1. **Build & Release** — compilación Maven, suite JUnit, smoke test Paper 1.21.11 y artefacto JAR.
2. **Platform compatibility** — compilación y arranque aislado en Paper, Purpur y Spigot 1.21.11. Spigot se construye mediante BuildTools.
3. **Preproduction integration lab** — laboratorio Paper con integraciones opcionales, ocho clientes Mineflayer y carga extendida. Se puede ejecutar manualmente y también se dispara en `main` ante cambios de código, POM, scripts o del propio workflow; no se ejecuta por cambios exclusivamente documentales.

Los servidores de las matrices se ejecutan en runners efímeros de GitHub Actions. No se conectan al servidor de producción del usuario ni requieren instalar el plugin allí. Es un laboratorio aislado automatizado, pero **no es una instancia local en el PC del usuario ni un runner físico autohospedado**. No se afirma lo contrario.

## 2. Toolchain y plataforma

| Componente | Estado observado |
|---|---|
| Java | 21, configurado en los workflows |
| Maven | mínimo 3.9.6, exigido por Maven Enforcer |
| Compilación | `mvn -B --no-transfer-progress verify` |
| API objetivo | Paper API 1.21.11-R0.1-SNAPSHOT |
| Servidores de compatibilidad | Paper, Purpur y Spigot 1.21.11 |
| Runtime | Ubuntu `ubuntu-latest` efímero |
| Artefacto | `target/SourceChat-4.2.0-rc.1.jar` |
| Dependencias opcionales de compilación | PlaceholderAPI 2.12.2; Vault se detecta como integración de runtime |
| Pruebas | JUnit 6.1.3 |

Las descargas de los servidores y de plugins de integración ocurren durante los workflows desde sus distribuidores oficiales o repositorios indicados. Los binarios descargados no se guardan como dependencias versionadas del plugin.

## 3. Evidencia del commit auditado

Ejecuciones asociadas directamente al commit:

- [Build & Release #2261](https://github.com/Mine-Source/Source-Chat/actions/runs/53266091205) — `success`.
- [Platform compatibility #325](https://github.com/Mine-Source/Source-Chat/actions/runs/53266091300) — `success`.

La compilación registró **256 pruebas, 0 fallos, 0 errores y 0 omitidas** y generó el JAR `SourceChat-4.2.0-rc.1.jar`.

La matriz de plataformas completó correctamente:
- Paper: servidor iniciado y backend Paper habilitado; comprobó `/sourcechat info` y `/sourcechat reload`.
- Purpur: servidor iniciado y backend Paper habilitado; comprobó `/sourcechat info` y `/sourcechat reload`.
- Spigot: BuildTools construyó Spigot 1.21.11; SourceChat inició el backend nativo y superó la comprobación del mensaje de bootstrap.

Artefactos de la matriz:
- [JAR de certificación](https://github.com/Mine-Source/Source-Chat/actions/runs/53266091300/artifacts/18452167854)
- [Log Paper](https://github.com/Mine-Source/Source-Chat/actions/runs/53266091300/artifacts/18452907869)
- [Log Purpur](https://github.com/Mine-Source/Source-Chat/actions/runs/53266091300/artifacts/18452907871)
- [Log Spigot](https://github.com/Mine-Source/Source-Chat/actions/runs/53266091300/artifacts/18452907873)

Esta evidencia acredita build, pruebas unitarias y smoke de arranque/comandos indicados. No acredita todavía el recorrido funcional completo con jugadores para cada plataforma.

## 4. Laboratorio de integración disponible

`.github/workflows/preproduction-integration.yml`:
- Acepta `workflow_dispatch` y push acotado a cambios relevantes en `main`, con timeout de 140 minutos.
- Construye y prueba el JAR en Java 21.
- Descarga Paper 1.21.11, LuckPerms, Vault, EssentialsX y PlaceholderAPI; verifica hashes cuando el proveedor los publica.
- Usa ocho clientes Mineflayer offline para escenarios funcionales y carga.
- Incluye permisos, economía Vault/EssentialsX, placeholders, SourceMail GUI/escrow y carga sintética de chat de hasta dos horas.
- Conserva logs, resumen de clientes, métricas del pipeline, heap y memoria nativa como artefactos.

Límites conocidos:
- Es Paper-only; no certifica esas integraciones en Purpur ni Spigot.
- El modo offline de los clientes no certifica autenticación online.
- La carga sintética no sustituye una prueba de comunidad real o una observación de varios días.
- El workflow histórico no utiliza secretos ni transporte real de Discord; la validación de Discord debe usar mocks locales, según la guía del laboratorio.
- El smoke Spigot actual comprueba bootstrap, no paridad de funciones ni interacción de jugadores.

## 5. Brechas y decisiones para las siguientes etapas

1. El README aún contenía afirmaciones obsoletas de que Spigot no era compatible y que Purpur seguía pendiente. Se corrigen en esta etapa para reflejar exactamente el alcance demostrado.
2. Hay documentación histórica de migración que conserva frases de etapas anteriores (por ejemplo, “certificación pendiente” y “bootstrap Spigot pendiente”). No se debe usar esa descripción antigua como estado actual; la evidencia de CI del commit auditado prevalece. La limpieza documental se realizará sin alterar resultados históricos.
3. La matriz original de esta auditoría no ejecutaba E2E con jugadores en Spigot o Purpur; esa brecha se cerró posteriormente en 4.3 y se repitió en la certificación funcional del 2 de enero de 2027.
4. La matriz de arranque no valida la configuración de producción del usuario, sus permisos, sus canales ni los plugins de su servidor.
5. No existe evidencia de un runner local/autohospedado conectado a esta sesión. Las pruebas reproducibles disponibles son los runners efímeros aislados de GitHub Actions; no se debe afirmar que fueron ejecutadas localmente en el PC del usuario.
6. No se modificará ni instalará nada en producción. La release 4.1.1 permanece intacta.

## 6. Criterio de salida de 4.1

- [x] Identificar toolchain y versión objetivo.
- [x] Identificar workflows, alcance y disparadores.
- [x] Verificar el commit auditado y sus ejecuciones.
- [x] Verificar que el JAR y los logs de cada plataforma se archivaron.
- [x] Documentar límites reales del entorno y las brechas de cobertura.
- [x] Corregir la matriz de compatibilidad pública del README.
- [ ] Ejecutar E2E funcional de jugadores en cada plataforma — etapa 4.3.
- [ ] Ejecutar integración y carga prolongada sobre el commit de certificación — etapa 4.5/4.7.
- [ ] Auditoría final y fijación de artefacto definitivo — etapa 4.8.

**Decisión:** el laboratorio de compilación y arranque multiplataforma está disponible y ya tiene una ejecución verde sobre el commit auditado. El Bloque 4 continúa; no se declara todavía certificación de producción.
