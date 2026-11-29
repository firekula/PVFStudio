package studio.pvf.workspace;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.CharacterCodingException;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;

/** Lossless text projections for the bounded tool profile and attachments with native envelopes. */
public final class NativeAttachmentCodec {
    public static final int PATH_SLOT = 257;
    private static final int CONFIG_BYTES = 1080;
    private static final HexFormat HEX = HexFormat.of().withUpperCase();
    private static final java.util.regex.Pattern RTF_HEADER = java.util.regex.Pattern.compile(
            "^\\{\\\\rtf1[ \\r\\n\\t]*(?:\\\\[a-zA-Z]+(?:-?\\d+)?[ \\r\\n\\t]*)*?\\\\ansicpg(\\d+)\\b");
    private NativeAttachmentCodec() {}

    private static int dictionaryEnd(byte[] bytes) {
        int end=bytes.length;
        while (end>0 && bytes[end-1]==0) end--;
        if (end==0) return -1;
        boolean hasKey=false;
        for (int i=0;i<end;i++) {
            if (bytes[i]==0) return -1;
            if (bytes[i]=='>') hasKey=true;
        }
        return hasKey?end:-1;
    }

    static boolean mixedJapanese(String name) { return name.endsWith(".jpn.str") || name.endsWith(".jap.str"); }
    static boolean damagedCommentText(String name) { return name.equals("nexon/aradspecialuseitems.txt"); }

    // Some original dictionaries mix CP932 translations with damaged authoring comments.
    // Represent just the unrepresentable bytes. Both of these historical encodings use at most two bytes per character.
    private static String decodeLegacy(byte[] body, Charset charset) throws IOException {
        try { return TextCodec.decode(body,charset); }
        catch (CharacterCodingException invalid) {
            if (!charset.equals(Charset.forName("windows-31j")) && !charset.equals(Charset.forName("MS949"))) throw invalid;
        }
        var out=new StringBuilder();
        for(int i=0;i<body.length;){
            if(body[i]>=0){out.append((char)body[i++]);continue;}
            int start=i;
            for(int width=1;width<=2 && i+width<=body.length;width++) {
                try {
                    String decoded=TextCodec.decode(Arrays.copyOfRange(body,i,i+width),charset);
                    out.append(decoded);i+=width;break;
                } catch(CharacterCodingException invalid){ /* Try the double-byte sequence. */ }
            }
            if(i==start) out.append('⟦').append(HEX.toHexDigits(body[i++])).append('⟧');
        }
        return out.toString();
    }

    private static byte[] encodeLegacy(String text,byte[] original,Charset charset)throws IOException {
        // Only files that actually needed byte escapes interpret the visible escape notation.
        try { TextCodec.decode(original,charset); }
        catch (CharacterCodingException damaged) { return encodeEscaped(text,charset); }
        return TextCodec.encode(text,charset);
    }

    private static byte[] encodeEscaped(String text,Charset charset)throws IOException {
        var bytes=new ByteArrayOutputStream();
        int start=0;
        for(int i=text.indexOf('⟦');i>=0;i=text.indexOf('⟦',start)){
            if(i+3>=text.length() || text.charAt(i+3)!='⟧' ||
                    !HexFormat.isHexDigit(text.charAt(i+1)) || !HexFormat.isHexDigit(text.charAt(i+2)))
                throw new IOException("原始字节应写作 ⟦HH⟧");
            bytes.writeBytes(TextCodec.encode(text.substring(start,i),charset));
            bytes.write(HexFormat.fromHexDigits(text,i+1,i+3)); start=i+4;
        }
        bytes.writeBytes(TextCodec.encode(text.substring(start),charset));
        var result=bytes.toByteArray();
        if(!decodeLegacy(result,charset).equals(text))throw new IOException("修改后原始字节改变了相邻字符边界");
        return result;
    }

    public static boolean matches(String path, byte[] bytes) {
        String name = path.replace('\\','/').toLowerCase(Locale.ROOT);
        if (name.endsWith(".str")) {
            if(!mixedJapanese(name) && (bytes.length==0 || bytes[bytes.length-1]!=0)) return false;
            return dictionaryEnd(bytes)>=0;
        }
        if(damagedCommentText(name)) return bytes.length>0 && bytes[0]=='/';
        if(StaticAttachmentCodec.supportedPath(name))return StaticAttachmentCodec.matches(name,bytes);
        if(name.endsWith(".log")) {
            for(byte b:bytes)if(b==0)return false;
            try{TextCodec.decode(bytes,StandardCharsets.UTF_8);return true;}
            catch(java.nio.charset.CharacterCodingException legacy){return false;}
        }
        if (name.endsWith("/config.dat") && bytes.length == CONFIG_BYTES) {
            int n=0;
            while (n<PATH_SLOT && bytes[n]>=32 && bytes[n]<127) n++;
            if (n<3 || n==PATH_SLOT || !absolute(new String(bytes,0,n,StandardCharsets.US_ASCII))) return false;
            for (int i=n;i<PATH_SLOT;i++) if (bytes[i]!=0) return false;
            return true;
        }
        if (name.endsWith(".rtf") && bytes.length>=7
                && new String(bytes,0,6,StandardCharsets.US_ASCII).equals("{\\rtf1")) {
            for (int i=0;i<bytes.length-1;i++) if (bytes[i]==0) return false;
            return true;
        }
        return name.endsWith(".xml") && xmlEncoding(bytes)!=null;
    }

    /** Resolve the outer RTF header's code page. Nested or escaped control words are document content. */
    public static Charset rtfCharset(CharSequence text,Charset fallback)throws IOException {
        var match=RTF_HEADER.matcher(text);
        if(!match.find())return fallback;
        String code=match.group(1);
        try{return Charset.forName(switch(code){
            case "949"->"MS949";case "936"->"GBK";case "950"->"Big5";case "932"->"windows-31j";case "65001"->"UTF-8";
            default->"windows-"+code;
        });}catch(IllegalArgumentException invalid){throw new IOException("无法识别 RTF 声明的代码页 "+code,invalid);}
    }

    private static Charset xmlEncoding(byte[] bytes) {
        if (bytes.length<2) return null;
        if (bytes[0]==(byte)0xff && bytes[1]==(byte)0xfe) return StandardCharsets.UTF_16LE;
        if (bytes[0]==(byte)0xfe && bytes[1]==(byte)0xff) return StandardCharsets.UTF_16BE;
        if (bytes.length>=3 && bytes[0]==(byte)0xef && bytes[1]==(byte)0xbb && bytes[2]==(byte)0xbf)
            return StandardCharsets.UTF_8;
        return null;
    }

    public static boolean absolute(String text) {
        if (text.length()<3 || !(text.charAt(0)>='A'&&text.charAt(0)<='Z'||text.charAt(0)>='a'&&text.charAt(0)<='z')
                || text.charAt(1)!=':' || "\\/".indexOf(text.charAt(2))<0) return false;
        return text.length()<PATH_SLOT && text.chars().allMatch(c->c>=32 && c<127);
    }

    public static String decode(String path, byte[] bytes, Charset fallback) throws IOException {
        if (!matches(path,bytes)) throw new IOException("附件布局无法识别");
        if (path.toLowerCase(Locale.ROOT).endsWith(".str")) {
            int end=dictionaryEnd(bytes);
            return decodeLegacy(end==bytes.length?bytes:Arrays.copyOf(bytes,end),fallback);
        }
        if(damagedCommentText(path))return decodeLegacy(bytes,fallback);
        if(StaticAttachmentCodec.supportedPath(path))return StaticAttachmentCodec.decode(path,bytes,fallback);
        if(path.toLowerCase(Locale.ROOT).endsWith(".log"))return TextCodec.decode(bytes,StandardCharsets.UTF_8);
        if (path.toLowerCase(Locale.ROOT).endsWith(".xml")) return TextCodec.decode(bytes,xmlEncoding(bytes));
        if (path.toLowerCase(Locale.ROOT).endsWith(".rtf")){
            byte[] body=bytes[bytes.length-1]==0?Arrays.copyOf(bytes,bytes.length-1):bytes;
            return TextCodec.decode(body,rtfCharset(new String(body,StandardCharsets.ISO_8859_1),fallback));
        }
        int n=0;
        while (bytes[n]!=0) n++;
        var projection=new StringBuilder("PATH ").append(new String(bytes,0,n,StandardCharsets.US_ASCII)).append('\n');
        for (int i=PATH_SLOT;i<CONFIG_BYTES;i+=16) {
            projection.append("%04X ".formatted(i)).append(HEX.formatHex(bytes,i,Math.min(i+16,CONFIG_BYTES))).append('\n');
        }
        return projection.toString();
    }

    public static byte[] encode(String path, String text, byte[] original, Charset fallback) throws IOException {
        if (!matches(path,original)) throw new IOException("附件布局已变化");
        if (path.toLowerCase(Locale.ROOT).endsWith(".str")) {
            if(text.indexOf('\0')>=0) throw new IOException("词典内容不能包含零字符");
            int end=dictionaryEnd(original);
            byte[] edited=encodeLegacy(text,end==original.length?original:Arrays.copyOf(original,end),fallback);
            return Arrays.copyOf(edited,edited.length+original.length-dictionaryEnd(original));
        }
        if(damagedCommentText(path))return encodeLegacy(text,original,fallback);
        if(StaticAttachmentCodec.supportedPath(path))return StaticAttachmentCodec.encode(path,text,original,fallback);
        if(path.toLowerCase(Locale.ROOT).endsWith(".log"))return TextCodec.encode(text,StandardCharsets.UTF_8);
        if (path.toLowerCase(Locale.ROOT).endsWith(".xml")) {
            if (!text.startsWith("\ufeff")) throw new IOException("此 XML 需要保留原始 BOM");
            return TextCodec.encode(text,xmlEncoding(original));
        }
        if (path.toLowerCase(Locale.ROOT).endsWith(".rtf")) {
            if (!text.startsWith("{\\rtf1") || text.indexOf('\0')>=0) throw new IOException("RTF 头或终止符无效");
            byte[] body=TextCodec.encode(text,rtfCharset(text,fallback));
            return original[original.length-1]==0?Arrays.copyOf(body,body.length+1):body;
        }
        var lines=text.lines().toList();
        if (lines.size()!=1+(CONFIG_BYTES-PATH_SLOT+15)/16 || !lines.get(0).startsWith("PATH "))
            throw new IOException("工具配置需要一个路径和全部原生偏移行");
        String directory=lines.get(0).substring(5);
        if (!absolute(directory)) throw new IOException("请输入不超过 256 字节的盘符路径");
        byte[] result=new byte[CONFIG_BYTES];
        byte[] chars=directory.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(chars,0,result,0,chars.length);
        for(int i=PATH_SLOT,row=1;i<CONFIG_BYTES;i+=16,row++) {
            String prefix="%04X ".formatted(i),line=lines.get(row);
            int count=Math.min(16,CONFIG_BYTES-i);
            if (!line.startsWith(prefix) || line.length()!=prefix.length()+count*2) throw new IOException("固定偏移行长度错误："+prefix);
            try {System.arraycopy(HEX.parseHex(line.substring(prefix.length())),0,result,i,count);}
            catch(IllegalArgumentException ex){throw new IOException("偏移行需要十六进制字节："+prefix,ex);}
        }
        return result;
    }
}
