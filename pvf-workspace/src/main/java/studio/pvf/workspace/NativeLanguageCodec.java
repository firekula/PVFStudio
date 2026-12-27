package studio.pvf.workspace;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** PVF script-source encodings with observable wire framing; no interpreter is involved. */
public final class NativeLanguageCodec {
    private NativeLanguageCodec() {}
    public static boolean isSquirrel(String path) {
        String p=path.replace('\\','/').toLowerCase(Locale.ROOT);
        return p.endsWith(".nut") || p.endsWith(".nut(copy)") || p.endsWith(".nut(diff)")
                || (p.startsWith("sqr/") && (p.endsWith(".alex") || p.endsWith(".unt")));
    }
    public static boolean matches(String path,byte[] bytes) {
        if(isBytecode(path,bytes)) return false;
        if (path.toLowerCase(Locale.ROOT).endsWith(".lua")) return wideLua(bytes);
        if (!isSquirrel(path) || bytes.length<2 || BinaryScriptCodec.isScript(bytes)) return false;
        return trailer(bytes)>=0 || utf8(bytes);
    }
    public static boolean isBytecode(String path,byte[] bytes) {
        if(isSquirrel(path))return bytes.length>=2 && (bytes[0]&255)==250 && (bytes[1]&255)==250;
        return path.toLowerCase(Locale.ROOT).endsWith(".lua") && bytes.length>=4 && bytes[0]==27
                && bytes[1]=='L' && bytes[2]=='u' && bytes[3]=='a';
    }
    public static String decode(String path,byte[] bytes,Charset fallback) throws IOException {
        if (path.toLowerCase(Locale.ROOT).endsWith(".lua")) {
            if(!wideLua(bytes)) throw new IOException("无法识别 Lua 源码编码。");
            return wideSource(bytes).text();
        }
        int end=trailer(bytes);
        byte[] data=end<0?bytes:Arrays.copyOf(bytes,end);
        return TextCodec.decode(data,utf8(data)?StandardCharsets.UTF_8:fallback);
    }
    public static byte[] encode(String path,String source,byte[] before,Charset fallback) throws IOException {
        if (source.indexOf('\0')>=0) throw new IOException("源码内包含空字符。");
        if (path.toLowerCase(Locale.ROOT).endsWith(".lua")) {
            Wide baseline=wideSource(before);
            var output=new ByteArrayOutputStream();int pos=0;
            for(var comment:baseline.comments()){
                int at=source.indexOf(comment.marker(),pos);
                if(at<0 || source.indexOf(comment.marker(),at+comment.marker().length())>=0)
                    throw new IOException("原始混合编码注释已移动、丢失或重复。请保留其标记和顺序。");
                output.writeBytes(TextCodec.encode(source.substring(pos,at),StandardCharsets.UTF_16LE));
                output.writeBytes(comment.bytes());pos=at+comment.marker().length();
            }
            output.writeBytes(TextCodec.encode(source.substring(pos),StandardCharsets.UTF_16LE));
            byte[] encoded=output.toByteArray();
            if (!baseline.shortFinal()) return encoded;
            if(encoded.length<2 || encoded[encoded.length-1]!=0)
                throw new IOException("此 Lua 源码末尾只存字符低字节，请保留可无损表示的结束字符。");
            return Arrays.copyOf(encoded,encoded.length-1);
        }
        int end=trailer(before);
        var data=end<0?before:Arrays.copyOf(before,end);
        byte[] encoded=TextCodec.encode(source,utf8(data)?StandardCharsets.UTF_8:fallback);
        if(end<0)return encoded;
        byte[] output=Arrays.copyOf(encoded,encoded.length+before.length-end);
        System.arraycopy(before,end,output,encoded.length,before.length-end);
        return output;
    }
    private record Comment(String marker,byte[] bytes) {}
    private record Wide(String text,List<Comment> comments,boolean shortFinal) {}
    private static Wide wideSource(byte[] b) throws IOException {
        if(!replacementSequence(b,0,b.length)){
            boolean shortFinal=b.length%2!=0;
            byte[] complete=shortFinal?Arrays.copyOf(b,b.length+1):b;
            return new Wide(TextCodec.decode(complete,StandardCharsets.UTF_16LE),List.of(),shortFinal);
        }
        var text=new StringBuilder();var comments=new ArrayList<Comment>();
        int start=0;boolean shortFinal=false;
        while(start<b.length){
            int end=start;
            while(end+1<b.length && !(b[end+1]==0 && (b[end]==10 || b[end]==13)))end++;
            if(end+1>=b.length)end=b.length;
            int dash=start;
            while(dash+1<end && b[dash+1]==0 && (b[dash]==9 || b[dash]==32))dash+=2;
            boolean marked=dash+3<end && b[dash]=='-' && b[dash+1]==0 && b[dash+2]=='-' && b[dash+3]==0
                    && replacementSequence(b,dash+4,end);
            if(marked){
                text.append(TextCodec.decode(Arrays.copyOfRange(b,start,dash),StandardCharsets.UTF_16LE));
                String marker="--〔PVF 原始混合编码注释 "+(comments.size()+1)+"〕";
                comments.add(new Comment(marker,Arrays.copyOfRange(b,dash,end)));
                text.append(marker);
            }else{
                int count=end-start;
                boolean shortLine=count%2!=0;
                if(shortLine && end<b.length)throw new IOException("Lua 非注释行存在无法对齐的 UTF-16 字节。");
                byte[] line=Arrays.copyOfRange(b,start,end+(shortLine?1:0));
                text.append(TextCodec.decode(line,StandardCharsets.UTF_16LE));
                if(end==b.length)shortFinal=shortLine;
            }
            if(end==b.length)break;
            text.append((char)b[end]);start=end+2;
        }
        return new Wide(text.toString(),List.copyOf(comments),shortFinal);
    }
    private static boolean replacementSequence(byte[] b,int from,int end) {
        for(int i=from;i+2<end;i++)if((b[i]&255)==239 && (b[i+1]&255)==191 && (b[i+2]&255)==189)return true;
        return false;
    }
    private static boolean wideLua(byte[] b) {
        if(b.length<4)return false;
        int start=b[0]==(byte)0xff && b[1]==(byte)0xfe?2:0;
        int limit=Math.min(b.length-1,start+96), ascii=0;
        for(int i=start;i<limit;i+=2) {
            int ch=b[i]&255;
            if(ch==0 && b[i+1]==0)return false;
            if(b[i+1]==0 && (ch==9 || ch==10 || ch==13 || ch>=32 && ch<=126)) ascii++;
        }
        return start==2 || ascii>=2 && ascii*4>=limit-start;
    }
    private static int trailer(byte[] b) {
        int first=-1;
        for(int i=0;i<b.length;i++){
            int ch=b[i]&255;
            if(first<0 && ch==0){if(i==0)return -1;first=i;}
            if(first>=0 && ch!=0 && ch!=10 && ch!=13)return -1;
            if(first<0 && ch<32 && ch!=10 && ch!=13 && ch!=9)return -1;
        }
        return first;
    }
    private static boolean utf8(byte[] bytes) {
        boolean high=false;
        for(byte b:bytes)if(b<0){high=true;break;}
        if(!high)return false;
        try{TextCodec.decode(bytes,StandardCharsets.UTF_8);return true;}
        catch(CharacterCodingException notUtf8){return false;}
    }
}
