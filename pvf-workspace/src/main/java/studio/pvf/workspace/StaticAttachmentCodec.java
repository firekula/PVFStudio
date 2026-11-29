package studio.pvf.workspace;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;

/** Static metadata only. All offsets are checked against the original attachment. */
public final class StaticAttachmentCodec {
    private enum Type { INFO, U16, I32, RAR_NAME }
    private record Field(String group,String label,String value,Type type,int offset,int header,int size) {
        String prefix(){return (type==Type.INFO?"-":"+")+"\t"+group+"\t"+label+"\t";}
    }
    private static final byte[] RAR=HexFormat.of().parseHex("526172211A0700");
    private static final byte[] LINK=HexFormat.of().parseHex("4C0000000114020000000000C000000000000046");
    private StaticAttachmentCodec(){}

    private static boolean prefix(byte[] data,byte[] magic){
        return data.length>=magic.length&&Arrays.equals(data,0,magic.length,magic,0,magic.length);
    }
    private static int u16(byte[] b,int at){return Byte.toUnsignedInt(b[at])|Byte.toUnsignedInt(b[at+1])<<8;}
    private static long u32(byte[] b,int at){return u16(b,at)|(long)u16(b,at+2)<<16;}
    private static void put(byte[] b,int at,long v,int width){for(int i=0;i<width;i++)b[at+i]=(byte)(v>>>(8*i));}
    private static void require(boolean condition,String message)throws IOException{if(!condition)throw new IOException(message);}
    private static void info(List<Field> out,String group,String label,String value){out.add(new Field(group,label,value,Type.INFO,0,0,0));}
    private static long crc(byte[] data,int at,int length){var crc=new CRC32();crc.update(data,at,length);return crc.getValue();}

    public static boolean supportedPath(String path){
        String p=path.toLowerCase(Locale.ROOT);return p.endsWith(".rar") || p.endsWith(".exe") || p.endsWith(".lnk");
    }
    public static boolean matches(String path,byte[] data){
        if(!supportedPath(path))return false;
        try{fields(path,data);return true;}catch(IOException invalid){return false;}
    }
    private static List<Field> fields(String path,byte[] data)throws IOException {
        var out=new ArrayList<Field>();String p=path.toLowerCase(Locale.ROOT);
        if(p.endsWith(".rar"))rar(data,out);
        else if(p.endsWith(".exe"))pe(data,out);
        else if(p.endsWith(".lnk"))link(data,out);
        else throw new IOException("无法识别的附件扩展名");
        return out;
    }
    public static String decode(String path,byte[] data)throws IOException {
        var text=new StringBuilder();
        for(var field:fields(path,data)) text.append(field.prefix()).append(field.value()).append('\n');
        return text.toString();
    }
    private static void rar(byte[] b,List<Field> fields)throws IOException {
        require(prefix(b,RAR),"缺少 RAR 4 签名");
        int members=0,start=7;
        boolean main=false;
        while(start<b.length){
            require(b.length-start>=7,"RAR 区块头不完整");
            int type=Byte.toUnsignedInt(b[start+2]), flags=u16(b,start+3), size=u16(b,start+5);
            require(size>=7 && size<=b.length-start,"RAR 区块长度越界");
            require((crc(b,start+2,size-2)&65535)==u16(b,start),"RAR 头 CRC 校验失败");
            long packed=0;
            if((flags&0x8000)!=0){
                require(size>=11,"RAR 数据长度字段缺失");
                packed=u32(b,start+7);
            }
            if(type==0x73) {
                require(!main&&(flags&0x80)==0,"RAR 卷头重复或已加密");main=true;
            } else if(type==0x74){
                require(main&&size>=32,"RAR 成员头不完整");
                int skip=(flags&0x100)!=0?8:0;
                require(size>=32+skip,"RAR 大文件头不完整");
                if(skip!=0)require(u32(b,start+32)==0,"RAR 成员长度超出附件");
                int name=start+32+skip,n=u16(b,start+26);
                require(n>0 && n<=start+size-name,"RAR 成员名越界");
                String section="成员 "+(++members);
                boolean printable=true;
                for(int i=0;i<n;i++) if(b[name+i]<32 || b[name+i]>126){printable=false;break;}
                String filename=printable?new String(b,name,n,StandardCharsets.US_ASCII):HexFormat.of().formatHex(b,name,name+n);
                // Split names and alternate Unicode forms require updating several coupled headers.
                boolean editable=printable&&(flags&0x0203)==0;
                fields.add(new Field(section,"成员名",filename,editable?Type.RAR_NAME:Type.INFO,name,start,n));
                info(fields,section,"压缩字节",Long.toString(packed));
                info(fields,section,"展开字节",Long.toString(u32(b,start+11)));
                info(fields,section,"数据 CRC32","%08X".formatted(u32(b,start+16)));
            }
            require(packed<=b.length-start-size,"RAR 成员数据越界");
            start+=size+(int)packed;
            if(type==0x7b)break;
        }
        require(main&&members>0,"没有可识别的 RAR 成员目录");
    }

    private static int peHeader(byte[] b)throws IOException{
        require(b.length>=64&&b[0]=='M'&&b[1]=='Z',"缺少完整 MZ 头");
        long value=u32(b,60);require(value>=64&&value<=b.length-24,"PE 头偏移越界");int p=(int)value;
        require(u32(b,p)==0x4550,"未找到 PE 签名");return p;
    }
    private static void pe(byte[] b,List<Field> fields)throws IOException {
        int p=peHeader(b),opt=p+24,n=u16(b,p+6),length=u16(b,p+20);
        require(n>0&&n<=96&&length>=68&&length<=b.length-opt&&n*40<=b.length-opt-length,"PE 节表或可选头不完整");
        int magic=u16(b,opt),dirs=switch(magic){case 0x10b->96;case 0x20b->112;default->throw new IOException("无法识别的 PE 可选头");};
        require(length>=dirs,"PE 数据目录边界错误");
        long count=u32(b,opt+dirs-4);require(count<=(length-dirs)/8,"PE 数据目录被截断");
        boolean signed=count>4&&(u32(b,opt+dirs+32)!=0||u32(b,opt+dirs+36)!=0);
        info(fields,"映像","体系结构","0x%04X".formatted(u16(b,p+4)));
        for(int i=0;i<2;i++){
            int at=opt+44+i*2;fields.add(new Field("映像",i==0?"映像主版本":"映像次版本",Integer.toString(u16(b,at)),signed?Type.INFO:Type.U16,at,0,2));
        }
        info(fields,"映像","证书表",signed?"存在":"无");
        for(int i=0;i<n;i++){
            int sh=opt+length+i*40,k=0;while(k<8&&b[sh+k]!=0)k++;
            String name=new String(b,sh,k,StandardCharsets.US_ASCII).replaceAll("[^ -~]","?");
            long size=u32(b,sh+16),at=u32(b,sh+20);
            require(size==0||at<=b.length&&size<=b.length-at,"PE 节数据越界");
            info(fields,"节 "+(i+1),name,"RVA %08X · 文件偏移 %08X · %d 字节".formatted(u32(b,sh+12),at,size));
        }
    }
    private static void link(byte[] b,List<Field> fields)throws IOException {
        require(b.length>=76&&prefix(b,LINK),"缺少完整 Shell Link 头");
        long flags=u32(b,20);
        info(fields,"链接头","标志","0x%08X".formatted(flags));
        fields.add(new Field("显示","图标索引",Integer.toString((int)u32(b,56)),Type.I32,56,0,4));
        info(fields,"显示","显示命令",Long.toString(u32(b,60)));
        int pos=76;
        if((flags&1)!=0){
            require(b.length-pos>=2,"缺少目标 ID 列表");int n=u16(b,pos);
            require(n<=b.length-pos-2,"目标 ID 列表截断");pos+=2+n;
        }
        if((flags&2)!=0){
            require(b.length-pos>=4,"缺少链接信息");long n=u32(b,pos);
            require(n>=28&&n<=b.length-pos,"链接信息截断");pos+=(int)n;
        }
        String[] titles={"说明","相对路径","工作目录","参数","图标位置"};
        boolean unicode=(flags&128)!=0;
        for(int i=0;i<titles.length;i++)if((flags&(4<<i))!=0){
            require(b.length-pos>=2,"缺少字符串长度");int n=u16(b,pos)*(unicode?2:1);pos+=2;
            require(n<=b.length-pos,"链接字符串截断");
            String s=new String(b,pos,n,unicode?StandardCharsets.UTF_16LE:StandardCharsets.ISO_8859_1)
                    .replace("\t","\\t").replace("\r","\\r").replace("\n","\\n");
            info(fields,"字符串",titles[i],s);pos+=n;
        }
        info(fields,"附加区","保留字节",Integer.toString(b.length-pos));
    }

    public static byte[] encode(String path,String text,byte[] original)throws IOException {
        List<Field> fields=fields(path,original);var lines=text.lines().toList();
        require(lines.size()==fields.size(),"附件元数据行数已变化");
        byte[] fixed=original.clone();
        var renamed=new ArrayList<Field>();var values=new ArrayList<byte[]>();
        boolean checksum=false;
        for(int i=0;i<fields.size();i++) {
            var field=fields.get(i);String line=lines.get(i),prefix=field.prefix();
            require(line.startsWith(prefix),"附件元数据行标识已变化");
            String value=line.substring(prefix.length());if(value.equals(field.value()))continue;
            switch(field.type()){
                case INFO->throw new IOException("此元数据由原生结构确定："+field.label());
                case RAR_NAME->{
                    require(value.chars().allMatch(c->c>=32&&c<127)&&!value.isBlank(),"成员名需要可显示的 ASCII 字符");
                    String[] parts=value.replace('\\','/').split("/",-1);
                    require(Arrays.stream(parts).noneMatch(s->s.isBlank()||s.equals(".")||s.equals("..")||s.contains(":")),"成员名需要相对目录路径");
                    require(lines.stream().filter(s->s.endsWith("\t"+value)&&s.contains("\t成员名\t")).count()==1,"成员名重复");
                    byte[] bytes=value.getBytes(StandardCharsets.US_ASCII);
                    require(u16(original,field.header()+5)+bytes.length-field.size()<=65535,"成员名过长");
                    renamed.add(field);values.add(bytes);
                }
                case I32,U16->{
                    int number;try{number=Integer.parseInt(value);}catch(NumberFormatException e){throw new IOException("请输入整数",e);}
                    require(field.type()==Type.I32||number>=0&&number<=65535,"版本应在 0–65535 之间");
                    put(fixed,field.offset(),number,field.size());
                    checksum|=field.type()==Type.U16;
                }
            }
        }
        if(checksum){
            int at=peHeader(fixed)+24+64;
            if(u32(original,at)!=0){
                put(fixed,at,0,4);long total=0;
                for(int j=0;j<fixed.length;j+=2){total+=Byte.toUnsignedInt(fixed[j])+(j+1<fixed.length?(Byte.toUnsignedInt(fixed[j+1])<<8):0);total=(total&65535)+(total>>>16);}
                total=(total&65535)+(total>>>16);put(fixed,at,total+fixed.length,4);
            }
        }
        if(renamed.isEmpty())return fixed;
        var out=new ByteArrayOutputStream();int cursor=0;
        for(int i=0;i<renamed.size();i++){
            var f=renamed.get(i);byte[] name=values.get(i);int h=f.header(),oldSize=u16(original,h+5);
            out.write(original,cursor,h-cursor);
            byte[] header=new byte[oldSize+name.length-f.size()];int nameAt=f.offset()-h;
            System.arraycopy(original,h,header,0,nameAt);System.arraycopy(name,0,header,nameAt,name.length);
            int tail=nameAt+f.size();System.arraycopy(original,h+tail,header,nameAt+name.length,oldSize-tail);
            put(header,26,name.length,2);put(header,5,header.length,2);put(header,0,crc(header,2,header.length-2),2);
            out.writeBytes(header);cursor=h+oldSize;
        }
        out.write(original,cursor,original.length-cursor);return out.toByteArray();
    }
}
