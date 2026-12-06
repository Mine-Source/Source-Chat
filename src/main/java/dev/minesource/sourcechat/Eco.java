package dev.minesource.sourcechat;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Economía. Moneda interna por defecto (sin dependencias). Si hay un plugin de economía compatible con
 * Vault y economy.provider es auto o vault, se usa su saldo (acceso por reflexión: sin compilar contra Vault).
 */
final class Eco {

    private final SourceChat plugin;
    private Object vault;
    private Method has, balance, withdraw, deposit;
    private boolean tried;

    Eco(SourceChat plugin) {
        this.plugin = plugin;
    }

    private String provider() {
        return plugin.getConfig().getString("economy.provider", "auto").toLowerCase(Locale.ROOT);
    }

    /** Intenta enlazar Vault de forma perezosa (los proveedores se registran después de cargar los plugins). */
    private boolean vault() {
        if (provider().equals("internal")) return false;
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
        return provider().equals("vault") ? "Vault (no disponible)" : "internal";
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
        if (provider().equals("vault")) return 0L;
        return plugin.profiles().of(p).coins;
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
        if (provider().equals("vault")) return false;
        Profile pr = plugin.profiles().of(p);
        synchronized (pr) {
            if (pr.coins < amount) return false;
            pr.coins -= amount;
        }
        plugin.profiles().touch();
        return true;
    }

    void deposit(OfflinePlayer p, long amount) {
        if (amount <= 0) return;
        if (vault()) {
            try {
                Object result = deposit.invoke(vault, p, (double) amount);
                try {
                    boolean success = (Boolean) result.getClass().getMethod("transactionSuccess").invoke(result);
                    if (!success) plugin.getLogger().warning("Vault rechazó el depósito; no se acreditó moneda interna.");
                } catch (ReflectiveOperationException ex) {
                    plugin.getLogger().warning("No se pudo confirmar el depósito de Vault: " + ex.getMessage());
                }
                return;
            } catch (Throwable ex) {
                plugin.getLogger().warning("Vault falló al ingresar; no se acreditará moneda interna: " + ex.getMessage());
                return;
            }
        }
        if (provider().equals("vault")) return;
        Profile pr = plugin.profiles().of(p);
        synchronized (pr) {
            pr.coins += amount;
        }
        plugin.profiles().touch();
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
        if (provider().equals("vault")) return false;
        Profile pr = plugin.profiles().of(p);
        synchronized (pr) {
            pr.coins = target;
        }
        plugin.profiles().touch();
        return true;
    }

    String fmt(long amount) {
        return amount + " " + plugin.getConfig().getString("economy.symbol", "⛁");
    }
}
