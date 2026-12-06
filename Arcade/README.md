# Arcade — código fuente archivado

Este directorio conserva el código del Arcade que se retiró de SourceChat en la actualización de diciembre de 2026.

## Contenido

- `src/main/java/dev/minesource/sourcechat/Arcade.java`: implementación original de los 11 minijuegos de inventario.
- `src/main/resources/chatgames/arcade.yml`: configuración de juegos, recompensas, apuestas y automatización.
- `src/main/resources/menus/arcade.yml`: diseño configurable del menú.

## Importante: archivo de recuperación, no plugin independiente

Este código se conserva como punto de partida para desarrollar otro plugin. **No se puede compilar ni instalar por sí solo**: la clase original depende de tipos y servicios internos de SourceChat, entre ellos `SourceChat`, `GameManager`, `Profile`, `Gui`, `Menus`, `Items`, `Cfg` y `Settings`, además de Paper/Bukkit y Adventure.

Para convertirlo en un plugin separado habrá que extraer/adaptar esas dependencias, crear su propio `JavaPlugin`, comandos, permisos, persistencia, economía y ciclo de vida; no debe copiarse directamente a otro proyecto esperando que compile.

## Juegos incluidos

Memoria, luces, puzzle deslizante, colores, topos, regalo sorpresa, patrón, reacción, tragaperras, ruleta y blackjack.

## Procedencia

Los tres archivos se recuperaron sin modificaciones desde el commit anterior a su retirada en SourceChat. Se mantienen fuera de `src/main` del plugin para que no formen parte del JAR ni se activen accidentalmente.

