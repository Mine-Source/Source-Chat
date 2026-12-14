package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChatListenerPrivacyTest {

    @Test
    void publicSelectedChannelCanBeForwarded() {
        assertTrue(PaperChatListener.shouldForwardToDiscord(true, false, false));
    }

    @Test
    void unselectedChannelIsNeverForwarded() {
        assertFalse(PaperChatListener.shouldForwardToDiscord(false, false, true));
        assertFalse(PaperChatListener.shouldForwardToDiscord(false, true, true));
    }

    @Test
    void restrictedChannelsArePrivateByDefault() {
        assertFalse(PaperChatListener.shouldForwardToDiscord(true, true, false));
    }

    @Test
    void restrictedChannelRequiresExplicitOptIn() {
        assertTrue(PaperChatListener.shouldForwardToDiscord(true, true, true));
    }
}
