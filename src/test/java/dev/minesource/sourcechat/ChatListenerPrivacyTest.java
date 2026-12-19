package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChatListenerPrivacyTest {

    @Test
    void publicSelectedChannelCanBeForwarded() {
        assertTrue(ChatListener.shouldForwardToDiscord(true, false, false));
    }

    @Test
    void unselectedChannelIsNeverForwarded() {
        assertFalse(ChatListener.shouldForwardToDiscord(false, false, true));
        assertFalse(ChatListener.shouldForwardToDiscord(false, true, true));
    }

    @Test
    void restrictedChannelsArePrivateByDefault() {
        assertFalse(ChatListener.shouldForwardToDiscord(true, true, false));
    }

    @Test
    void restrictedChannelRequiresExplicitOptIn() {
        assertTrue(ChatListener.shouldForwardToDiscord(true, true, true));
    }
}
