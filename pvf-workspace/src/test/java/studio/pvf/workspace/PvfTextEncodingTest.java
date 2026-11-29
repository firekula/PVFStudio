package studio.pvf.workspace;

import org.junit.jupiter.api.Test;
import studio.pvf.core.PvfFormat;
import java.nio.charset.Charset;
import static org.junit.jupiter.api.Assertions.*;

class PvfTextEncodingTest {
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
