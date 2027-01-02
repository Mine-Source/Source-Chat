package dev.minesource.sourcechat;

import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ChannelProfileFunctionalTest {

    @Test
    void publicChannelIsAvailableWithoutExtraPermission() {
        Player player = player(Set.of(), "world");
        Channel global = channel("global", "", List.of());
        assertTrue(global.canUse(player));
    }

    @Test
    void restrictedChannelRequiresPermissionToReadAndWrite() {
        Channel staff = channel("staff", "sourcechat.channel.staff", List.of());
        assertFalse(staff.canUse(player(Set.of(), "world")));
        assertTrue(staff.canUse(player(Set.of("sourcechat.channel.staff"), "world")));
    }

    @Test
    void worldRestrictedChannelRejectsPlayersOutsideConfiguredWorlds() {
        Channel survival = channel("survival", "", List.of("world", "world_nether"));
        assertTrue(survival.canUse(player(Set.of(), "world")));
        assertTrue(survival.canUse(player(Set.of(), "world_nether")));
        assertFalse(survival.canUse(player(Set.of(), "world_the_end")));
    }

    @Test
    void permissionAndWorldRestrictionsMustBothPass() {
        Channel staff = channel("staff", "sourcechat.channel.staff", List.of("world"));
        assertFalse(staff.canUse(player(Set.of("sourcechat.channel.staff"), "world_nether")));
        assertFalse(staff.canUse(player(Set.of(), "world")));
        assertTrue(staff.canUse(player(Set.of("sourcechat.channel.staff"), "world")));
    }

    @Test
    void profileDefaultsAreUsableAndPreferencesAreIndependent() {
        Profile profile = new Profile();
        assertTrue(profile.chat);
        assertTrue(profile.messages);
        assertTrue(profile.mentions);
        assertTrue(profile.sounds);
        assertTrue(profile.isDefault());

        profile.chat = false;
        assertFalse(profile.chat);
        assertTrue(profile.messages);
        assertFalse(profile.isDefault());

        profile.chat = true;
        profile.messages = false;
        assertFalse(profile.isDefault());
    }

    @Test
    void ignoredPlayersAndChannelMutesAreScopedToTheProfile() {
        Profile first = new Profile();
        Profile second = new Profile();
        UUID ignored = UUID.randomUUID();

        first.ignored.add(ignored);
        first.channelMutes.put("staff", Long.MAX_VALUE);

        assertTrue(first.ignored.contains(ignored));
        assertFalse(second.ignored.contains(ignored));
        assertEquals(Long.MAX_VALUE, first.channelMutedUntil("staff"));
        assertEquals(0L, second.channelMutedUntil("staff"));
    }

    @Test
    void expiredChannelMuteIsRemovedAndDoesNotBlockFutureMessages() {
        Profile profile = new Profile();
        profile.channelMutes.put("local", System.currentTimeMillis() - 1_000L);

        assertEquals(0L, profile.channelMutedUntil("local"));
        assertFalse(profile.channelMutes.containsKey("local"));
    }

    private static Channel channel(String id, String permission, List<String> worlds) {
        return new Channel(id, id, permission, -1, false, "", "", worlds, 0);
    }

    private static Player player(Set<String> permissions, String worldName) {
        World world = (World) Proxy.newProxyInstance(World.class.getClassLoader(),
                new Class<?>[]{World.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getName")) return worldName;
                    return defaultValue(method.getReturnType());
                });
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
                new Class<?>[]{Player.class}, (proxy, method, args) -> {
                    if (method.getName().equals("hasPermission")) return permissions.contains(args[0]);
                    if (method.getName().equals("getWorld")) return world;
                    if (method.getName().equals("getUniqueId")) return UUID.nameUUIDFromBytes("functional-test".getBytes());
                    return defaultValue(method.getReturnType());
                });
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive() || type == void.class) return null;
        if (type == boolean.class) return false;
        if (type == char.class) return '\0';
        if (type == byte.class) return (byte) 0;
        if (type == short.class) return (short) 0;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0F;
        return 0D;
    }
}
