# API pública de SourceChat

SourceChat expone APIs Java versionadas para integraciones externas:

- **SourceChatAPI v1:** compatibilidad heredada para plugins Paper que trabajan con Adventure Component.
- **SourceChatPlatformAPI v1:** API neutral, sin Adventure ni tipos específicos de Paper.
- **SourceMailAPI:** envío y recepción de correo, adjuntos con escrow y consulta de bandeja.

Los servicios se registran en Bukkit Services Manager y también están disponibles desde la instancia del plugin.

## Obtener las APIs

### API neutral recomendada

```java
RegisteredServiceProvider<SourceChatPlatformAPI> registration =
        Bukkit.getServicesManager().getRegistration(SourceChatPlatformAPI.class);

if (registration != null) {
    SourceChatPlatformAPI api = registration.getProvider();
    if (api.apiVersion() >= 1) {
        int delivered = api.sendToChannel(player, "global", "El evento comenzará pronto.");
    }
}
```

También puedes usar `SourceChat#platformApi()`.

Consulta [SourceChatPlatformAPI v1](api/SOURCECHAT_PLATFORM_API.md) para el contrato completo.

### API Adventure heredada

```java
RegisteredServiceProvider<SourceChatAPI> registration =
        Bukkit.getServicesManager().getRegistration(SourceChatAPI.class);

if (registration != null) {
    SourceChatAPI api = registration.getProvider();
    if (api.apiVersion() >= 1) {
        int delivered = api.sendToChannel(
                player, "global",
                Component.text("El evento comenzará en 30 segundos.")
        );
    }
}
```

También está disponible mediante `SourceChat#api()`. Se conserva para no romper integraciones Paper existentes; los plugins nuevos deben preferir la API neutral.

### SourceMailAPI

Obtén `SourceMailAPI` con `Bukkit.getServicesManager().getRegistration(SourceMailAPI.class)` o mediante `SourceChat#mailApi()`. Permite enviar correo de texto, adjuntar objetos mediante el escrow de SourceMail, reclamar adjuntos y consultar la bandeja. Adjuntar requiere `sourcechat.mail.use` y `sourcechat.mail.attach`; reclamar requiere `sourcechat.mail.use`. Respeta las restricciones de hilo documentadas en sus métodos. Las lecturas de bandeja y no leídos lanzan `IllegalStateException` si `mail.yml` está dañado o el almacenamiento quedó en solo lectura: no devuelven una bandeja vacía que pueda confundirse con datos válidos.

## Política de canales

Ambas APIs de chat comparten el mismo enrutador de destinatarios. Se respetan permisos, mundos, radio, separación por grupos de mundo, chat oculto, mute global, mute de canal e ignorados.

Las APIs publican mensajes de sistema confiables. No suplantan mensajes de jugadores ni ejecutan moderación, filtros de chat, formato de jugador, tokens, cosméticos, logging ni reenvío a Discord. El plugin integrador debe decidir cuándo publicar.

## Restricciones importantes

- Todos los métodos que consultan jugadores, mundos, perfiles o canales deben llamarse desde el hilo principal. Si se invocan desde otro hilo, la API lanza `IllegalStateException`.
- `SourceChatPlatformAPI.sendToChannel(Player, String, String)` trata el contenido como texto literal: no interpreta MiniMessage, legacy codes ni HTML.
- `sendDocumentToChannel` acepta `MessageDocument` con segmentos neutrales; no marques contenido de usuario como markup confiable.
- Los datos devueltos por `channels()` y `channel()` son snapshots; vuelve a consultar después de una recarga de SourceChat.
- Comprueba `apiVersion()` antes de depender de funciones futuras. No accedas a clases internas ni uses reflexión.

## Compatibilidad

- **SourceChatPlatformAPI v1:** registrada en Paper, Purpur y Spigot 1.21.11. Es la opción recomendada para integraciones que necesiten enviar mensajes a canales sin depender de Adventure.
- **SourceChatAPI v1:** API heredada basada en Adventure; disponible únicamente en Paper y Purpur.
- **SourceMailAPI:** servicio de correo y adjuntos transaccionales; disponible únicamente en Paper y Purpur. El módulo Mail no se inicializa en el backend nativo Spigot.
- **ChatBots y flujos conversacionales:** módulos Paper/Purpur; no forman parte del runtime nativo Spigot.

El backend Spigot usa Bukkit/Bungee y no carga clases Adventure/Paper. La presencia de `SourceChatPlatformAPI` en Spigot no implica que los módulos Paper-only o `SourceMailAPI` estén disponibles allí.
