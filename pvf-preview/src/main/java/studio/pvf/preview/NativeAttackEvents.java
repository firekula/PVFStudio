package studio.pvf.preview;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Offline ACT1 callback traces. Bind only to a matching registry entry, slot and resource. */
final class NativeAttackEvents {
    record Event(int frame,String type,int id,int x,int y,int z,int face,String resource,String site,int parameter,boolean targeted,String callback){
        Event bind(List<String> data)throws IOException{
            if(parameter<0)return this;
            int value=parameter<data.size()?GameScript.integer(data.get(parameter),-1):-1;
            if(value<=0)throw new IOException("无效对象编号 [int data] #"+parameter);
            return new Event(frame,type,value,x,y,z,face,resource,site,parameter,targeted,callback);
        }
    }
    private record Key(int owner,String path,int slot,String motion){}
    private static final Map<Key,List<Event>> EVENTS=read();
    private static String normalize(String s){return s.replace((char)92,'/').toLowerCase(Locale.ROOT);}
    static List<Event> select(int owner,String path,int slot,String motion){
        return EVENTS.getOrDefault(new Key(owner,normalize(path),slot,normalize(motion)),List.of());
    }
    private static Map<Key,List<Event>> read(){
        var table=new HashMap<Key,List<Event>>();
        try(var stream=NativeAttackEvents.class.getResourceAsStream("act1-attack-events.tsv")){
            if(stream==null)return Map.of();
            var reader=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8));
            for(String row;(row=reader.readLine())!=null;){
                if(row.isBlank())continue;
                var r=row.split("\t",-1);
                var key=new Key(Integer.parseInt(r[1]),normalize(r[2]),Integer.parseInt(r[3]),normalize(r[4]));
                var event=new Event(Integer.parseInt(r[5]),r[6],Integer.parseInt(r[7]),Integer.parseInt(r[8]),
                        Integer.parseInt(r[9]),Integer.parseInt(r[10]),Integer.parseInt(r[11]),r[12],r[13],Integer.parseInt(r[14]),r[15].equals("1"),r.length>16?r[16]:"");
                table.computeIfAbsent(key,k->new ArrayList<>()).add(event);
            }
        }catch(IOException e){throw new UncheckedIOException(e);}
        table.replaceAll((k,v)->List.copyOf(v));
        return Map.copyOf(table);
    }
}
