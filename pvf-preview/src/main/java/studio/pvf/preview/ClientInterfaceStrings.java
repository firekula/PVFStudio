package studio.pvf.preview;

import java.io.IOException;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;

/** Reads the optional DNF client FILE/115 text resource beside the mounted ImagePacks2 directory. */
final class ClientInterfaceStrings {
    private static final int LIMIT=8*1024*1024;
    private ClientInterfaceStrings(){}
    static Map<Integer,String> load(Path directory)throws IOException{
        Path client=directory.getFileName()!=null && directory.getFileName().toString().equalsIgnoreCase("ImagePacks2")
                ?directory.getParent():directory;
        if(client==null)return Map.of();
        Path loose=client.resolve("dnf.str");
        if(Files.isRegularFile(loose)&&Files.size(loose)<=LIMIT)return decode(Files.readAllBytes(loose));
        Path executable=client.resolve("DNF.exe");
        if(!Files.isRegularFile(executable))return Map.of();
        try(var file=FileChannel.open(executable,StandardOpenOption.READ)){
            var dos=read(file,0,64);
            if(dos.getShort(0)!=0x5a4d)return Map.of();
            long header=Integer.toUnsignedLong(dos.getInt(60));
            var pe=read(file,header,24);
            if(pe.getInt(0)!=0x4550)return Map.of();
            int count=Short.toUnsignedInt(pe.getShort(6)),size=Short.toUnsignedInt(pe.getShort(20));
            if(count>128||size>4096)return Map.of();
            ByteBuffer optional=read(file,header+24,size);
            int data=optional.getShort(0)==0x10b?96:optional.getShort(0)==0x20b?112:-1;
            if(data<0||size<data+24)return Map.of();
            long rva=Integer.toUnsignedLong(optional.getInt(data+16));
            int length=optional.getInt(data+20);
            if(rva==0||length<16||length>LIMIT)return Map.of();
            ByteBuffer sections=read(file,header+24+size,count*40);
            var resource=read(file,offset(sections,rva,length),length);
            int type=find(resource,0,"FILE",0);
            if(type<0)return Map.of();
            int item=find(resource,type,null,115);
            if(item<0)return Map.of();
            int entry=find(resource,item,null,-1);
            if(entry<0||entry>length-16)return Map.of();
            long textRva=Integer.toUnsignedLong(resource.getInt(entry));
            int textSize=resource.getInt(entry+4);
            if(textSize<1||textSize>LIMIT)return Map.of();
            return decode(read(file,offset(sections,textRva,textSize),textSize).array());
        }catch(IndexOutOfBoundsException|BufferUnderflowException malformed){throw new IOException("客户端文字资源目录不完整",malformed);}
    }
    private static long offset(ByteBuffer sections,long rva,int size)throws IOException{
        for(int p=0;p<sections.limit();p+=40){
            long base=Integer.toUnsignedLong(sections.getInt(p+12)),delta=rva-base;
            if(delta>=0 && delta+size<=Integer.toUnsignedLong(sections.getInt(p+16)))
                return Integer.toUnsignedLong(sections.getInt(p+20))+delta;
        }
        throw new IOException("客户端文字资源超出文件分段");
    }
    private static ByteBuffer read(FileChannel file,long at,int size)throws IOException{
        if(at<0||size<0||size>LIMIT||at+size>file.size())throw new IOException("客户端文字资源超出文件");
        ByteBuffer b=ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        while(b.hasRemaining())if(file.read(b,at+b.position())<=0)throw new IOException("客户端文字资源截断");
        b.flip();return b;
    }
    private static int find(ByteBuffer dir,int p,String name,int id)throws IOException{
        if(p<0||p>dir.limit()-16)return -1;
        int count=Short.toUnsignedInt(dir.getShort(p+12))+Short.toUnsignedInt(dir.getShort(p+14));
        if(p+16L+count*8L>dir.limit())throw new IOException("客户端文字资源目录长度无效");
        for(int i=0;i<count;i++){
            int at=p+16+i*8,key=dir.getInt(at),value=dir.getInt(at+4);
            if((id==-1)!=(value>=0))continue;
            boolean matches=id==-1 || name==null && key==id;
            if(name!=null && key<0){
                int off=key&Integer.MAX_VALUE;
                if(off<=dir.limit()-2 && Short.toUnsignedInt(dir.getShort(off))==name.length()
                        && off+2L+2*name.length()<=dir.limit()){
                    matches=true;
                    for(int n=0;n<name.length();n++)
                        matches&=Character.toUpperCase(dir.getChar(off+2+2*n))==name.charAt(n);
                }
            }
            if(matches)return value&Integer.MAX_VALUE;
        }
        return -1;
    }
    static Map<Integer,String> decode(byte[] bytes)throws IOException{
        if(bytes.length<2)return Map.of();
        if((bytes[0]&255)==(0xbd^'/') && bytes[1]==bytes[0])
            for(int i=0;i<bytes.length;i++)bytes[i]^=(byte)0xbd;
        for(String encoding:List.of("UTF-8","GBK","Big5","MS949","Shift_JIS")){
            try{
                String s=Charset.forName(encoding).newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
                Map<Integer,String> table=new HashMap<>();
                for(String line:s.split("\\r?\\n")){
                    int at=line.indexOf('>');
                    if(at<1||at>9)continue;
                    String key=line.substring(0,at).strip();
                    try{table.put(Integer.parseInt(key),line.substring(at+1));}
                    catch(NumberFormatException ignored){ /* Comment or heading. */ }
                }
                if(!table.isEmpty())return Map.copyOf(table);
            }catch(CharacterCodingException otherEncoding){/* Try another native language table. */}
        }
        return Map.of();
    }
}
