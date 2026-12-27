package studio.pvf.workspace;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;

/** Static metadata only. All offsets are checked against the original attachment. */
public final class StaticAttachmentCodec {
    private enum Type { INFO, U16, I32, U32, SECTION, SHOW, HOTKEY, LINK_STRING, LINK_TARGET, FILE_TIME, FILE_ATTRIBUTES, RAR_NAME, RAR_DATA }
    private static final String COMPRESSED = "保留原压缩内容";
    private static final Charset ANSI = Charset.forName("windows-1252");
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
    private static void number(List<Field> out,String group,String label,Type type,byte[] b,int at,int width,boolean readOnly){
        long value=width==2?u16(b,at):u32(b,at);
        if(type==Type.I32)value=(int)value;
        out.add(new Field(group,label,Long.toString(value),readOnly?Type.INFO:type,at,0,width));
    }
    private static long crc(byte[] data,int at,int length){var crc=new CRC32();crc.update(data,at,length);return crc.getValue();}

    public static boolean supportedPath(String path){
        String p=path.toLowerCase(Locale.ROOT);return p.endsWith(".rar") || p.endsWith(".exe") || p.endsWith(".lnk");
    }
    public static boolean matches(String path,byte[] data){
        if(!supportedPath(path))return false;
        try{fields(path,data,ANSI);return true;}catch(IOException invalid){return false;}
    }
    private static List<Field> fields(String path,byte[] data,Charset fallback)throws IOException {
        var out=new ArrayList<Field>();String p=path.toLowerCase(Locale.ROOT);
        if(p.endsWith(".rar"))rar(data,out);
        else if(p.endsWith(".exe"))pe(data,out);
        else if(p.endsWith(".lnk"))link(data,out,fallback);
        else throw new IOException("无法识别的附件扩展名");
        return out;
    }
    public static String decode(String path,byte[] data)throws IOException {
        return decode(path,data,ANSI);
    }
    public static String decode(String path,byte[] data,Charset fallback)throws IOException {
        var text=new StringBuilder();
        for(var field:fields(path,data,fallback)) text.append(field.prefix()).append(field.value()).append('\n');
        return text.toString();
    }
    private static void rar(byte[] b,List<Field> fields)throws IOException {
        require(prefix(b,RAR),"缺少 RAR 4 签名");
        int members=0,start=7;
        boolean main=false,plainArchive=true,terminated=false;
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
                plainArchive &= flags==0;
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
                boolean editable=printable&&(flags&0x0203)==0&&(flags&0xe0)!=0xe0;
                fields.add(new Field(section,"成员名",filename,editable?Type.RAR_NAME:Type.INFO,name,start,n));
                info(fields,section,"压缩字节",Long.toString(packed));
                info(fields,section,"展开字节",Long.toString(u32(b,start+11)));
                info(fields,section,"数据 CRC32","%08X".formatted(u32(b,start+16)));
                int method=Byte.toUnsignedInt(b[start+25]);
                info(fields,section,"压缩方法","0x%02X".formatted(method));
                boolean directory=(flags&0xe0)==0xe0;
                plainArchive &= (flags & ~(0x8000|0x1000|0xe0|0x0200))==0;
                if(!directory&&(flags&0x8000)!=0 && packed<=b.length-start-size && method>=0x30&&method<=0x35){
                    String content=COMPRESSED;
                    if(method==0x30){
                        require(packed==u32(b,start+11)&&crc(b,start+size,(int)packed)==u32(b,start+16),"RAR 存储成员 CRC 或长度错误");
                        content=HexFormat.of().formatHex(b,start+size,start+size+(int)packed);
                    }
                    fields.add(new Field(section,"成员内容",content,Type.RAR_DATA,start+size,start,(int)packed));
                }
            }else if(type==0x7b){
                plainArchive &= (flags & ~0x4000)==0 && size==7;
            }else{
                plainArchive=false;
            }
            require(packed<=b.length-start-size,"RAR 成员数据越界");
            start+=size+(int)packed;
            if(type==0x7b){terminated=true;break;}
        }
        require(main&&members>0,"没有可识别的 RAR 成员目录");
        if(!plainArchive||!terminated||start!=b.length)fields.removeIf(f->f.type()==Type.RAR_DATA);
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
        number(fields,"映像","COFF 时间戳",Type.U32,b,p+8,4,signed);
        number(fields,"版本","操作系统主版本",Type.U16,b,opt+40,2,signed);
        number(fields,"版本","操作系统次版本",Type.U16,b,opt+42,2,signed);
        number(fields,"版本","子系统主版本",Type.U16,b,opt+48,2,signed);
        number(fields,"版本","子系统次版本",Type.U16,b,opt+50,2,signed);
        for(int i=0;i<n;i++){
            int sh=opt+length+i*40,k=0;while(k<8&&b[sh+k]!=0)k++;
            String name=new String(b,sh,k,StandardCharsets.US_ASCII).replaceAll("[^ -~]","?");
            long size=u32(b,sh+16),at=u32(b,sh+20);
            require(size==0||at<=b.length&&size<=b.length-at,"PE 节数据越界");
            info(fields,"节 "+(i+1),name,"RVA %08X · 文件偏移 %08X · %d 字节".formatted(u32(b,sh+12),at,size));
            boolean shortName=k>0 && !name.startsWith("/");
            for(int j=0;j<8;j++)shortName &= j<k?b[sh+j]>=32&&b[sh+j]<127:b[sh+j]==0;
            fields.add(new Field("节 "+(i+1),"节名称",name,shortName&&!signed?Type.SECTION:Type.INFO,sh,0,8));
        }
    }
    private static void link(byte[] b,List<Field> fields,Charset fallback)throws IOException {
        require(b.length>=76&&prefix(b,LINK),"缺少完整 Shell Link 头");
        long flags=u32(b,20);
        info(fields,"链接头","标志","0x%08X".formatted(flags));
        fields.add(new Field("显示","图标索引",Integer.toString((int)u32(b,56)),Type.I32,56,0,4));
        number(fields,"显示","显示命令",Type.SHOW,b,60,4,false);
        number(fields,"显示","热键",Type.HOTKEY,b,64,2,false);
        var local=LocalShellLink.inspect(b,fallback);
        fields.add(new Field("目标快照","文件属性","0x%08X".formatted(u32(b,24)),local==null?Type.INFO:Type.FILE_ATTRIBUTES,24,0,4));
        number(fields,"目标快照","文件字节",Type.U32,b,52,4,local==null);
        String[] times={"创建时间 UTC","访问时间 UTC","修改时间 UTC"};
        for(int i=0;i<times.length;i++){
            int at=28+i*8;fields.add(new Field("目标快照",times[i],LocalShellLink.timestamp(b,at),local==null?Type.INFO:Type.FILE_TIME,at,0,8));
        }
        int pos=76;
        if((flags&1)!=0){
            require(b.length-pos>=2,"缺少目标 ID 列表");int n=u16(b,pos);
            require(n<=b.length-pos-2,"目标 ID 列表截断");pos+=2+n;
        }
        if((flags&2)!=0){
            require(b.length-pos>=4,"缺少链接信息");long n=u32(b,pos);
            require(n>=28&&n<=b.length-pos,"链接信息截断");
            int end=pos+(int)n;
            if((u32(b,pos+8)&1)!=0){
                long header=u32(b,pos+4),offset=u32(b,pos+16);
                boolean wide=header>=36 && header<=n && u32(b,pos+28)!=0;
                if(wide)offset=u32(b,pos+28);
                if(offset>=header&&offset<n){
                    int from=pos+(int)offset,to=from;
                    if(wide){while(to+1<end&&u16(b,to)!=0)to+=2;}
                    else{while(to<end&&b[to]!=0)to++;}
                    var raw=Arrays.copyOfRange(b,from,to);
                    Charset cp=wide?StandardCharsets.UTF_16LE:targetCharset(b,raw,fallback);
                    try{if(local!=null)fields.add(new Field("目标信息","目标路径",local.path(),Type.LINK_TARGET,0,0,0));
                        else info(fields,"目标信息","本机目标路径",singleLine(TextCodec.decode(raw,cp)));}
                    catch(java.nio.charset.CharacterCodingException invalid){info(fields,"目标信息","本机目标原始字节",HexFormat.of().formatHex(raw));}
                }
            }
            pos=end;
        }
        String[] titles={"说明","相对路径","工作目录","参数","图标位置"};
        boolean unicode=(flags&128)!=0;
        for(int i=0;i<titles.length;i++){
            int flag=4<<i,begin=pos;String value="";boolean editable=true;
            if((flags&flag)!=0){
                require(b.length-pos>=2,"缺少字符串长度");int n=u16(b,pos)*(unicode?2:1);pos+=2;
                require(n<=b.length-pos,"链接字符串截断");
                byte[] raw=Arrays.copyOfRange(b,pos,pos+n);
                try{value=singleLine(TextCodec.decode(raw,unicode?StandardCharsets.UTF_16LE:fallback));}
                catch(java.nio.charset.CharacterCodingException invalid){value=HexFormat.of().formatHex(raw);editable=false;}
                pos+=n;
            }
            fields.add(new Field("字符串",titles[i],value,editable?Type.LINK_STRING:Type.INFO,begin,flag,pos-begin));
        }
        info(fields,"附加区","保留字节",Integer.toString(b.length-pos));
    }

    private static Charset targetCharset(byte[] link,byte[] path,Charset fallback){
        // The ID list commonly repeats each file name in UTF-16. Match that native spelling when available.
        String wide0=new String(link,StandardCharsets.UTF_16LE),wide1=new String(link,1,link.length-1,StandardCharsets.UTF_16LE);
        for(String name:List.of("GBK","MS949","Big5","windows-31j","windows-1252"))try{
            Charset cp=Charset.forName(name);
            for(String segment:TextCodec.decode(path,cp).split("\\\\"))if(segment.chars().anyMatch(c->c>127)
                    && (wide0.contains(segment)||wide1.contains(segment)))return cp;
        }catch(java.nio.charset.CharacterCodingException ignored){}
        return fallback;
    }
    private static String singleLine(String text){return text.replace("%","%25").replace("\t","%09").replace("\r","%0D").replace("\n","%0A").replace("\0","%00");}
    private static String linkValue(String text){return text.replace("%00","\0").replace("%0A","\n").replace("%0D","\r").replace("%09","\t").replace("%25","%");}

    public static byte[] encode(String path,String text,byte[] original)throws IOException {
        return encode(path,text,original,ANSI);
    }
    public static byte[] encode(String path,String text,byte[] original,Charset fallback)throws IOException {
        List<Field> fields=fields(path,original,fallback);var lines=text.lines().toList();
        require(lines.size()==fields.size(),"附件元数据行数已变化");
        byte[] fixed=original.clone();
        var links=new ArrayList<Replacement>();
        var rar=new java.util.LinkedHashMap<Integer,MemberChange>();
        boolean checksum=false;
        boolean changeSnapshot=false;String newTarget=null;
        for(int i=0;i<fields.size();i++) {
            var field=fields.get(i);String line=lines.get(i),prefix=field.prefix();
            require(line.startsWith(prefix),"附件元数据行标识已变化");
            String value=line.substring(prefix.length());if(value.equals(field.value()))continue;
            switch(field.type()){
                case INFO->throw new IOException("此元数据由原生结构确定："+field.label());
                case LINK_TARGET->{LocalShellLink.checkPath(value);newTarget=value;}
                case FILE_TIME->{put(fixed,field.offset(),LocalShellLink.ticks(value),8);changeSnapshot=true;}
                case FILE_ATTRIBUTES->{put(fixed,field.offset(),attributes(value),4);changeSnapshot=true;}
                case RAR_NAME->{
                    validateMetadata("rar",field.label(),value);
                    require(lines.stream().filter(s->s.contains("\t成员名\t")&&s.toLowerCase(Locale.ROOT).endsWith("\t"+value.toLowerCase(Locale.ROOT))).count()==1,"成员名重复");
                    var change=rar.computeIfAbsent(field.header(),ignored->new MemberChange());
                    change.nameField=field;
                    change.name=value.getBytes(StandardCharsets.US_ASCII);
                }
                case RAR_DATA->{
                    var change=rar.computeIfAbsent(field.header(),ignored->new MemberChange());
                    change.data=memberBytes(value);
                }
                case LINK_STRING->{
                    boolean unicode=(u32(original,20)&128)!=0;
                    byte[] payload=TextCodec.encode(linkValue(value),unicode?StandardCharsets.UTF_16LE:fallback);
                    int count=payload.length/(unicode?2:1);
                    require(count<=65535,"快捷方式字符串超过 65535 个编码单元");
                    byte[] serialized=count==0?new byte[0]:new byte[payload.length+2];
                    if(count!=0){put(serialized,0,count,2);System.arraycopy(payload,0,serialized,2,payload.length);}
                    long flags=u32(fixed,20);
                    put(fixed,20,count==0?flags&~field.header():flags|field.header(),4);
                    links.add(new Replacement(field.offset(),field.size(),serialized));
                }
                case SECTION->{
                    validateMetadata("executable",field.label(),value);
                    byte[] bytes=value.getBytes(StandardCharsets.US_ASCII);
                    Arrays.fill(fixed,field.offset(),field.offset()+8,(byte)0);
                    System.arraycopy(bytes,0,fixed,field.offset(),bytes.length);
                }
                case I32,U16,U32,SHOW,HOTKEY->{
                    validateNumber(field.type(),value);
                    put(fixed,field.offset(),Long.parseLong(value),field.size());
                    changeSnapshot|=field.label().equals("文件字节");
                }
            }
            checksum|=path.toLowerCase(Locale.ROOT).endsWith(".exe");
        }
        if(checksum){
            int at=peHeader(fixed)+24+64;
            if(u32(original,at)!=0){
                put(fixed,at,0,4);long total=0;
                for(int j=0;j<fixed.length;j+=2){total+=Byte.toUnsignedInt(fixed[j])+(j+1<fixed.length?(Byte.toUnsignedInt(fixed[j+1])<<8):0);total=(total&65535)+(total>>>16);}
                total=(total&65535)+(total>>>16);put(fixed,at,total+fixed.length,4);
            }
        }
        if(!rar.isEmpty())return replaceMembers(fixed,rar);
        if(!links.isEmpty()){
            var out=new ByteArrayOutputStream();int cursor=0;
            for(var r:links){
                out.write(fixed,cursor,r.offset()-cursor);out.writeBytes(r.value());
                cursor=r.offset()+r.length();
            }
            out.write(fixed,cursor,fixed.length-cursor);fixed=out.toByteArray();
        }
        return newTarget!=null||changeSnapshot?LocalShellLink.write(fixed,newTarget,fallback):fixed;
    }

    private record Replacement(int offset,int length,byte[] value){}
    private static final class MemberChange {
        Field nameField;
        byte[] name;
        byte[] data;
    }
    private static byte[] replaceMembers(byte[] original,java.util.Map<Integer,MemberChange> changes)throws IOException{
        var out=new ByteArrayOutputStream();
        int cursor=0;
        for(var entry:changes.entrySet()){
            int h=entry.getKey(),oldSize=u16(original,h+5),oldData=(int)u32(original,h+7);
            var change=entry.getValue();
            byte[] header=Arrays.copyOfRange(original,h,h+oldSize);
            if(change.name!=null){
                int at=change.nameField.offset()-h,oldName=change.nameField.size();
                int length=oldSize+change.name.length-oldName;
                require(length<=65535,"RAR 成员名过长");
                byte[] updated=new byte[length];
                System.arraycopy(header,0,updated,0,at);
                System.arraycopy(change.name,0,updated,at,change.name.length);
                System.arraycopy(header,at+oldName,updated,at+change.name.length,oldSize-at-oldName);
                header=updated;put(header,5,length,2);put(header,26,change.name.length,2);
            }
            if(change.data!=null){
                put(header,7,change.data.length,4);put(header,11,change.data.length,4);
                put(header,16,crc(change.data,0,change.data.length),4);header[25]=0x30;
            }
            put(header,0,crc(header,2,header.length-2),2);
            out.write(original,cursor,h-cursor);out.writeBytes(header);
            if(change.data==null)out.write(original,h+oldSize,oldData);else out.writeBytes(change.data);
            cursor=h+oldSize+oldData;
        }
        out.write(original,cursor,original.length-cursor);return out.toByteArray();
    }
    /** A one-file archive can be expanded without extracting paths or matching member names. */
    public record RarMember(byte[] archive,byte[] stored,int length,long crc){}
    public static RarMember member(byte[] bytes,String group)throws IOException{
        var f=fields("member.rar",bytes,ANSI).stream().filter(field->field.type()==Type.RAR_DATA&&field.group().equals(group))
                .findFirst().orElseThrow(()->new IOException("请选择有独立内容的普通成员"));
        int header=f.header(),start=f.offset(),packed=f.size();
        long size=u32(bytes,header+11),crc=u32(bytes,header+16);
        require(size<=Integer.MAX_VALUE,"成员过大");
        if(bytes[header+25]==0x30)return new RarMember(null,Arrays.copyOfRange(bytes,start,start+packed),(int)size,crc);
        byte[] prefix=HexFormat.of().parseHex("526172211A0700CF907300000D00000000000000");
        byte[] end=HexFormat.of().parseHex("C43D7B00400700");
        var out=new ByteArrayOutputStream();out.writeBytes(prefix);out.write(bytes,header,start+packed-header);out.writeBytes(end);
        return new RarMember(out.toByteArray(),null,(int)size,crc);
    }
    private static byte[] memberBytes(String value)throws IOException{
        if(value.equals(COMPRESSED))throw new IOException("请重新选择原压缩内容，或输入成员字节");
        try{return HexFormat.of().parseHex(value);}
        catch(IllegalArgumentException invalid){throw new IOException("成员内容需要完整的十六进制字节",invalid);}
    }
    public static void validateMetadata(String kind,String label,String value)throws IOException{
        require(value.chars().noneMatch(c->c<32||c==127),"字段含有控制字符");
        if(kind.equals("rar")){
            if(label.equals("成员内容")){memberBytes(value);return;}
            require(value.chars().allMatch(c->c<127)&&!value.isBlank(),"成员名需要可显示的 ASCII 字符");
            String[] parts=value.replace('\\','/').split("/",-1);
            require(Arrays.stream(parts).noneMatch(s->s.isBlank()||s.equals(".")||s.equals("..")||s.contains(":")),"成员名需要相对目录路径");
        }else if(kind.equals("shortcut")){
            switch(label){
                case "目标路径"->LocalShellLink.checkPath(value);
                case "文件属性"->attributes(value);
                case "创建时间 UTC","访问时间 UTC","修改时间 UTC"->LocalShellLink.ticks(value);
                case "文件字节"->validateNumber(Type.U32,value);
                case "图标索引"->validateNumber(Type.I32,value);
                case "显示命令"->validateNumber(Type.SHOW,value);
                case "热键"->validateNumber(Type.HOTKEY,value);
                default->{}
            }
        }else if(kind.equals("executable")){
            if(label.equals("节名称"))require(!value.isBlank()&&!value.startsWith("/")&&value.length()<=8&&value.chars().allMatch(c->c>=32&&c<127),"节名称需要 1–8 个可显示 ASCII 字符");
            else validateNumber(label.equals("COFF 时间戳")?Type.U32:Type.U16,value);
        }
    }
    private static long attributes(String input)throws IOException{
        try{
            String value=input.strip();long n=value.startsWith("0x")?Long.parseLong(value.substring(2),16):Long.parseLong(value);
            if(n<0||n>0xffffffffL)throw new NumberFormatException();return n;
        }catch(NumberFormatException e){throw new IOException("文件属性需要 32 位无符号数，可使用 0x 开头的十六进制",e);}
    }
    private static void validateNumber(Type type,String value)throws IOException{
        long n;try{n=Long.parseLong(value);}catch(NumberFormatException e){throw new IOException("请输入整数",e);}
        boolean valid=switch(type){
            case I32->n>=Integer.MIN_VALUE&&n<=Integer.MAX_VALUE;
            case U16->n>=0&&n<=65535;
            case U32->n>=0&&n<=0xffff_ffffL;
            case SHOW->n==1||n==3||n==7;
            case HOTKEY->n>=0&&n<=0x7ff;
            default->false;
        };
        require(valid,type==Type.SHOW?"显示命令可设为 1（正常）、3（最大化）或 7（最小化）":"数值超出此字段的原生范围");
    }
}
