package studio.pvf.workspace;

import java.nio.charset.Charset;
import java.nio.charset.CharacterCodingException;
import java.util.Locale;

/** Early Chinese-release ETC files include Korean authoring comments and localized GBK data in the same archive. */
final class RemainingEtcTextEncoding {
    static Charset detect(String path,byte[] data){
        String witness=switch(path.toLowerCase(Locale.ROOT)){
            case "etc/pvppracticeailist.etc" -> "의 이미지 번호";
            case "etc/whiteipportlist.etc" -> "던파가 사용하는";
            case "etc/emoticontypetags.etc" -> "/감사";
            case "etc/pvpmapbasicdata.etc" -> "맵 넣는 방법";
            case "etc/equipmentpartset.etc" -> "파트세트 일련번호";
            case "etc/tutorialinfo.etc" -> "튜토리얼 인덱스";
            case "etc/materialitemwithnpc_real.tbl" -> "铁匠林纳斯";
            case "etc/warroomequalize.tbl","etc/chaosequalize.tbl" -> "시작레벨 최종레벨";
            case "etc/deathtowerclient.etc" -> "사망의 탑에서";
            case "etc/channel_info.etc" -> "채널 설명";
            case "etc/ultimateskillcutscene.etc" -> "시작은 항상";
            case "etc/chn_server_limititemusageinfo.etc" -> "마계의 강장제";
            case "etc/chn_2009_summer_vacation_event.etc" -> "0일 경우 종료";
            case "etc/unlimitchallenge.etc" -> "직업에 상관없는 보상";
            default -> null;
        };
        if(witness==null || BinaryScriptCodec.isScript(data))return null;
        Charset candidate=Charset.forName(path.endsWith("materialitemwithnpc_real.tbl")?"GBK":"MS949");
        try{return TextCodec.decode(data,candidate).contains(witness)?candidate:null;}
        catch(CharacterCodingException invalid){return null;}
    }
    private RemainingEtcTextEncoding() {}
}
