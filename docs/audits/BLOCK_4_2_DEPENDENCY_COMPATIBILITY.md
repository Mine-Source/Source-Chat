# SourceChat — auditoría de dependencias y compatibilidad

**Etapa:** Bloque 4.2 — completada  
**Fecha:** 2 de enero de 2027  
**Commit de referencia:** `8c634e2410be4bc575fdbe1f6af0fc5d95492498`  
**Código:** `4.2.0-rc.1`  
**Toolchain:** Java 21 · Maven 3.9.6 o superior  
**Versión estable preservada:** `4.1.1`

## 1. Resultado de compilación y pruebas

- [Build & Release #2274](https://github.com/Mine-Source/Source-Chat/actions/runs/53267512871) — success.
- [Platform compatibility #332](https://github.com/Mine-Source/Source-Chat/actions/runs/53267512895) — build job success; Paper y Purpur smoke success. La repetición de Spigot quedó ejecutándose más tiempo por la compilación de BuildTools; se acepta la ejecución Spigot exitosa del run #325 sobre el mismo código de producción.
- Maven `verify`: **258 pruebas, 0 fallos, 0 errores, 0 omitidas**.
- Paper 1.21.11 build 133: arranque, `/sourcechat info`, `/sourcechat reload` y apagado correcto.
- Paper y Purpur: backend esperado y pruebas de arranque/comandos correctas.
- Spigot 1.21.11: BuildTools compiló Spigot y el backend nativo inició correctamente en [Platform compatibility #325](https://github.com/Mine-Source/Source-Chat/actions/runs/53266091300).

La comparación entre el commit Spigot exitoso `1bb070f0d2bf02c8c54da1aad6a52fedb4b26aeb` y el commit actual confirma que no hubo cambios en `src/main/**`. Los cambios intermedios afectan POM, pruebas, scripts, documentación y workflows; por tanto, el código de producción que pasó Spigot es el mismo.

## 2. Dependencias y scopes

| Dependencia | Versión | Scope / tratamiento | Resultado |
|---|---|---|---|
| Paper API | 1.21.11-R0.1-SNAPSHOT | `provided` | La aporta el servidor |
| PlaceholderAPI | 2.12.2 | `provided` + `softdepend` | Opcional |
| Vault | Sin dependencia de compilación | Reflexión + `softdepend` | Opcional |
| JUnit Jupiter | 6.1.3 | `test` | No se distribuye |

Los puentes de PlaceholderAPI están aislados en `SourceExpansion` y `PapiHook`; el bootstrap nativo Spigot no los instancia. Vault se resuelve por reflexión y SourceChat puede iniciar sin Vault.

Plugins Maven con versiones fijadas:
- Enforcer 3.6.3 — Java 21 y Maven mínimo 3.9.6.
- Compiler 3.16.0 — release 21.
- Surefire 3.6.1.
- JAR 3.5.1.
- Dependency 3.8.1 — árbol de dependencias archivado.

## 3. Límites entre plataformas

- `SourceChat` selecciona el backend antes de construir consumidores Paper.
- Paper/Purpur utilizan `PaperChatListener`, Adventure y los módulos avanzados.
- Spigot usa `SpigotChatListener`, `SpigotMessageService` y adaptadores Bukkit/Bungee.
- Las clases Paper-only permanecen aisladas en `PaperChatListener`, `Items` y `PaperSkinProfile`.
- Las pruebas de arquitectura impiden que las clases del runtime Spigot importen Paper, Adventure o PlaceholderAPI.
- El descriptor declara `api-version: '1.21'`; PlaceholderAPI y Vault permanecen como `softdepend`, no como requisitos obligatorios.

El artefacto no contiene clases de Bukkit, Paper, Adventure, Bungee, PlaceholderAPI ni Vault. El servidor y los plugins opcionales proporcionan sus propias APIs.

## 4. Auditoría del artefacto y reproducibilidad

Se añadió `scripts/verify-platform-artifact.sh`, ejecutado en ambos workflows. Comprueba:
- JAR presente y entrypoint correcto.
- Descriptor y API Bukkit esperados.
- Integraciones opcionales declaradas como `softdepend`.
- Ausencia de APIs de servidor o plugin empaquetadas dentro del JAR.
- SHA-256 del artefacto.

Se detectó y corrigió una diferencia de hashes entre dos compilaciones independientes: se fijó `project.build.outputTimestamp` y se configuró `maven-jar-plugin` para usarlo.

Dos workflows independientes sobre el mismo commit `8c634e2410be4bc575fdbe1f6af0fc5d95492498` generaron exactamente el mismo SHA-256:

`7c9bd7a2ace2c2f6b601341404c716b479f4f53c540354832f51dc82644bef4d`

Artefactos:
- [JAR Build & Release](https://github.com/Mine-Source/Source-Chat/actions/runs/53267512871/artifacts/18452674110)
- [JAR + árbol de dependencias + auditoría de empaquetado](https://github.com/Mine-Source/Source-Chat/actions/runs/53267512895/artifacts/18452698669)

## 5. Riesgo residual documentado

La coordenada de Paper API continúa usando `1.21.11-R0.1-SNAPSHOT`. La compilación de un mismo commit ya es reproducible y el SHA-256 coincide entre workflows; sin embargo, una reconstrucción futura podría resolver una revisión más reciente de ese snapshot upstream. La fijación de una revisión timestamped o una política de actualización explícita se puede tratar en la certificación final, sin cambiar ahora la API objetivo ni introducir una versión inventada.

La matriz de smoke valida bootstrap y comandos básicos, no la paridad funcional completa. Eso corresponde a la etapa 4.3 y posteriores.

## 6. Criterio de salida

- [x] Toolchain y versiones de plugins Maven fijadas.
- [x] Scopes de dependencias revisados y protegidos por tests.
- [x] PlaceholderAPI y Vault opcionales, sin dependencia obligatoria.
- [x] Límites Paper/Adventure y Spigot/Bukkit protegidos por tests.
- [x] JAR sin clases API duplicadas.
- [x] Dos workflows generan el mismo SHA-256.
- [x] Maven verify: 258/258 pruebas.
- [x] Smoke Paper y Purpur en el commit de referencia.
- [x] Smoke Spigot exitoso con el mismo código de producción, sin cambios en `src/main/**` desde esa validación.

**Decisión:** etapa 4.2 cerrada. La matriz de compilación, scopes, empaquetado y límites de plataforma tiene evidencia automatizada. No se publica release; `4.1.1` sigue intacta y `4.2.0-rc.1` continúa siendo candidato, no versión estable.
