package studio.pvf.sceneedit;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class CashShopDocumentTest {
    private final String text = "[item]\r\n100001 7274 1 0 0 100 `+10 Ticket` 0 0 // keep\r\n"
            + "100001 7275 2 0 0 200 `Gift` 1 0\r\n[/item]\r\n[gift disallowance]\r\n100001\r\n[/gift disallowance]\r\n";

    @Test void editsAFieldPreservingDuplicatesCommentsAndRestrictions() throws Exception {
        var shop = CashShopDocument.parse(text, false);
        assertEquals(2, shop.rows().size());
        assertFalse(shop.lastCandidate(0));
        assertTrue(shop.lastCandidate(1));
        assertEquals("gift disallowance", shop.rules().get(0).section());
        var edit = shop.change(0, 2, "8");
        assertEquals(text.replace("7274 1", "7274 8"), edit.applyTo(text));
        assertThrows(IOException.class, () -> shop.change(0, 2, "-1"));
        assertEquals(text.replace("100001\r\n[/gift", "100002\r\n[/gift"), shop.changeRule(0, "100002").applyTo(text));
        assertEquals(text.replace("Gift", "礼物"), shop.change(1, 6, "礼物").applyTo(text));
        assertThrows(IOException.class, () -> edit.applyTo(text + " "));
    }

    @Test void decodesPackedSectionsAndPreservesUnknownAndSentinelRows() throws Exception {
        String pack = "[avatar]\n11 22 3 0 0 -1 -1 22 4 0 0 -1\n[/avatar]\n"
                + "[package] 33 44 0 0 350 `package` 0 0 -1 -1 [/package]\n"
                + "[other] @9(20) [/other]";
        var shop = CashShopDocument.parse(pack, true);
        assertEquals(3, shop.rows().size());
        assertFalse(shop.lastCandidate(1));
        assertEquals(pack.replace("350", "360"), shop.change(2, 4, "360").applyTo(pack));
        assertEquals(pack.replace("`package`", "`p\\`kg`"), shop.change(2, 5, "p`kg").applyTo(pack));
        assertThrows(IOException.class, () -> shop.change(2, 0, "-2"));
        assertFalse(shop.notes().isEmpty());
    }

    @Test void reportsAnUnsupportedRecordWithoutInventingWritableFields() throws Exception {
        String sample = "[item]\n12 10 1 0 0 100 `ok` 0 0\n12 10 ?\n[/item]";
        var shop = CashShopDocument.parse(sample, false);
        assertEquals(1, shop.rows().size());
        assertFalse(shop.notes().isEmpty());
        var packed = CashShopDocument.parse(sample, true);
        assertTrue(packed.rows().isEmpty());
        assertFalse(packed.notes().isEmpty());
    }

    @Test void acceptsNativeUnclosedGiftLimitAndAvatarCoinShelf() throws Exception {
        String shopText = "[max gift count] 10\n[avatar coin] 9503 202 20 0 0 500 `coin` 0 0 [/avatar coin]";
        var shop = CashShopDocument.parse(shopText, true);
        assertEquals("10", shop.rules().get(0).token().raw());
        assertEquals("avatar coin", shop.rows().get(0).section());
    }
}
