package studio.pvf.workspace;

import org.junit.jupiter.api.Test;
import studio.pvf.core.PvfFormat;
import java.nio.charset.Charset;
import static org.junit.jupiter.api.Assertions.*;

final class RemainingEtcTextEncodingTest {
    @Test void usesOriginalChineseNamesAndKoreanAuthoringCommentsAsEvidence(){
        var big5=Charset.forName("Big5");
        var gbk=Charset.forName("GBK");
        var cp949=Charset.forName("MS949");
        assertEquals(gbk,PvfTextEncoding.forEntry(PvfFormat.UUID,"etc/materialitemwithnpc_real.tbl",
                "[npc]\n1 `铁匠林纳斯 `".getBytes(gbk),big5,true));
        byte[] named="[AI LIST] // 의 이미지 번호\n6 600".getBytes(cp949);
        assertEquals(cp949,PvfTextEncoding.forEntry(PvfFormat.UUID,"etc/pvppracticeailist.etc",named,big5,true));
        assertEquals(big5,PvfTextEncoding.forEntry(PvfFormat.UUID,"etc/pvppracticeailist.etc",named,big5,false));
        assertNull(RemainingEtcTextEncoding.detect("etc/pvppracticeailist.etc","[AI LIST]\n6 600".getBytes(cp949)));
        assertNull(RemainingEtcTextEncoding.detect("etc/pvppracticeailist.etc",new byte[]{(byte)0xb0,(byte)0xd0}));
        byte[] regional="// 국가별 캐시샵 스크립트\n// [national item]\n// [national avatar]".getBytes(cp949);
        assertEquals(cp949,PvfTextEncoding.forEntry(PvfFormat.ACT1,"etc/newcashshop.etc.chi",regional,gbk,true));
        assertEquals(gbk,PvfTextEncoding.forEntry(PvfFormat.ACT1,"etc/newcashshop.etc.chi",regional,gbk,false));
        assertEquals(gbk,PvfTextEncoding.forEntry(PvfFormat.ACT1,"etc/newcashshop.etc.chi","[national item]".getBytes(gbk),gbk,true));
    }
}
