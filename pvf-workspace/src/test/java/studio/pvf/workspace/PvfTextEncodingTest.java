package studio.pvf.workspace;

import org.junit.jupiter.api.Test;
import studio.pvf.core.PvfFormat;
import java.nio.charset.Charset;
import static org.junit.jupiter.api.Assertions.*;

class PvfTextEncodingTest {
    @Test void restoresTheEncodingOfReferencedNamesWithoutDecodingBinaryTokensAsText() {
        Charset korean = Charset.forName("MS949");
        byte[] reference = {(byte)0xb0,(byte)0xd0,7,(byte)0xff,0,0,0,2,20,0,0,0};
        assertEquals(korean,PvfTextEncoding.restoredCharset(PvfFormat.UUID, "npcname.lst", reference, korean, true));
    }

    @Test void restoresOldDefaultTabsAndPreservesExplicitChoicesAndSavedDraftEncodings() {
        Charset korean = Charset.forName("MS949"), big5 = Charset.forName("Big5");
        byte[] raw = "[entering title] // 타이틀로 사용할 애니메이션".getBytes(korean);
        assertEquals(korean, PvfTextEncoding.restoredCharset(PvfFormat.UUID, "town/a.twn", raw, big5, null));
        assertEquals(big5, PvfTextEncoding.restoredCharset(PvfFormat.UUID, "town/a.twn", raw, big5, false));
        assertEquals(korean, PvfTextEncoding.restoredCharset(PvfFormat.UUID, "town/a.twn", "[name]".getBytes(korean), korean, true));
    }

    @Test void opensKoreanAuthoringScriptsAndNameFirstListsAcrossEarlyContainers() throws Exception {
        Charset korean = Charset.forName("MS949");
        var cases = java.util.Map.of(
                "town/stormpass.twn", "[entering title] `Title/StormPass.ani` // 타이틀로 사용할 애니메이션. 화면의 중앙에 애니메이션 중점을 맞춘다.",
                "worldmap/granfloris1.wdm", "[dungeon]\r\n1 -1 // 던전 인덱스, 출력하기 위해 받거나 클리어해야 할 퀘스트 인덱스",
                "worldmap/worldmap.jpn.lst", "// 고유번호는 반드시 연속적이거나 순서대로 정렬할 필요는 없으며, 중복되지 말아야 한다.\r\n1 `a.wdm`",
                "equipment/equipment.lst.jap", "// 보통의 .lst 와 완전 동일함\n1 `x.equ`",
                "skillname0.lst", "`빠른 성장을 위한 조언` 201\n`강인한 근성의 경갑 마스터리` 57");
        for (var format : java.util.List.of(PvfFormat.UUID, PvfFormat.ACT1)) {
            Charset preferred = PvfTextEncoding.defaultCharset(format);
            for (var entry : cases.entrySet()) {
                byte[] bytes = entry.getValue().getBytes(korean);
                Charset actual = PvfTextEncoding.forEntry(format, entry.getKey(), bytes, preferred, true);
                assertEquals(entry.getValue(), TextCodec.decode(bytes, actual), entry.getKey());
                assertEquals(preferred, PvfTextEncoding.forEntry(format, entry.getKey(), bytes, preferred, false));
            }
        }
    }

    @Test void keepsNativeChineseCommentsAsciiAndBinaryPayloadsInTheirRequestedEncoding() {
        Charset gbk = Charset.forName("GBK"), big5 = Charset.forName("Big5");
        for (var sample : java.util.List.of("[name] `城市入口` // 点击地图后进入城镇", "7 `town/example.twn`")) {
            assertEquals(gbk, PvfTextEncoding.forEntry(PvfFormat.ACT1, "town/example.twn", sample.getBytes(gbk), gbk, true));
        }
        String chinese = "`繁體中文城鎮` 201\r\n`故鄉的路` 57";
        assertEquals(big5, PvfTextEncoding.forEntry(PvfFormat.UUID, "townname.lst", chinese.getBytes(big5), big5, true));
        assertEquals(big5, PvfTextEncoding.forEntry(PvfFormat.UUID, "town/a.twn", new byte[]{(byte)0xb0,(byte)0xd0,0}, big5, true));
    }

    @Test void choosesLosslessKoreanOnlyWhenAutomaticSquirrelDecodingFails() throws Exception {
        Charset korean=Charset.forName("MS949"),big5=Charset.forName("Big5");
        String text="function readLevel() { return 1; } // 0.얼기까지 걸리는 시간 1.빙결레벨 2.빙결확율 3.빙결시간 4.얼어있는 적 추가 데미지";
        byte[] bytes=text.getBytes(korean);
        String path="sqr/character/test.nut";
        assertThrows(java.nio.charset.CharacterCodingException.class,()->TextCodec.decode(bytes,big5));
        assertEquals(korean,PvfTextEncoding.forEntry(PvfFormat.UUID,path,bytes,big5,true));
        assertEquals(big5,PvfTextEncoding.forEntry(PvfFormat.UUID,path,bytes,big5,false));
        assertArrayEquals(bytes,NativeLanguageCodec.encode(path,NativeLanguageCodec.decode(path,bytes,korean),bytes,korean));
    }
    @Test void defaultsFollowContainerAndOnlyConclusiveLegacyMojibakeIsRepaired() {
        Charset gbk = Charset.forName("GBK"), korean = Charset.forName("MS949");
        assertEquals(korean, PvfTextEncoding.defaultCharset(PvfFormat.LEGACY));
        assertEquals(gbk, PvfTextEncoding.defaultCharset(PvfFormat.ACT1));
        assertEquals(Charset.forName("Big5"), PvfTextEncoding.defaultCharset(PvfFormat.UUID));
        byte[] bytes = "[타일] `Tile/bar00.til`".getBytes(korean);
        assertEquals(korean, PvfTextEncoding.restoredCharset(PvfFormat.LEGACY, bytes, gbk));
        assertEquals(gbk, PvfTextEncoding.restoredCharset(PvfFormat.ACT1, bytes, gbk));
        assertEquals(gbk, PvfTextEncoding.restoredCharset(PvfFormat.LEGACY, "[tile] `a.til`".getBytes(gbk), gbk));
        assertEquals(Charset.forName("UTF-8"), PvfTextEncoding.restoredCharset(PvfFormat.LEGACY, bytes, Charset.forName("UTF-8")));
    }
}
