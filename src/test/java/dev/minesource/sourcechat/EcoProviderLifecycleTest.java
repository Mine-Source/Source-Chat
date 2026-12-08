package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EcoProviderLifecycleTest {
    @Test
    void cachedProviderMustMatchTheCurrentlyRegisteredService() {
        Object provider = new Object();
        assertTrue(Eco.isCurrentProvider(provider, provider));
        assertFalse(Eco.isCurrentProvider(provider, new Object()));
        assertFalse(Eco.isCurrentProvider(null, provider));
    }

    @Test
    void cachedVaultApiMustBelongToTheCurrentlyEnabledVaultClassLoader() {
        ClassLoader current = String.class.getClassLoader();
        assertTrue(Eco.isSameClassLoader(String.class, current));
        assertFalse(Eco.isSameClassLoader(null, current));
        assertFalse(Eco.isSameClassLoader(String.class, new ClassLoader() { }));
    }
}
