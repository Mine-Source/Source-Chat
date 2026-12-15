# SourceChatPlatformAPI

API pública neutral para integraciones de SourceChat que no deben depender de Adventure ni de APIs específicas de Paper.

- Versión actual: `1`.
- Servicio Bukkit: `SourceChatPlatformAPI.class`.
- También disponible desde `SourceChat.platformApi()`.
- Todas las operaciones de canal deben ejecutarse en el hilo principal.
- Los métodos de publicación devuelven la cantidad de receptores elegibles.

## Obtener el servicio

```java
RegisteredServiceProvider<SourceChatPlatformAPI> registration =
        Bukkit.getServicesManager().getRegistration(SourceChatPlatformAPI.class);

if (registration != null) {
    SourceChatPlatformAPI api = registration.getProvider();
    int delivered = api.sendToChannel(player, "global", "Mensaje literal");
}
```

## Publicar texto literal

`sendToChannel(Player, String, String)` trata todo el contenido como texto plano. No interpreta MiniMessage, legacy codes ni HTML. Un texto como `<red>Hola</red>` se muestra literalmente.

## Publicar un documento neutral

`sendDocumentToChannel(Player, String, MessageDocument)` permite segmentos neutrales ordenados, texto literal, placeholders tipados, identidad dinámica y acciones. Los valores no confiables nunca deben marcarse como markup confiable.

## Política de entrega

La publicación comparte la misma política de destinatarios que la API Adventure existente:

- El emisor debe estar conectado, tener permiso y poder usar el canal.
- Se respetan chat desactivado, mute global y mute del canal.
- Se respetan world-chat groups, restricciones por mundo y radio.
- Se respetan el chat oculto y las listas de ignorados, salvo permisos de bypass.
- No suplanta a otro jugador ni ejecuta moderación, formateo, expansión de tokens, logging o retransmisión Discord.

## Compatibilidad

`SourceChatAPI` se conserva para integraciones Paper/Adventure existentes. Las integraciones nuevas deben preferir `SourceChatPlatformAPI`.

La interfaz nueva no implica que Spigot ya esté soportado: el runtime actual sigue rechazando Spigot sin Adventure. El backend Spigot y el listener `AsyncPlayerChatEvent` siguen pendientes de implementación y validación.
