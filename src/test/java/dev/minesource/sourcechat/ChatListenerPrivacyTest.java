package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChatListenerPrivacyTest {

    @Test
    void publicSelectedChannelCanBeForwarded() {
        assertTrue(ChatMessageEngine.shouldForwardToDiscord(true, false, false));
    }

    @Test
    void unselectedChannelIsNeverForwarded() {
        assertFalse(ChatMessageEngine.shouldForwardToDiscord(false, false, true));
        assertFalse(ChatMessageEngine.shouldForwardToDiscord(false, true, true));
    }

    @Test
    void restrictedChannelsArePrivateByDefault() {
        assertFalse(ChatMessageEngine.shouldForwardToDiscord(true, true, false));
    }

    @Test
    void restrictedChannelRequiresExplicitOptIn() {
        assertTrue(ChatMessageEngine.shouldForwardToDiscord(true, true, true));
    }
}
