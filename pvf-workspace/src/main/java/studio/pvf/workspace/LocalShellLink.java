package studio.pvf.workspace;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

/** Local filesystem PIDLs and LinkInfo which give independent, matching targets. */
final class LocalShellLink {
    private static final byte[] COMPUTER=HexFormat.of().parseHex("14001F50E04FD020EA3A6910A2D808002B30309D");
    private static final BigInteger TICKS=BigInteger.valueOf(10_000_000);
    private static final long EPOCH=11_644_473_600L;
    private static final Charset WIDE=StandardCharsets.UTF_16LE;
    record Layout(String path,int info,int strings,int extra,byte[] volume,Charset ansi,List<byte[]> items){}
    private static int word(byte[] b,int at){return (b[at]&255)|((b[at+1]&255)<<8);}
    private static int dword(byte[] b,int at){return word(b,at)|(word(b,at+2)<<16);}
    private static void put(byte[] b,int at,long n,int len){for(int i=0;i<len;i++)b[at+i]=(byte)(n>>>(i*8));}
    private static void require(boolean ok)throws IOException{if(!ok)throw new IOException("此快捷方式的本地目标结构不一致");}
    static String timestamp(byte[] b,int at){
        var ticks=BigInteger.valueOf(Integer.toUnsignedLong(dword(b,at+4))).shiftLeft(32)
                .add(BigInteger.valueOf(Integer.toUnsignedLong(dword(b,at))));
        if(ticks.signum()==0)return "未设置";
        var parts=ticks.divideAndRemainder(TICKS);
        return Instant.ofEpochSecond(parts[0].longValue()-EPOCH,parts[1].longValue()*100).toString();
    }
    static long ticks(String text)throws IOException{
        if(text.equals("未设置"))return 0;
        try{
            var t=Instant.parse(text);if(t.getNano()%100!=0)throw new IllegalArgumentException();
            var n=BigInteger.valueOf(t.getEpochSecond()+EPOCH).multiply(TICKS).add(BigInteger.valueOf(t.getNano()/100));
            if(n.signum()<0||n.bitLength()>64)throw new IllegalArgumentException();
            return n.longValue();
        }catch(RuntimeException problem){throw new IOException("请输入 UTC 时间，如 2026-11-29T08:09:10Z，精度为 100 纳秒",problem);}
    }
    static void checkPath(String value)throws IOException{
        if(value.length()<3||value.length()>32767||!value.substring(0,3).matches("[A-Za-z]:\\\\"))
            throw new IOException("请输入带盘符的绝对本地路径");
        if(value.length()==3)return;
        for(String part:value.substring(3).split("\\\\",-1))
            if(part.isEmpty()||part.length()>255||part.endsWith(" ")||part.endsWith(".")||
                    part.chars().anyMatch(c->c<32||"<>:\"/|?*".indexOf(c)>=0))
                throw new IOException("目标路径中含无效的 Windows 文件名");
    }
    static Layout inspect(byte[] b,Charset fallback){
        try{return read(b,fallback);}catch(IOException|IndexOutOfBoundsException unsupported){return null;}
    }
    private static Layout read(byte[] b,Charset fallback)throws IOException{
        int flags=dword(b,20);
        require((flags&3)==3&&(flags&~0x800ff)==0);
        int end=78+word(b,76);require(end+28<=b.length&&end>=125);
        require(Arrays.equals(b,78,98,COMPUTER,0,20)&&word(b,98)==25&&b[100]==0x2f&&b[102]==':'&&b[103]=='\\');
        StringBuilder path=new StringBuilder().append((char)b[101]).append(":\\");
        var items=new ArrayList<byte[]>();
        int at=123;
        while(at<end-2){
            int n=word(b,at);require(n>=20&&n<=end-at-2);
            int type=b[at+2]&255;
            require(type==0x31||type==0x35||type==0x32||type==0x36);
            int ext=word(b,at+n-2);require(ext>=14&&ext+20<=n&&word(b,at+ext)==n-ext&&dword(b,at+ext+4)==0xbeef0004);
            int version=word(b,at+ext+2);require(version==8||version==9);
            int name=ext+word(b,at+ext+16),stop=name;require(name>=ext+18&&name<n-2);
            while(stop+1<n-2&&word(b,at+stop)!=0)stop+=2;
            require(stop+2<=n-2&&word(b,at+stop)==0);
            if(!items.isEmpty())path.append('\\');
            path.append(TextCodec.decode(Arrays.copyOfRange(b,at+name,at+stop),WIDE));
            items.add(Arrays.copyOfRange(b,at,at+n));at+=n;
        }
        require(at==end-2&&word(b,at)==0);checkPath(path.toString());
        int length=dword(b,end),header=dword(b,end+4);
        require(length>=header&&(header==28||header==36)&&length<=b.length-end&&dword(b,end+8)==1&&dword(b,end+20)==0);
        int vol=dword(b,end+12),base=dword(b,end+16),suffix=dword(b,end+24);
        require(vol>=header&&vol<=length-17&&base>=vol+17&&base<length&&suffix>base&&suffix<length);
        int vlen=dword(b,end+vol);
        require(vlen>=17&&vlen<=base-vol&&b[end+suffix]==0);
        int nul=end+base;while(nul<end+suffix&&b[nul]!=0)nul++;
        require(nul<end+suffix);
        byte[] ansi=Arrays.copyOfRange(b,end+base,nul);
        Charset cp=fallback;
        for(Charset candidate:List.of(fallback,Charset.forName("GBK"),Charset.forName("MS949"),Charset.forName("Big5"),Charset.forName("windows-31j"),Charset.forName("windows-1252")))
            if(Arrays.equals(path.toString().getBytes(candidate),ansi)){cp=candidate;break;}
        if(header==36){
            int wide=dword(b,end+28),wsuffix=dword(b,end+32);
            require(wide>0&&wide<=length-2&&wsuffix>wide&&wsuffix<=length-2&&word(b,end+wsuffix)==0);
            int p=wide;while(p<=length-2&&word(b,end+p)!=0)p+=2;
            require(p<=length-2&&TextCodec.decode(Arrays.copyOfRange(b,end+wide,end+p),WIDE).equalsIgnoreCase(path.toString()));
        }else require(Arrays.equals(path.toString().getBytes(cp),ansi));
        int strings=end+length,extra=strings;
        for(int i=0;i<5;i++)if((flags&(4<<i))!=0){
            require(extra<=b.length-2);extra+=2+word(b,extra)*((flags&128)!=0?2:1);require(extra<=b.length);
        }
        int p=extra;
        while(p<=b.length-8&&dword(b,p)!=0){
            int n=dword(b,p);require(n>=8&&n<=b.length-p);
            int sig=dword(b,p+4);
            require(sig==0xa0000003&&n==96||sig==0xa0000009&&targetProperties(b,p+8,p+n));
            p+=n;
        }
        require(p==b.length-4&&dword(b,p)==0);
        return new Layout(path.toString(),end,strings,extra,Arrays.copyOfRange(b,end+vol,end+vol+vlen),cp,List.copyOf(items));
    }
    // Only remove property stores fully accounted for as cached data about the old filesystem target.
    private static boolean targetProperties(byte[] b,int pos,int end){
        while(pos<=end-4&&dword(b,pos)!=0){
            int size=dword(b,pos);if(size<28||size>end-pos||dword(b,pos+4)!=0x53505331)return false;
            String guid=HexFormat.of().formatHex(b,pos+8,pos+24);
            int p=pos+24;
            while(p<=pos+size-4&&dword(b,p)!=0){
                int n=dword(b,p);if(n<13||n>pos+size-p)return false;
                int id=dword(b,p+4);
                boolean known=switch(guid){
                    case "30f125b7ef471a10a5f102608c9eebac"->id==10||id==4||id==14||id==15;
                    case "ed30bdda43008947a7f8d013a4736622"->id==100;
                    case "a66a63283d95d211b5d600c04fd918d0"->id==30;
                    default->false;
                };
                if(!known)return false;p+=n;
            }
            if(p!=pos+size-4||dword(b,p)!=0)return false;pos+=size;
        }
        return pos==end-4&&dword(b,pos)==0;
    }

    static byte[] write(byte[] b,String target,Charset fallback)throws IOException{
        var old=read(b,fallback);boolean moved=target!=null&&!target.equals(old.path);
        String path=moved?target:old.path;checkPath(path);
        if(path.length()==3&&(dword(b,24)&0x10)==0)throw new IOException("盘符根目录需要目录属性");
        byte[] id;
        if(moved){
            var out=new ByteArrayOutputStream();out.writeBytes(COMPUTER);
            byte[] drive=Arrays.copyOfRange(b,98,123);drive[3]=(byte)path.charAt(0);out.writeBytes(drive);
            if(path.length()>3){
                String[] parts=path.substring(3).split("\\\\");
                for(int i=0;i<parts.length;i++)out.writeBytes(fileItem(parts[i],i==parts.length-1?b:null));
            }
            out.write(0);out.write(0);id=out.toByteArray();require(id.length<=65535);
        }else{
            id=Arrays.copyOfRange(b,78,old.info);
            if(!old.items.isEmpty()){
                int at=id.length-2-old.items.get(old.items.size()-1).length;
                byte[] leaf=old.items.get(old.items.size()-1).clone();setLeaf(leaf,b);System.arraycopy(leaf,0,id,at,leaf.length);
            }
        }
        byte[] location=moved?linkInfo(old,path):Arrays.copyOfRange(b,old.info,old.strings);
        var result=new ByteArrayOutputStream();result.write(b,0,76);result.write(id.length&255);result.write(id.length>>>8);
        result.writeBytes(id);result.writeBytes(location);result.write(b,old.strings,old.extra-old.strings);
        for(int at=old.extra;at<b.length-4;at+=dword(b,at)){
            int n=dword(b,at);if(!moved&&dword(b,at+4)==0xa0000003)result.write(b,at,n);
        }
        result.writeBytes(new byte[4]);return result.toByteArray();
    }
    private static byte[] fileItem(String name,byte[] header)throws IOException{
        boolean ascii=name.chars().allMatch(c->c<128);
        byte[] full=TextCodec.encode(name+"\0",WIDE);
        byte[] shortName=ascii?(name+"\0").getBytes(StandardCharsets.US_ASCII):full;
        int ext=(14+shortName.length+1)&~1,n=ext+46+full.length+2;
        require(n<=65535);byte[] item=new byte[n];
        put(item,0,n,2);item[2]=(byte)(ascii?0x31:0x35);item[12]=0x10;
        System.arraycopy(shortName,0,item,14,shortName.length);
        put(item,ext,n-ext,2);put(item,ext+2,9,2);put(item,ext+4,0xbeef0004L,4);put(item,ext+16,46,2);
        System.arraycopy(full,0,item,ext+46,full.length);put(item,n-2,ext,2);
        if(header!=null)setLeaf(item,header);
        return item;
    }
    private static void setLeaf(byte[] item,byte[] header){
        int flags=dword(header,24),ext=word(item,item.length-2);
        item[2]=(byte)((item[2]&~3)|((flags&0x10)!=0?1:2));
        put(item,4,Integer.toUnsignedLong(dword(header,52)),4);put(item,12,flags,2);
        put(item,8,fat(header,44),4);put(item,ext+8,fat(header,28),4);put(item,ext+12,fat(header,36),4);
    }
    private static int fat(byte[] b,int offset){
        String text=timestamp(b,offset);if(text.equals("未设置"))return 0;
        var t=Instant.parse(text).atZone(ZoneOffset.UTC);
        if(t.getYear()<1980||t.getYear()>2107)return 0;
        int date=(t.getYear()-1980)<<9|t.getMonthValue()<<5|t.getDayOfMonth();
        int time=t.getHour()<<11|t.getMinute()<<5|t.getSecond()/2;
        return date|(time<<16);
    }
    private static byte[] linkInfo(Layout old,String path){
        byte[] volume=old.volume;
        if(Character.toUpperCase(path.charAt(0))!=Character.toUpperCase(old.path.charAt(0))){
            volume=new byte[17];put(volume,0,17,4);put(volume,12,16,4);
        }
        byte[] ansi=(path+"\0").getBytes(old.ansi),wide=(path+"\0").getBytes(WIDE);
        int base=36+volume.length,suffix=base+ansi.length,wbase=suffix+1,wSuffix=wbase+wide.length;
        byte[] out=new byte[wSuffix+2];
        put(out,0,out.length,4);put(out,4,36,4);put(out,8,1,4);put(out,12,36,4);
        put(out,16,base,4);put(out,24,suffix,4);put(out,28,wbase,4);put(out,32,wSuffix,4);
        System.arraycopy(volume,0,out,36,volume.length);System.arraycopy(ansi,0,out,base,ansi.length);
        System.arraycopy(wide,0,out,wbase,wide.length);return out;
    }
}
