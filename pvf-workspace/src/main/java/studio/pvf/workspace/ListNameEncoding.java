package studio.pvf.workspace;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Distinguish Korean native name dictionaries from localized editions by their referenced slot bytes. */
public final class ListNameEncoding {
    private static final Charset KOREAN=Charset.forName("MS949");
    private static final List<String> TERMS=List.of(
            "마스터리","캔슬","갑옷","아이스","강화","메모라이즈",
            "아라드의","나우케","쿠란","류지아","장난감","고블린","골렘",
            "유물","가죽","검은색","보스문","데미지","만진","라이너스","도로시","레빈");
    private static final Set<String> DICTIONARIES=Set.of("aicharactername.lst","monstername.lst","npcname.lst",
            "passiveobjectname.lst","itemname.lst");
    private ListNameEncoding(){}
    public static boolean matches(String path){
        String p=path.toLowerCase(Locale.ROOT);
        return DICTIONARIES.contains(p)||p.startsWith("skillname")&&p.matches("skillname[0-9]+\\.lst");
    }
    public static Charset detect(String path,byte[] script,BinaryScriptCodec.StringTable korean,Charset preferred){
        if(!matches(path)||korean==null||KOREAN.equals(preferred)||!BinaryScriptCodec.isScript(script)
                ||(script.length-2)%10!=0)return preferred;
        int pairs=(script.length-2)/10;
        var data=ByteBuffer.wrap(script).order(ByteOrder.LITTLE_ENDIAN);
        var evidence=new HashSet<String>();
        int nonAscii=0,readable=0;
        int samples=Math.min(384,pairs);
        for(int i=0;i<samples;i++){
            int offset=2+10*(int)((long)i*pairs/samples);
            if(data.get(offset)!=7||data.get(offset+5)!=2)return preferred;
            int slot=data.getInt(offset+1);
            try{
                byte[] raw=korean.raw(slot);
                if(isAscii(raw))continue;
                nonAscii++;
                String text=TextCodec.decode(raw,KOREAN);
                int letters=0,hangul=0;
                for(int c:text.codePoints().toArray()){
                    if(Character.isLetter(c))letters++;
                    if(c>=0xac00&&c<=0xd7a3)hangul++;
                }
                if(hangul==0||hangul*2<letters)continue;
                readable++;
                for(String term:TERMS)if(text.contains(term))evidence.add(term);
            }catch(IOException unreadable){/* Other slots remain testable; undecodable names retain their numeric reference. */}
        }
        // Several Korean game terms and a predominantly Hangul dictionary avoid switching a localized table on a borrowed name.
        return evidence.size()>=2 && readable*3>=nonAscii*2?KOREAN:preferred;
    }
    private static boolean isAscii(byte[] bytes){
        for(byte b:bytes)if(b<0)return false;
        return true;
    }
}
