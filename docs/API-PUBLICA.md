# API pública de SourceChat

SourceChat expone una API Java versionada para integraciones de otros plugins. Está registrada en Bukkit Services Manager bajo SourceChatAPI.class; también puede consultarse desde la instancia del plugin mediante SourceChat#api().

## Obtener el servicio

```java
RegisteredServiceProvider<SourceChatAPI> registration =
        Bukkit.getServicesManager().getRegistration(SourceChatAPI.class);

if (registration != null) {
    SourceChatAPI api = registration.getProvider();
    if (api.apiVersion() >= 1) {
        // usar la API
    }
}
```

Añade SourceChat como dependencia opcional o dependencia de plugin según lo que requiera tu integración.

## Canales

- apiVersion(): versión entera de la API pública.
- channels(): instantánea inmutable de los canales configurados.
- channel(id): busca un canal por ID, sin fallback silencioso.
- canUseChannel(player, id): comprueba permiso y restricción de mundos del canal.
- sendToChannel(sender, id, component): publica un componente de sistema y devuelve cuántos jugadores lo recibieron.

Ejemplo:

```java
int delivered = api.sendToChannel(
        player,
        "global",
        Component.text("El evento comenzará en 30 segundos.")
);
```

## Restricciones importantes

- Todos los métodos que consultan jugadores, mundos, perfiles o canales deben llamarse desde el hilo principal del servidor. Si se invocan desde otro hilo, la API lanza IllegalStateException.
- sendToChannel respeta permiso, mundos, radio, separación por grupos de mundo, chat oculto e ignorados.
- Es una vía de publicación para plugins de confianza: no suplanta mensajes de jugadores y no ejecuta moderación, filtros, formato, tokens, cosméticos, registros ni reenvío a Discord. El plugin integrador debe construir un Component seguro y decidir cuándo publicarlo.
- Los datos devueltos por channels() y channel() son snapshots; vuelve a consultar después de una recarga de SourceChat.
- La API es pequeña y versionada. Se añadirán métodos solo cuando exista un contrato compatible y estable.

## Compatibilidad

La versión inicial es API_VERSION = 1. Comprueba apiVersion() antes de depender de funciones futuras. No accedas a clases internas de SourceChat ni uses reflexión: no forman parte del contrato público.
