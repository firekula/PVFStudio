package studio.pvf.preview;

import java.io.IOException;
import java.util.*;

/** Reconstructs the initial states of the client controls in declaration (paint) order. */
final class InterfaceComposition {
    interface Surface {
        void image(String owner,String path,int frame,int x,int y) throws IOException;
        void animation(String owner,String path,int x,int y) throws IOException;
        void label(String name,String inline,int x,int y,List<String> params)throws IOException;
        int width(String path,int frame) throws IOException;
        int height(String path,int frame) throws IOException;
        void warning(String reason);
    }
    private InterfaceComposition(){}
    private record Origin(String name,int x,int y,String parent) {}
    private static Map<ResourceScript.Section,Origin> origins(List<ResourceScript.Section> sections){
        var result=new HashMap<ResourceScript.Section,Origin>();ResourceScript.Section active=null;
        for(var s:sections){
            if(s.tag().equals("ui controls")){
                active=s;var v=s.values();
                try{if(v.size()>=4)result.put(s,new Origin(v.get(1),n(v,2),n(v,3),""));}
                catch(IOException invalid){ /* The renderer reports the malformed coordinate. */ }
            }else if(s.tag().equals("/ui controls"))active=null;
            else if(s.tag().equals("parent")&&active!=null && !s.values().isEmpty()){
                var pos=result.get(active);
                if(pos!=null)result.put(active,new Origin(pos.name(),pos.x(),pos.y(),s.values().get(0)));
            }
        }
        return result;
    }
    static void add(String owner,String text,Surface surface){
        var sections=ResourceScript.sections(text);var origins=origins(sections);
        var named=new HashMap<String,Origin>();var ambiguous=new HashSet<String>();
        for(var o:origins.values())if(named.putIfAbsent(o.name(),o)!=null)ambiguous.add(o.name());
        for(var section:sections){
            if(!section.tag().equals("ui controls")||section.values().isEmpty())continue;
            var v=section.values();
            try{
                if(v.size()<6)throw new IOException("缺少控件位置或参数");
                int x=n(v,2),y=n(v,3),strings=n(v,4);
                var pos=origins.get(section);var visited=new HashSet<String>();
                while(pos!=null&&!pos.parent().isEmpty()){
                    String parent=pos.parent();
                    if(!visited.add(parent)||ambiguous.contains(parent)||!named.containsKey(parent))
                        throw new IOException("父控件未找到、重复或成环："+parent);
                    pos=named.get(parent);x=Math.addExact(x,pos.x());y=Math.addExact(y,pos.y());
                }
                if(strings<0||strings>v.size()-6)throw new IOException("字符串参数个数不符");
                int count=5+strings;
                var p=v.subList(count+1,v.size());
                if(p.size()!=n(v,count))throw new IOException("整数参数个数不符");
                String image=strings>0?v.get(5):"";
                switch(SceneScript.flag(v.get(0))){
                    case "image","button","editbox","highlight button","button panel" -> draw(surface,owner,image,n(p,0),x,y);
                    case "animation" -> surface.animation(owner,image,x,y);
                    case "checkbox" -> draw(surface,owner,image,n(p,n(p,4)==0?0:2),x,y);
                    case "radiobutton" -> {
                        int total=n(p,0);
                        if(total<1||p.size()!=2+6L*total)throw new IOException("单选组数量与图帧不符");
                        int checked=n(p,p.size()-1);
                        for(int i=0;i<total;i++){
                            int first=1+6*i;
                            draw(surface,owner,image,n(p,first+(i==checked?2:0)),x+n(p,first+4),y+n(p,first+5));
                        }
                    }
                    case "numberset" -> {
                        int maximum=n(p,1);
                        if(maximum<1||maximum>32)throw new IOException("数字位数越界");
                        String digits=Integer.toString(Math.max(0,n(p,4)));
                        if(digits.length()>maximum)digits=digits.substring(digits.length()-maximum);
                        if(n(p,5)!=0)digits="0".repeat(maximum-digits.length())+digits;
                        int[] frames=new int[digits.length()],widths=new int[frames.length];
                        int width=0, gap=n(p,2);
                        for(int i=0;i<frames.length;i++){
                            frames[i]=Math.addExact(n(p,0),digits.charAt(i)-'0');
                            widths[i]=surface.width(image,frames[i]);
                            width+=widths[i]+(i==0?0:gap);
                        }
                        x-=switch(n(p,3)){case 1->width/2;case 2->width;default->0;};
                        for(int i=0;i<frames.length;i++){draw(surface,owner,image,frames[i],x,y);x+=widths[i]+gap;}
                    }
                    case "vscroll","hscroll" -> {
                        boolean vertical=SceneScript.flag(v.get(0)).equals("vscroll");
                        if(strings<2)throw new IOException("缺少滚动条图集");
                        String track=v.get(6);int travel=n(p,10);
                        int offset=0;
                        if(!image.isEmpty()){
                            draw(surface,owner,image,n(p,0),x,y);
                            offset=vertical?surface.height(image,n(p,0)):surface.width(image,n(p,0));
                        }else surface.warning(v.get(1)+"：箭头采用客户端内置皮肤");
                        draw(surface,owner,track,n(p,8),x+(vertical?0:offset),y+(vertical?offset:0));
                        draw(surface,owner,track,n(p,9),x+(vertical?0:offset),y+(vertical?offset:0));
                        if(!image.isEmpty())draw(surface,owner,image,n(p,4),x+(vertical?0:offset+travel),y+(vertical?offset+travel:0));
                    }
                    case "text" -> surface.label(v.get(1),strings>0 && n(p,0)==0?v.get(5):"",x,y,p);
                    case "text button" -> {
                        draw(surface,owner,image,n(p,0),x,y);
                        if(strings>1){
                            int width=surface.width(image,n(p,0)),height=surface.height(image,n(p,0));
                            surface.label(v.get(1),v.get(6),x,y+Math.max(0,(height-16)/2),
                                    List.of("0",Integer.toString(width),"1","1","0","1","255","255","255"));
                        }
                    }
                    case "control","control group" -> { /* An invisible input / layout rectangle. */ }
                    default -> surface.warning(v.get(1)+"：暂未绘制控件 "+v.get(0));
                }
            }catch(IOException|ArithmeticException ex){surface.warning((v.size()>1?v.get(1):v.get(0))+"："+ex.getMessage());}
        }
    }
    private static void draw(Surface s,String owner,String image,int frame,int x,int y)throws IOException{
        if(frame>=0&&!image.isEmpty())s.image(owner,image,frame,x,y);
    }
    private static int n(List<String> v,int i)throws IOException{return EntityScript.integer(v,i);}
}
