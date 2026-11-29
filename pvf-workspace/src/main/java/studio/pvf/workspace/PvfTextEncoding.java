package studio.pvf.workspace;

import studio.pvf.core.PvfFormat;
import java.nio.charset.Charset;
import java.nio.charset.CharacterCodingException;
import java.util.regex.Pattern;

/** Lossless container defaults and entry-specific detection for mixed-language authoring archives. */
public final class PvfTextEncoding {
    private static final Charset GBK = Charset.forName("GBK"), KOREAN = Charset.forName("MS949");
    private static final Pattern LEGACY_TAG = Pattern.compile("\\[(?:타일|통과 속성|미로 정보|필드 애니메이션|대기 모션|기본 모션|그리드)\\]");
    private static final Pattern REGIONAL_RESOURCE = Pattern.compile("\\.(?:lst(?:\\.(?:chi|jap|jpn|kor))?|ui(?:\\.bk)?|cbt|twn|wdm)$", Pattern.CASE_INSENSITIVE);
    // The early archives share original Korean authoring vocabulary, even when their container defaults differ.
    private static final Pattern KOREAN_AUTHORING = Pattern.compile(
            "고유번호|인덱스|스크립트|애니메이션|리스트|사용하면|아이템|사용하는|마스터리|빠른 성장|두번 나와|라인분할|라디오버튼|완전 동일함");
    private static final Pattern INDEX_ROW = Pattern.compile("(?m)^\\h*(?:-?\\d+\\h+`[^`\\r\\n]+`|`[^`\\r\\n]+`\\h+-?\\d+)");

    private static Charset regionalResourceCharset(byte[] bytes, Charset requested) {
        boolean nonAscii = false;
        for (byte b : bytes) {
            if (b == 0) return requested;
            if (b < 0) nonAscii = true;
        }
        if (!nonAscii) return requested;
        try {
            String korean = TextCodec.decode(bytes, KOREAN);
            if (KOREAN_AUTHORING.matcher(korean).find()) return KOREAN;
            if (korean.codePoints().filter(c -> c >= 0xac00 && c <= 0xd7a3).limit(4).count() == 4
                    && ((korean.contains("[") && korean.contains("]")) || INDEX_ROW.matcher(korean).find())) {
                try { TextCodec.decode(bytes, requested); }
                catch (CharacterCodingException invalidPreferred) { return KOREAN; }
            }
        } catch (CharacterCodingException invalidKorean) { /* Keep the requested encoding. */ }
        return requested;
    }
    private PvfTextEncoding() {}
    private static Charset squirrelEncoding(String path,byte[] bytes,Charset requested) {
        try {
            NativeLanguageCodec.decode(path,bytes,requested);
            return requested;
        }catch(java.io.IOException invalidPreferred){
            try {
                String text=NativeLanguageCodec.decode(path,bytes,KOREAN);
                if(text.codePoints().filter(c->c>=0xac00 && c<=0xd7a3).limit(4).count()==4
                        && java.util.Arrays.equals(bytes,NativeLanguageCodec.encode(path,text,bytes,KOREAN)))return KOREAN;
            }catch(java.io.IOException invalidKorean){ /* Try the known byte-preserving source below. */ }
            if(path.equals("sqr/character/thief/thief_header.nut")){
                // This original has already lost characters in its comments. A one-byte view preserves each remaining byte.
                Charset single=java.nio.charset.StandardCharsets.ISO_8859_1;
                try{
                    String text=NativeLanguageCodec.decode(path,bytes,single);
                    if(text.indexOf('\0')<0 && text.contains("//") && text.contains("enum")
                            && java.util.Arrays.equals(bytes,NativeLanguageCodec.encode(path,text,bytes,single)))return single;
                }catch(java.io.IOException invalidSource){ /* Keep the chosen encoding if framing is invalid. */ }
            }
            return requested;
        }
    }
    public static Charset defaultCharset(PvfFormat format) {
        return switch (format) { case LEGACY -> KOREAN; case UUID -> Charset.forName("Big5"); case ACT1 -> GBK; };
    }
    /** An explicit encoding choice always wins. */
    public static Charset forEntry(PvfFormat format,String path,byte[] bytes,Charset requested,boolean automatic){
        if(!automatic || (format!=PvfFormat.ACT1&&format!=PvfFormat.UUID))return requested;
        if(format==PvfFormat.UUID && NativeLanguageCodec.isSquirrel(path)
                && !NativeLanguageCodec.isBytecode(path,bytes) && !BinaryScriptCodec.isScript(bytes))
            return squirrelEncoding(path,bytes,requested);
        if (BinaryScriptCodec.isScript(bytes)) return requested;
        if (REGIONAL_RESOURCE.matcher(path).find()) return regionalResourceCharset(bytes, requested);
        Charset earlyEtc=RemainingEtcTextEncoding.detect(path,bytes);
        if(earlyEtc!=null)return earlyEtc;
        String[] evidence=switch(path.toLowerCase(java.util.Locale.ROOT)){
            case "sample/disjointsample.etc" -> new String[]{"아이템 해체 스크립트 샘플","[cube index]"};
            case "sample/compoundavatarsample.etc" -> new String[]{"캐릭터 전용 아바타","[character type]"};
            case "sample/cashshopsample.etc" -> new String[]{"캐시샵 스크립트 예제","[npc info]"};
            case "sample/tutorialtipsample.etc" -> new String[]{"[일련번호]","[중요도]","[튜토리얼팁끝]"};
            case "etc/newcashshop.etc.chi","etc/newcashshop.etc.jap","etc/newcashshop.etc.kor" ->
                    new String[]{"국가별 캐시샵 스크립트","[national item]","[national avatar]"};
            default -> null;
        };
        if(evidence==null){
            if(format!=PvfFormat.UUID || !path.endsWith(".etc"))return requested;
            for(byte b:bytes)if(b==0)return requested;
            try {TextCodec.decode(bytes,requested);return requested;}
            catch(CharacterCodingException invalid){
                try {
                    String korean=TextCodec.decode(bytes,KOREAN);
                    if(korean.contains("[") && korean.contains("]") && korean.contains("//") &&
                            korean.codePoints().filter(c->c>=0xac00&&c<=0xd7a3).limit(4).count()==4)return KOREAN;
                }catch(CharacterCodingException other){ /* Retain the user's selected encoding. */ }
                return requested;
            }
        }
        try{
            String text=TextCodec.decode(bytes,KOREAN);
            if(text.indexOf('\0')>=0)return requested;
            for(String marker:evidence)if(!text.contains(marker))return requested;
            return KOREAN;
        }catch(CharacterCodingException invalid){return requested;}
    }
    public static Charset restoredCharset(PvfFormat format, String path, byte[] bytes, Charset saved, Boolean automatic) {
        if (Boolean.FALSE.equals(automatic)) return saved;
        if (Boolean.TRUE.equals(automatic)) {
            // An edited draft may no longer contain the marker that selected its original encoding.
            if (!saved.equals(defaultCharset(format))) {
                // B0 stores slot numbers here. Its text encoding applies to the separate string table.
                if (BinaryScriptCodec.isScript(bytes)) return saved;
                try { TextCodec.decode(bytes, saved); return saved; }
                catch (CharacterCodingException invalidSaved) { /* Redetect from the current bytes. */ }
            }
            return forEntry(format, path, bytes, defaultCharset(format), true);
        }
        // Older metadata recorded only the effective charset. Migrate a container-default choice
        // on the affected resource families, and retain any other explicitly selected charset.
        if (saved.equals(defaultCharset(format)) && REGIONAL_RESOURCE.matcher(path).find())
            return forEntry(format, path, bytes, saved, true);
        return restoredCharset(format, bytes, saved);
    }

    public static Charset restoredCharset(PvfFormat format, byte[] bytes, Charset saved) {
        if (format != PvfFormat.LEGACY || !saved.equals(GBK)) return saved;
        try {
            if (LEGACY_TAG.matcher(TextCodec.decode(bytes, KOREAN)).find()) {
                try { if (!LEGACY_TAG.matcher(TextCodec.decode(bytes, saved)).find()) return KOREAN; }
                catch (CharacterCodingException invalidSaved) { return KOREAN; }
            }
        } catch (CharacterCodingException invalid) { /* Keep an explicit encoding unless the Korean tags are conclusive. */ }
        return saved;
    }
}
