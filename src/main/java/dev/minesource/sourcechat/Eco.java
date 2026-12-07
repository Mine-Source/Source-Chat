package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Puente opcional a Vault. SourceChat no mantiene saldos propios ni crea una segunda economía.
 * Los pagos solo funcionan cuando existe un proveedor Vault registrado.
 */
final class Eco {

    private final SourceChat plugin;
    private Object vault;
    private Method has, balance, withdraw, deposit;
    private boolean tried;
    private boolean invalidProviderLogged;

    Eco(SourceChat plugin) {
        this.plugin = plugin;
    }

    static String normalizeProvider(String raw) {
        String value = raw == null ? "auto" : raw.trim().toLowerCase(Locale.ROOT);
        return value.equals("auto") || value.equals("vault") || value.equals("disabled") ? value : "invalid";
    }

    private String provider() {
        String raw = plugin.getConfig().getString("economy.provider", "auto");
        String value = normalizeProvider(raw);
        if (!value.equals("invalid")) return value;
        if (!invalidProviderLogged) {
            invalidProviderLogged = true;
            plugin.getLogger().severe("economy.provider inválido ('" + raw
                    + "'). La economía queda bloqueada para evitar mezclar saldos; usa auto, vault o disabled.");
        }
        return value;
    }

    /** Intenta enlazar Vault de forma perezosa (los proveedores se registran después de cargar los plugins). */
    private boolean vault() {
        String configured = provider();
        if (configured.equals("disabled") || configured.equals("invalid")) return false;
        if (vault != null) return true;
        if (tried && !Bukkit.getPluginManager().isPluginEnabled("Vault")) return false;
        tried = true;
        try {
            Class<?> eco = Class.forName("net.milkbowl.vault.economy.Economy");
            RegisteredServiceProvider<?> rsp = Bukkit.getServicesManager().getRegistration(eco);
            if (rsp == null) return false;
            Object prov = rsp.getProvider();
            has = eco.getMethod("has", OfflinePlayer.class, double.class);
            balance = eco.getMethod("getBalance", OfflinePlayer.class);
            withdraw = eco.getMethod("withdrawPlayer", OfflinePlayer.class, double.class);
            deposit = eco.getMethod("depositPlayer", OfflinePlayer.class, double.class);
            vault = prov;
            return true;
        } catch (Throwable ex) {
            return false;
        }
    }

    String providerName() {
        if (vault()) return "Vault";
        String configured = provider();
        if (configured.equals("disabled")) return "desactivada";
        if (configured.equals("invalid")) return "desactivada (configuración inválida)";
        return "Vault (no disponible)";
    }

    long balance(OfflinePlayer p) {
        if (vault()) {
            try {
                return Math.max(0L, ((Number) balance.invoke(vault, p)).longValue());
            } catch (Throwable ex) {
                plugin.getLogger().warning("Vault falló al consultar el saldo; no se mezclará con la moneda interna: " + ex.getMessage());
                return 0L;
            }
        }
        return 0L;
    }

    /** Cobra; false si no alcanza el saldo. */
    boolean withdraw(OfflinePlayer p, long amount) {
        if (amount <= 0) return true;
        if (vault()) {
            try {
                if (!(Boolean) has.invoke(vault, p, (double) amount)) return false;
                Object res = withdraw.invoke(vault, p, (double) amount);
                return (Boolean) res.getClass().getMethod("transactionSuccess").invoke(res);
            } catch (Throwable ex) {
                plugin.getLogger().warning("Vault falló al cobrar; operación cancelada sin usar la moneda interna: " + ex.getMessage());
                return false;
            }
        }
        return false;
    }

    boolean deposit(OfflinePlayer p, long amount) {
        if (amount <= 0) return true;
        if (vault()) {
            try {
                Object result = deposit.invoke(vault, p, (double) amount);
                boolean success = (Boolean) result.getClass().getMethod("transactionSuccess").invoke(result);
                if (!success) plugin.getLogger().warning("Vault rechazó el depósito.");
                return success;
            } catch (Throwable ex) {
                plugin.getLogger().warning("Vault falló al ingresar: " + ex.getMessage());
                return false;
            }
        }
        return false;
    }

    /** Fija el saldo de la economía activa (admin), sin escribir en la moneda interna si Vault está activo. */
    boolean set(OfflinePlayer p, long amount) {
        long target = Math.max(0L, amount);
        if (vault()) {
            try {
                double current = ((Number) balance.invoke(vault, p)).doubleValue();
                double delta = target - current;
                if (delta > 0) {
                    Object result = deposit.invoke(vault, p, delta);
                    return (Boolean) result.getClass().getMethod("transactionSuccess").invoke(result);
                }
                if (delta < 0) {
                    double remove = -delta;
                    if (!(Boolean) has.invoke(vault, p, remove)) return false;
                    Object result = withdraw.invoke(vault, p, remove);
                    return (Boolean) result.getClass().getMethod("transactionSuccess").invoke(result);
                }
                return true;
            } catch (Throwable ex) {
                plugin.getLogger().warning("Vault falló al fijar el saldo; no se modificó la moneda interna: " + ex.getMessage());
                return false;
            }
        }
        return false;
    }

    String fmt(long amount) {
        return amount + " " + plugin.getConfig().getString("economy.symbol", "⛁");
    }
}
