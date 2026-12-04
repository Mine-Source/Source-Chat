package dev.minesource.sourcechat;

import org.bukkit.configuration.file.YamlConfiguration;

import java.util.List;
import java.util.Map;

/**
 * Configuración de los minijuegos de chat: chatgames/games.yml. Si a ese archivo le falta una clave se mira el
 * apartado "games:" del config.yml de versiones anteriores y, si tampoco está, se usa el valor de fábrica.
 */
final class GameCfg {

    private final SourceChat plugin;
    private YamlConfiguration y;

    GameCfg(SourceChat plugin) {
        this.plugin = plugin;
        reload();
    }

    void reload() {
        y = Cfg.load(plugin, "chatgames/games.yml");
    }

    boolean has(String path) {
        return y.contains(path) || plugin.getConfig().contains("games." + path);
    }

    int getInt(String path, int def) {
        return y.contains(path) ? y.getInt(path, def) : plugin.getConfig().getInt("games." + path, def);
    }

    long getLong(String path, long def) {
        return y.contains(path) ? y.getLong(path, def) : plugin.getConfig().getLong("games." + path, def);
    }

    double getDouble(String path, double def) {
        return y.contains(path) ? y.getDouble(path, def) : plugin.getConfig().getDouble("games." + path, def);
    }

    boolean getBoolean(String path, boolean def) {
        return y.contains(path) ? y.getBoolean(path, def) : plugin.getConfig().getBoolean("games." + path, def);
    }

    String getString(String path, String def) {
        return y.contains(path) ? y.getString(path, def) : plugin.getConfig().getString("games." + path, def);
    }

    List<String> getStringList(String path) {
        return y.contains(path) ? y.getStringList(path) : plugin.getConfig().getStringList("games." + path);
    }

    List<Map<?, ?>> getMapList(String path) {
        return y.contains(path) ? y.getMapList(path) : plugin.getConfig().getMapList("games." + path);
    }
}
