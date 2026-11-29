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
    public void checkField(Field field,int value)throws IOException {
        if(frame(field.frame).type()==17)throw new IOException("链接帧共用目标帧，请选择目标帧");
        if(field.axis<0||field.axis>3||value < (field.axis<2?-32768:0)||value>32768)throw new IOException("帧几何参数超出范围");
    }
    public void checkPixel(Pixel p)throws IOException {
        var f=frame(p.frame);
        if(f.type()==17||p.x<0||p.y<0||p.x>=f.width()||p.y>=f.height())throw new IOException("请选择实体图像的有效像素");
    }
    public byte[] render(Map<Field,Integer> geometry,Map<Pixel,Integer> pixels)throws IOException {
        byte[] headers=bytes.clone();
        var buffer=ByteBuffer.wrap(headers).order(ByteOrder.LITTLE_ENDIAN);
        for(var change:geometry.entrySet()){
            var field=change.getKey();int value=change.getValue();
            checkField(field,value);
            buffer.putInt((int)frame(field.frame).header()+20+field.axis*4,value);
        }
        var groups=new TreeMap<Integer,Map<Pixel,Integer>>();
        for(var change:pixels.entrySet()){
            checkPixel(change.getKey());
            groups.computeIfAbsent(change.getKey().frame,k->new LinkedHashMap<>()).put(change.getKey(),change.getValue());
        }
        var changed=new TreeMap<Integer,byte[]>();
        for(var group:groups.entrySet()){
            var f=frame(group.getKey());
            byte[] original=Arrays.copyOfRange(bytes,(int)f.offset(),(int)f.offset()+f.length());
            int stride=f.type()==16?4:2;
            byte[] raw=f.mode()==6?ImgArchive.inflate(original,f.width()*f.height()*stride):original;
            for(var edit:group.getValue().entrySet()){
                Pixel p=edit.getKey();int argb=edit.getValue(),at=(p.y*f.width()+p.x)*stride;
                int packed=switch(f.type()){
                    case 14 -> ((argb>>>31)<<15)|((argb>>>19&31)<<10)|((argb>>>11&31)<<5)|(argb>>>3&31);
                    case 15 -> ((argb>>>28)<<12)|((argb>>>20&15)<<8)|((argb>>>12&15)<<4)|(argb>>>4&15);
                    default -> argb;
                };
                for(int i=0;i<stride;i++)raw[at+i]=(byte)(packed>>>(8*i));
            }
            byte[] result=raw;
            if(f.mode()==6){
                var packed=new ByteArrayOutputStream();
                try(var zip=new DeflaterOutputStream(packed)){zip.write(raw);}
                result=packed.toByteArray();
                buffer.putInt((int)f.header()+16,result.length);
            }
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
