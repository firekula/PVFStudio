package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import studio.pvf.core.PvfFormat;
import studio.pvf.workspace.PvfTextEncoding;
import java.nio.charset.Charset;
import static org.junit.jupiter.api.Assertions.*;

class KoreanSamplePanelsTest {
    @Test void sampleAvatarDividesRareAndOrdinaryPairsAndDismantleKeepsWeightedPicks() throws Exception {
        String p="sample/compoundavatarsample.etc";
        assertEquals("sample-avatar-compose",EtcRulesDesignPanel.kind(p));
        String avatar="[character type] `[fighter]` // 캐릭터 전용 아바타\r\n[hat avatar] 1 400 1000 401 500 [/hat avatar]";
        var doc=EtcRuleDocument.parse("sample-avatar-compose",avatar,false);
        assertTrue(doc.notes().isEmpty(),doc.notes().toString());
        assertTrue(doc.sheets().stream().anyMatch(s->s.title().contains("普通")&&s.rows().getFirst().getFirst().raw().equals("401")));
        assertEquals(avatar.replace("fighter","gunner"),doc.change(0,0,0,"[gunner]").applyTo(avatar));
        String dismantle="[legacy info] 2 1001 240 301 241 11 [/legacy info]\r\n[skill info] 33 `[fighter]` 1 11 `[water element]` [/skill info]";
        var d=EtcRuleDocument.parse("sample-dismantle",dismantle,false);
        assertTrue(d.notes().isEmpty(),d.notes().toString());
        assertTrue(d.sheets().stream().anyMatch(s->s.rows().size()==2&&s.columns().contains("原始概率")));
    }
    @Test void tutorialEditsOneUnquotedKoreanLineAndKeepsFourthBlankBodyLineAndEof() throws Exception {
        String text="//튜토리얼팁 스크립트 예제\r\n[일련번호] 1\r\n[중요도] A\r\n[level] 1\r\n[제목] \r\n  제목 줄\r\n[내용]\r\none\r\ntwo\r\nthree\r\n \r\n[이미지경로]\r\nDemo/b01.img\r\n[튜토리얼팁끝]";
        var model=KoreanTipSamplePanel.read(text);
        assertEquals("제목 줄",model.cards().getFirst().get(3).value());
        assertEquals(text.replace("제목 줄","새 제목"),model.edit(0,3,"새 제목").applyTo(text));
        assertEquals(text.replace("\r\n \r\n[이미지경로]","\r\n다음 줄 \r\n[이미지경로]"),model.edit(0,7,"다음 줄").applyTo(text));
        assertThrows(java.io.IOException.class,()->KoreanTipSamplePanel.read(text.replace("two\r\n","")));
    }
    @Test void automaticEncodingUsesPathAndNativeKoreanEvidenceWhileManualAndOtherPathsKeepTheirChoice() throws Exception {
        var gbk=Charset.forName("GBK");var kr=Charset.forName("MS949");
        String p="sample/cashshopsample.etc";
        byte[] data="// 캐시샵 스크립트 예제 //\r\n[npc info]\r\n".getBytes(kr);
        assertEquals(kr,PvfTextEncoding.forEntry(PvfFormat.ACT1,p,data,gbk,true));
        assertEquals(gbk,PvfTextEncoding.forEntry(PvfFormat.ACT1,p,data,gbk,false));
        assertEquals(gbk,PvfTextEncoding.forEntry(PvfFormat.ACT1,"etc/cashshop.etc",data,gbk,true));
        assertEquals(gbk,PvfTextEncoding.forEntry(PvfFormat.ACT1,p,"[npc info]".getBytes(gbk),gbk,true));
        var book=new RecordBookDesignPanel("sample-cashshop",(v,e)->{},false);
        var model=book.parse("[npc info] `Npc.img` 0 `인사` \r\n[avatar] 5 300 [/avatar]");
        var row=model.sheets().get("npc info").getFirst();
        assertEquals("인사",row.values().get(2));
    }
}
