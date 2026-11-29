package studio.pvf.intellij;

import studio.pvf.preview.NpkResources;
import studio.pvf.workspace.PvfWorkspace;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.Executor;
import javax.swing.*;

/** Only the worker touches the shared PVF catalog or decodes icon pixels. */
final class CommerceLoader {
    record Goods(CommerceCatalog.Item item,ImageIcon icon){}
    record Data(Map<String,Map<String,CommerceCatalog.Option>> choices,Map<String,Goods> goods,String location){}
    private record Source(PvfWorkspace workspace,Map<String,String> overlay,Map<String,String> saved){}
    private record Request(PvfWorkspace workspace,Map<String,String> overlay,Set<String> roles,
                           Set<String> ids,String npc,String path,NpkResources images){}
    private Source source;
    private CommerceCatalog catalog;
    private Request last;
    private Data lastData;
    private volatile int generation;
    private Request requested;
    private ResourceDesignPanel<?> active;

    static boolean supports(ResourceDesignPanel<?> p){return p instanceof ShopDesignPanel || p instanceof PropertySheetPanel sheet && sheet.hasCommerceFields();}
    void clear(Executor worker){
        generation++;active=null;requested=null;
        worker.execute(()->{source=null;catalog=null;last=null;lastData=null;});
    }
    void update(PvfWorkspace workspace,String path,Map<String,String> overlay,ResourceDesignPanel<?> panel,NpkResources images,Executor worker){
        if(!supports(panel))return;
        var shop=panel instanceof ShopDesignPanel s?s:null;
        var roles=shop!=null?Set.of("items","npcs"):((PropertySheetPanel)panel).commerceFields();
        var request=new Request(workspace,Map.copyOf(overlay),roles,shop==null?Set.of():shop.ids(),
                shop==null?"":shop.merchant(),path,images);
        active=panel;requested=request;int ticket=++generation;
        worker.execute(()->{
            if(ticket!=generation)return;
            Data data;
            try{
                var saved=new HashMap<String,String>();
                var sha=MessageDigest.getInstance("SHA-256");
                for(var p:workspace.dirtyPaths())if(CommerceCatalog.relevant(p))
                    saved.put(p,workspace.contains(p)?HexFormat.of().formatHex(sha.digest(workspace.readBytes(p))):"deleted");
                var next=new Source(workspace,request.overlay(),saved);
                if(!next.equals(source)){
                    catalog=new CommerceCatalog(workspace,request.overlay());source=next;last=null;
                }
                if(!request.equals(last)){
                    lastData=load(request,catalog);last=request;
                }
                data=lastData;
            }catch(Exception unavailable){
                data=new Data(Map.of(),Map.of(),"货单数据读取失败　"+unavailable.getMessage());
                last=null;
            }
            var result=data;
            SwingUtilities.invokeLater(()->{
                if(ticket!=generation||active!=panel||requested!=request)return;
                if(shop!=null)shop.commerceData(result);else ((PropertySheetPanel)panel).commerceData(result.choices());
            });
        });
    }
    private static Data load(Request req,CommerceCatalog catalog)throws IOException{
        var groups=new HashMap<String,Map<String,CommerceCatalog.Option>>();
        for(var role:req.roles()){
            if(role.startsWith("seen:"))groups.put(role,catalog.suggestions(req.path()).getOrDefault(role,Map.of()));
            else if(role.equals("items"))groups.put(role,catalog.items());
            else if(role.equals("recipe-items") || role.equals("materials")){
                var valid=new LinkedHashMap<String,CommerceCatalog.Option>();
                for(var e:catalog.items().entrySet()){
                    int id=Integer.parseInt(e.getKey());
                    if(id>=0 && (!role.equals("recipe-items") || id>0 && id<=65535))valid.put(e.getKey(),e.getValue());
                }
                groups.put(role,valid);
            }
            else if(role.equals("npcs"))groups.put(role,catalog.npcs());
            else if(role.equals("tables"))groups.put(role,catalog.tables());
            else if(role.startsWith("text:")||role.startsWith("slot:")){
                try{groups.put(role,catalog.strings(Integer.parseInt(role.substring(5)),role.startsWith("slot:")));}
                catch(NumberFormatException invalid){ /* Original table ID outside 32-bit range. */ }
            }
        }
        var goods=new HashMap<String,Goods>();
        for(var id:req.ids()){
            try{
                var item=catalog.item(id);if(item==null)continue;
                ImageIcon icon=null;
                if(req.images()!=null && !item.image().isEmpty() && item.frame()>=0){
                    try{
                        var frame=req.images().sprite(item.image(),item.frame()).image();double scale=Math.min(1,36.0/Math.max(frame.getWidth(),frame.getHeight()));
                        icon=new ImageIcon(scale==1?frame:frame.getScaledInstance(Math.max(1,(int)(frame.getWidth()*scale)),Math.max(1,(int)(frame.getHeight()*scale)),java.awt.Image.SCALE_FAST));
                    }catch(IOException invalid){ /* Metadata remains available when a particular sprite is missing. */ }
                }
                goods.put(id,new Goods(item,icon));
            }catch(IOException|IllegalArgumentException invalid){ /* Retain the native ID for unresolved products. */ }
        }
        String location="";
        if(req.roles().contains("npcs")){
            var sellers=new LinkedHashSet<String>();if(!req.npc().isBlank())sellers.add(req.npc());sellers.addAll(catalog.sellers(req.path()));
            var lines=new ArrayList<String>();
            for(var seller:sellers){
                var npc=catalog.npcs().get(seller);String places=catalog.locations(seller);
                lines.add((npc==null?"未登记/"+seller:npc.toString())+"　"+(places.isBlank()?"未登记地图放置位置":places));
            }
            location="出售地点　"+(lines.isEmpty()?"未登记销售 NPC":String.join("\n",lines));
        }
        return new Data(Map.copyOf(groups),Map.copyOf(goods),location);
    }
}
