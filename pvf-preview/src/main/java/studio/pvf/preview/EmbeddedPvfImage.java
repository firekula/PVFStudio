package studio.pvf.preview;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.DeflaterOutputStream;

/** An IMG carried inside a PVF entry. The frame index and codec are shared with NPK previews. */
public final class EmbeddedPvfImage {
    public record Field(int frame,int axis) {}
    public record Pixel(int frame,int x,int y) {}
    public record Info(int type,int mode,int width,int height,int x,int y,int canvasWidth,int canvasHeight,int target) {}
    private final byte[] bytes;
    private final ImgArchive.Directory directory;
    private EmbeddedPvfImage(byte[] bytes,ImgArchive.Directory directory){this.bytes=bytes;this.directory=directory;}
    public static boolean matches(byte[] bytes) {
        if(bytes.length<16)return false;
        String magic=new String(bytes,0,16,StandardCharsets.US_ASCII);
        return magic.equals("Neople Image Fil")||magic.startsWith("Neople Img File");
    }
    public static EmbeddedPvfImage open(byte[] source)throws IOException {
        byte[] bytes=source.clone();
        var directory=ImgArchive.directory("PVF IMG",bytes.length,(at,n)->ByteBuffer.wrap(bytes,(int)at,n).slice().order(ByteOrder.LITTLE_ENDIAN));
        return new EmbeddedPvfImage(bytes,directory);
    }
    public int size(){return directory.frames().size();}
    public int version(){return directory.version();}
    private ImgArchive.Frame frame(int index)throws IOException {
        if(index<0||index>=size())throw new IOException("帧号越界："+index);
        return directory.frames().get(index);
    }
    public Info info(int index)throws IOException {
        var f=frame(index);
        return new Info(f.type(),f.mode(),f.width(),f.height(),f.x(),f.y(),f.canvasWidth(),f.canvasHeight(),f.type()==17?f.length():-1);
    }
    public BufferedImage pixels(int frame)throws IOException {
        var f=frame(ImgArchive.resolve(directory.frames(),frame,"PVF IMG"));
        return ImgArchive.decode(f,Arrays.copyOfRange(bytes,(int)f.offset(),(int)f.offset()+f.length()));
    }
    public boolean samePayload(int index,EmbeddedPvfImage other)throws IOException {
        var a=frame(index);var b=other.frame(index);
        if(a.type()==17||b.type()==17)return a.type()==b.type()&&a.length()==b.length();
        return a.type()==b.type()&&a.mode()==b.mode()&&a.width()==b.width()&&a.height()==b.height()
                &&Arrays.mismatch(bytes,(int)a.offset(),(int)a.offset()+a.length(),
                        other.bytes,(int)b.offset(),(int)b.offset()+b.length())==-1;
    }
    public static final int WIDTH_FIELD=4, HEIGHT_FIELD=5, COLOR=6, COMPRESSION=7, LINK=8;
    private static final int[] HEADER_OFFSETS={20,24,28,32,8,12,0,4,4};
    public Info info(int index,Map<Field,Integer> fields)throws IOException {
        Info f=info(index);
        if(fields.isEmpty())return f;
        return new Info(fields.getOrDefault(new Field(index,COLOR),f.type()),
                fields.getOrDefault(new Field(index,COMPRESSION),f.mode()),
                fields.getOrDefault(new Field(index,WIDTH_FIELD),f.width()),fields.getOrDefault(new Field(index,HEIGHT_FIELD),f.height()),
                fields.getOrDefault(new Field(index,0),f.x()),fields.getOrDefault(new Field(index,1),f.y()),
                fields.getOrDefault(new Field(index,2),f.canvasWidth()),fields.getOrDefault(new Field(index,3),f.canvasHeight()),
                fields.getOrDefault(new Field(index,LINK),f.target()));
    }
    public int resolve(int index,Map<Field,Integer> fields)throws IOException {
        var seen=new HashSet<Integer>();
        while(true){
            if(!seen.add(index))throw new IOException("IMG 链接帧循环");
            int next=info(index,fields).target();
            if(next<0)return index;
            index=next;
        }
    }
    public void checkField(Field field,int value)throws IOException {
        var f=frame(field.frame);
        if(field.axis==LINK){
            if(f.type()!=17||value<0||value>=size()||value==field.frame)throw new IOException("链接目标须为其他有效帧号");
            return;
        }
        if(f.type()==17)throw new IOException("链接帧共用目标帧，请选择目标帧");
        boolean ok=switch(field.axis){
            case 0,1->value>=-32768&&value<=32768;
            case 2,3->value>=0&&value<=32768;
            case WIDTH_FIELD,HEIGHT_FIELD->value>=0&&value<=16384;
            case COLOR->value>=14&&value<=16;
            case COMPRESSION->value==5||value==6;
            default->false;
        };
        if(!ok)throw new IOException("IMG 字段值超出原生格式范围");
    }
    public void validate(Map<Field,Integer> fields,Set<Pixel> pixels)throws IOException {
        for(var entry:fields.entrySet()){
            var key=entry.getKey();checkField(key,entry.getValue());
            if(key.axis==LINK)resolve(key.frame,fields);
            if(key.axis==WIDTH_FIELD||key.axis==HEIGHT_FIELD){
                var f=info(key.frame,fields);
                if((long)f.width()*f.height()>ImgArchive.MAX_PIXELS)throw new IOException("图像面积超过格式上限");
            }
        }
        for(var p:pixels){
            var f=info(p.frame,fields);
            if(f.target()>=0||p.x<0||p.y<0||p.x>=f.width()||p.y>=f.height())throw new IOException("像素超出裁剪矩形");
        }
    }
    private static void writeColor(byte[] raw,int at,int type,int argb){
        int packed=switch(type){
            case 14 -> ((argb>>>31)<<15)|((argb>>>19&31)<<10)|((argb>>>11&31)<<5)|(argb>>>3&31);
            case 15 -> ((argb>>>28)<<12)|((argb>>>20&15)<<8)|((argb>>>12&15)<<4)|(argb>>>4&15);
            default -> argb;
        };
        int stride=type==16?4:2;
        for(int i=0;i<stride;i++)raw[at+i]=(byte)(packed>>>(8*i));
    }
    private byte[] resized(ImgArchive.Frame f,Info next,byte[] input)throws IOException {
        int stride=next.type()==16?4:2;
        if(f.width()==next.width()&&f.height()==next.height()&&f.type()==next.type())
            return f.mode()==6?ImgArchive.inflate(input,f.width()*f.height()*stride):input;
        byte[] result=new byte[next.width()*next.height()*stride];
        var image=ImgArchive.decode(f,input);
        int width=Math.min(f.width(),next.width()),height=Math.min(f.height(),next.height());
        for(int y=0;y<height;y++){
            NpkResources.checkInterrupted();
            for(int x=0;x<width;x++)writeColor(result,(y*next.width()+x)*stride,next.type(),image.getRGB(x,y));
        }
        return result;
    }
    public byte[] render(Map<Field,Integer> geometry,Map<Pixel,Integer> pixels)throws IOException {
        validate(geometry,pixels.keySet());
        byte[] headers=bytes.clone();
        var buffer=ByteBuffer.wrap(headers).order(ByteOrder.LITTLE_ENDIAN);
        var groups=new TreeMap<Integer,Map<Pixel,Integer>>();
        for(var change:geometry.entrySet()){
            var key=change.getKey();int at=(int)frame(key.frame).header()+HEADER_OFFSETS[key.axis];
            if(buffer.getInt(at)==change.getValue())continue;
            buffer.putInt(at,change.getValue());
            if(key.axis>=WIDTH_FIELD&&key.axis<=COMPRESSION)groups.putIfAbsent(key.frame,new LinkedHashMap<>());
        }
        for(var change:pixels.entrySet())
            groups.computeIfAbsent(change.getKey().frame,k->new LinkedHashMap<>()).put(change.getKey(),change.getValue());
        var changed=new TreeMap<Integer,byte[]>();
        for(var group:groups.entrySet()){
            var f=frame(group.getKey());var next=info(group.getKey(),geometry);
            byte[] original=Arrays.copyOfRange(bytes,(int)f.offset(),(int)f.offset()+f.length());
            byte[] raw=resized(f,next,original);
            int stride=next.type()==16?4:2;
            for(var edit:group.getValue().entrySet()){
                var p=edit.getKey();writeColor(raw,(p.y*next.width()+p.x)*stride,next.type(),edit.getValue());
            }
            byte[] result=raw;
            if(next.mode()==6){
                var packed=new ByteArrayOutputStream();
                try(var zip=new DeflaterOutputStream(packed)){zip.write(raw);}
                result=packed.toByteArray();
            }
            if(next.mode()==6 || f.mode()!=next.mode() || f.length()!=result.length)
                buffer.putInt((int)f.header()+16,result.length);
            changed.put(group.getKey(),result);
        }
        if(changed.isEmpty())return headers;
        var out=new ByteArrayOutputStream(headers.length);
        int cursor=0;
        for(var edit:changed.entrySet()){
            var f=frame(edit.getKey());int at=(int)f.offset();
            out.write(headers,cursor,at-cursor);out.writeBytes(edit.getValue());cursor=at+f.length();
        }
        out.write(headers,cursor,headers.length-cursor);
        return out.toByteArray();
    }
}
