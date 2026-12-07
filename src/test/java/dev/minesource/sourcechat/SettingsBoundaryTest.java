package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsBoundaryTest {

    @Test
    void staffCommunicationChannelsAreReservedForSourceAdmin() {
        assertTrue(Settings.isReservedStaffChannel("admin"));
        assertTrue(Settings.isReservedStaffChannel("STAFF"));
        assertFalse(Settings.isReservedStaffChannel("global"));
        assertFalse(Settings.isReservedStaffChannel("trade"));
        assertFalse(Settings.isReservedStaffChannel(null));
    }
}
