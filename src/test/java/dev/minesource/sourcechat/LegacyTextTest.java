package dev.minesource.sourcechat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LegacyTextTest {

    @Test
    void convertsLegacyColorsAndDecorations() {
        assertEquals("<green>Green <bold>bold<reset> plain",
                LegacyText.toMini("&aGreen &lbold&r plain"));
    }

    @Test
    void convertsHexAndSectionSignCodes() {
        assertEquals("<#12AbEF>Hex <red>red",
                LegacyText.toMini("&#12AbEFHex §cred"));
    }

    @Test
    void preservesUnknownCodesAndOrdinaryText() {
        assertEquals("Fish &x &z", LegacyText.toMini("Fish &x &z"));
        assertEquals("plain text", LegacyText.toMini("plain text"));
    }

    @Test
    void handlesTrailingAmpersandsMalformedHexAndMixedCaseCodes() {
        assertEquals("tail & <green>ok", LegacyText.toMini("tail & &Aok"));
        assertEquals("&#12345 &x", LegacyText.toMini("&#12345 &x"));
        assertEquals("<#ABCDEF>hex", LegacyText.toMini("&#ABCDEFhex"));
    }

    @Test
    void convertsSectionSignWithoutAmpersandCodes() {
        assertEquals("<yellow>warning", LegacyText.toMini("§ewarning"));
    }

    @Test
    void handlesNullAndEmptyInput() {
        assertNull(LegacyText.toMini(null));
        assertEquals("", LegacyText.toMini(""));
    }
}
