package studio.pvf.preview;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntSupplier;

/** ACT1 4B7760 / 4B2FB0. One eligible hostile actor, no bystanders or server overrides. */
public final class AttackDecision {
    private AttackDecision(){}
    public record Candidate(int slot, boolean enabled, boolean inRange, float chance, int roll, boolean fallback){
        public boolean passed(){return enabled && roll>=0 && chance*100f>roll;}
    }

    public static List<Candidate> evaluate(String text,int dx,int dy,int width,int depth,IntSupplier random){
        return evaluate(text,dx,dy,width,depth,random,false);
    }

    static List<Candidate> evaluate(String text,int dx,int dy,int width,int depth,IntSupplier random,boolean left){
        return evaluate(parameters(text),
                List.of(new Target(dx,dy,width,depth)),random,left);
    }
    /** 4B67A0 calls 4B1330 for the body and each equipped attack animation. */
    static void expand(List<String> data,int slot,CombatFrame.Box box){
        int i=slot*12+4;
        if(i<4||i+7>=data.size())return;
        enlarge(data,i,box.x()+box.width());
        enlarge(data,i+2,-box.x());
        enlarge(data,i+4,-box.y());
        enlarge(data,i+6,box.y()+box.depth());
    }
    private static void enlarge(List<String> data,int index,double value){
        try{
            if(value>Integer.parseInt(data.get(index)))data.set(index,Integer.toString((int)value));
        }catch(NumberFormatException ignored){ /* evaluate rejects the malformed row */ }
    }
    // In stock MOB a trailing comment can directly follow the last integer.
    static List<String> parameters(String text){
        return GameScript.values(GameScript.fields(text.replaceAll("(?<=\\d)//"," //")),"attack kind");
    }

    public static List<String> ranges(String path,String text,GameScript.Lookup lookup){
        var data=new ArrayList<>(parameters(text));
        for(var c:CompositionChoice.forSource(path,text)){
            if(!c.tag().equals("attack motion")||c.ordinal()>=data.size()/12)continue;
            try{
                String ref=GameScript.resolve(path,c.reference(),lookup);
                if(ref==null)continue;
                var ani=ResourceScript.animation(lookup.read(ref));
                for(var frame:ani.frames())for(var box:frame.combat().attack())expand(data,c.ordinal(),box);
            }catch(java.io.IOException unavailable){ /* retain the declared extent */ }
        }
        return data;
    }
    public static List<Candidate> evaluateRanges(List<String> ranges,int dx,int dy,int width,int depth,IntSupplier random){
        return evaluate(ranges,List.of(new Target(dx,dy,width,depth)),random,false);
    }
    record Target(int dx,int dy,int width,int depth){}
    static List<Candidate> evaluate(List<String> data,List<Target> targets,IntSupplier random,boolean left){
        if(data.size()%12!=0)return List.of();
        var result=new ArrayList<Candidate>();
        try{
            for(int i=0;i<data.size();i+=12){
                float target=Float.parseFloat(data.get(i)),other=Float.parseFloat(data.get(i+1));
                if(!Float.isFinite(target)||!Float.isFinite(other))return List.of();
                boolean enabled=Integer.parseInt(data.get(i+3))!=0;
                int[] r=new int[8];
                for(int j=0;j<8;j++)r[j]=Integer.parseInt(data.get(i+4+j));
                // 4B2FB0 scans all eligible enemies before the single fallback roll.
                boolean inside=false;
                int roll=-1;
                for(var t:targets){
                    int dx=t.dx,dy=t.dy,width=t.width,depth=t.depth,forward=left?-dx:dx;
                    boolean eligible=(r[0]!=0||r[2]!=0)&&(r[4]!=0||r[6]!=0)
                        && forward+width/4>=-r[2] && forward-width/4<=r[0] && (dx< -r[1]||dx>r[3])
                        && dy+depth/4>=-r[4] && dy-depth/4<=r[6] && (dy< -r[5]||dy>r[7]);
                    if(!eligible)continue;
                    inside=true;
                    if(enabled){
                        roll=random.getAsInt();
                        if(target*100f>roll)break;
                    }
                }
                boolean fallback=enabled&&(!inside||target*100f<=roll);
                if(fallback)roll=random.getAsInt();
                result.add(new Candidate(i/12,enabled,inside,fallback?other:target,roll,fallback));
            }
        }catch(NumberFormatException malformed){return List.of();}
        return List.copyOf(result);
    }
}
