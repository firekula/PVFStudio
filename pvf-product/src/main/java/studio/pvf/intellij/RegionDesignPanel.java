package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Section;
import studio.pvf.sceneedit.SourceDocument.Token;
import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Town areas, world-map access conditions and minimap projections use distinct native grammars. */
final class RegionDesignPanel extends CatalogFieldsPanel<RegionDesignPanel.Region> {
    record Field(String group,String label,Token token,String value) {}
    record Shape(String caption,String plane,List<Field> coordinates) {}
    record Region(SourceDocument source, List<Field> fields, List<Shape> shapes, boolean binary) {
        ScriptEdit move(Shape shape,int dx,int dy) throws IOException {
            var changes=new ArrayList<ScriptEdit>();
            var coordinates=shape.coordinates();
            for(int i=0;i<coordinates.size();i++) {
                var f=coordinates.get(i);
                long value=(long)NativeField.integer(f.value())+(i%2==0 ? dx : dy);
                if(value<Integer.MIN_VALUE || value>Integer.MAX_VALUE)throw new IOException("坐标超出范围");
                changes.add(source.replace("移动坐标",f.token().range(),Long.toString(value)));
            }
            return ScriptEdit.combine("移动"+shape.caption(),changes);
        }
        ScriptEdit edit(Field field,String value) throws IOException {
            if(field.token().range().start()==field.token().range().end())
                return RegionPurposeFields.initialize(source,field,value,binary);
            if(field.label().equals(RegionPurposeFields.STRINGS)||field.label().equals(RegionPurposeFields.INTS))
                return RegionPurposeFields.resize(source,field,value);
            if(field.group().startsWith("区域 ") && field.label().equals("区域类型") && field.token().kind()==SourceDocument.Kind.STRING)
                return RegionPurposeFields.areaType(source,field,value,binary);
            if(field.label().equals("城镇名") && field.token().raw().startsWith("<") && !value.matches("<[0-9]+::[^<>\\s]+>"))
                throw new IOException("请输入 <表号::文字键> 格式的城镇名引用");
            if(field.group().equals("地区图像")){
                if(field.label().endsWith("路径")&&!value.isEmpty()){
                    if(!value.toLowerCase(Locale.ROOT).endsWith(".img"))throw new IOException("地区图像需要 IMG 路径");
                    studio.pvf.core.PvfArchive.normalizePath(value);
                }
                if(field.label().endsWith("帧号")&&NativeField.integer(value)<0)throw new IOException("帧号必须为非负整数");
            }
            String raw = NativeField.scalarLiteral(field.token(),value,binary);
            for (var shape : shapes) {
                var xy = shape.coordinates();
                if (xy.size() != 4 || !xy.contains(field)) continue;
                int[] v = new int[4];
                for (int i=0;i<v.length;i++) v[i] = NativeField.integer(xy.get(i)==field ? value : xy.get(i).value());
                if (v[0]>v[2] || v[1]>v[3]) throw new IOException("矩形终点必须位于起点右下方");
            }
            return source.replace("修改" + field.group() + " " + field.label(),field.token().range(),raw);
        }
    }
    private static final List<String> RECT = List.of("左","上","右","下"), POINT = List.of("X","Y");
    private final String kind;
    private final boolean binary;
    private String sourcePath="";
    private java.util.function.Consumer<String> townSelection=p -> {};
    void onTownSelection(java.util.function.Consumer<String> listener){townSelection=listener;}
    private JSplitPane spatialView;
    private final JTable table;
    final WdmReferenceCells wdmCells;
    private final JComboBox<String> plane = new JComboBox<>();
    static Rectangle fitRoom(int iw,int ih,int x,int y,int width,int height){
        double scale=Math.min((double)width/iw,(double)height/ih);
        int w=Math.max(1,(int)Math.round(iw*scale)),h=Math.max(1,(int)Math.round(ih*scale));
        return new Rectangle(x+(width-w)/2,y+(height-h)/2,w,h);
    }

    private record Hit(Shape shape,Rectangle bounds,double scale) {}
    private final List<Hit> hits=new ArrayList<>();
    private final java.util.Map<String,java.awt.image.BufferedImage> roomImages=new java.util.HashMap<>();
    private final java.util.Map<String,String> roomPaths=new java.util.HashMap<>();
    void resetRoomImages(){roomImages.clear();canvas.repaint();}
    void installRoomImage(String path,java.awt.image.BufferedImage image){roomImages.put(path,image);canvas.repaint();}
    int roomImageCount(){return roomImages.size();}
    private final JComponent canvas = new JPanel() {
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            hits.clear();
            if (model == null) return;
            var visible = model.shapes().stream().filter(s->s.plane().equals(plane.getSelectedItem())).toList();
            if (visible.isEmpty()) return;
            double minX=Double.MAX_VALUE,minY=Double.MAX_VALUE,maxX=-Double.MAX_VALUE,maxY=-Double.MAX_VALUE;
            for (var s : visible) {
                var v=s.coordinates();
                minX=Math.min(minX,coordinate(v.get(0))); minY=Math.min(minY,coordinate(v.get(1)));
                maxX=Math.max(maxX,coordinate(v.get(v.size()-2))); maxY=Math.max(maxY,coordinate(v.getLast()));
            }
            double scale=Math.min((getWidth()-70)/Math.max(48,maxX-minX),(getHeight()-40)/Math.max(35,maxY-minY));
            if (scale<=0) return;
            int row = table.getSelectedRow();
            Field selected = row < 0 || row >= model.fields().size() ? null : model.fields().get(row);
            for (var s : visible) {
                var xy=s.coordinates();
                int x=20+(int)Math.round((coordinate(xy.get(0))-minX)*scale);
                int y=20+(int)Math.round((coordinate(xy.get(1))-minY)*scale);
                Rectangle bounds = new Rectangle(x-5,y-5,12,12);
                g.setColor(selected != null && xy.contains(selected) ? new Color(222,153,70) : getForeground());
                if (xy.size()==4) {
                    int right=20+(int)Math.round((coordinate(xy.get(2))-minX)*scale);
                    int bottom=20+(int)Math.round((coordinate(xy.get(3))-minY)*scale);
                    var room=roomImages.get(roomPaths.get(s.caption()));
                    if(room!=null){
                        Color border=g.getColor();
                        var fit=fitRoom(room.getWidth(),room.getHeight(),x,y,Math.max(1,right-x),Math.max(1,bottom-y));
                        g.setColor(new Color(12,20,30));
                        g.fillRect(x,y,right-x,bottom-y);
                        g.drawImage(room,fit.x,fit.y,fit.width,fit.height,null);
                        g.setColor(new Color(0,0,0,160));
                        int labelWidth=Math.min(Math.max(0,right-x),g.getFontMetrics().stringWidth(s.caption())+7);
                        g.fillRect(x,y,labelWidth,Math.min(15,Math.max(0,bottom-y)));
                        g.setColor(border);
                    }
                    g.drawRect(x,y,Math.max(1,right-x),Math.max(1,bottom-y));
                    bounds.add(right+3,bottom+3);
                } else g.fillOval(x-3,y-3,7,7);
                hits.add(new Hit(s,bounds,scale));
                g.drawString(s.caption(),x+4,y+12);
            }
        }
    };
    private static double coordinate(Field field) {return Integer.parseInt(field.value());}
    RegionDesignPanel(String kind,Apply apply,boolean binary) {
        super(kind,apply);
        this.kind=kind; this.binary=binary;
        table=grid("resource-values",new String[]{"记录","字段","值"},()->model.fields().size(),
                (r,c)->{var f=model.fields().get(r);return c==0?f.group():c==1?f.label():f.value();},
                (r,c)->c==2 && !model.fields().get(r).label().equals("默认控件类型") ? value->editValue(model.fields().get(r),value) : null);
        wdmCells=kind.equals("worldmap") ? new WdmReferenceCells(table,row->WdmReferenceFields.kind(model.fields().get(row).label())) : null;
        var toolbar=new JPanel(new BorderLayout());
        toolbar.add(new JLabel(designTitle()),BorderLayout.WEST);toolbar.add(plane,BorderLayout.EAST);
        add(toolbar,BorderLayout.NORTH);
        plane.addActionListener(e->canvas.repaint());
        table.getSelectionModel().addListSelectionListener(e->{
            if (e.getValueIsAdjusting() || model==null) return;
            int r=table.getSelectedRow();
            if(r>=0 && r<model.fields().size()) {
                Field selected=model.fields().get(r);
                if(kind.equals("town"))model.fields().stream().filter(f->f.group().equals(selected.group()) && f.label().equals("地图路径")).findFirst()
                        .ifPresent(f->townSelection.accept(f.token().value()));
                model.shapes().stream().filter(shape->shape.coordinates().contains(selected)).findFirst()
                        .ifPresent(shape->plane.setSelectedItem(shape.plane()));
            }
            canvas.repaint();
        });
        canvas.setPreferredSize(new Dimension(320,180));
        canvas.setToolTipText("点选区域或标记可定位字段，拖动可修改坐标");
        canvas.addMouseListener(new java.awt.event.MouseAdapter(){
            private Hit hit;
            private Region before;
            private long version;
            private Point start;
            @Override public void mousePressed(java.awt.event.MouseEvent e) {
                hit=null;
                if(!SwingUtilities.isLeftMouseButton(e) || !finishEditing())return;
                for(int i=hits.size()-1;i>=0;i--)if(hits.get(i).bounds().contains(e.getPoint())) {
                    hit=hits.get(i); before=model;version=documentStamp();start=e.getPoint();
                    int row=model.fields().indexOf(hit.shape().coordinates().getFirst());
                    table.setRowSelectionInterval(row,row);table.scrollRectToVisible(table.getCellRect(row,2,true));break;
                }
            }
            @Override public void mouseReleased(java.awt.event.MouseEvent e) {
                if(hit==null)return;
                try {
                    int dx=(int)Math.round((e.getX()-start.x)/hit.scale());
                    int dy=(int)Math.round((e.getY()-start.y)/hit.scale());
                    if(dx!=0 || dy!=0)submitGesture(before,version,before.move(hit.shape(),dx,dy));
                }catch(IOException failure){message.setText(failure.getMessage());}
                finally{hit=null;}
            }
        });
        var split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,canvas,new JScrollPane(table));
        split.setResizeWeight(.4);add(split);spatialView=split;
    }
    RegionDesignPanel(String kind,Apply apply,boolean binary,String path) {
        this(kind,apply,binary);
        sourcePath=path;
    }
    private studio.pvf.sceneedit.ScriptEdit editValue(Field field,String value)throws IOException {
        return kind.equals("worldmap") && WdmReferenceFields.kind(field.label())!=null
                ?WdmReferenceFields.edit(model.source(),field.token(),value):model.edit(field,value);
    }
    @Override String designTitle() { return switch(kind) {
        case "town"->"城镇区域";case "worldmap"->"世界选图";case "region-minimap"->"地区底图与城镇投影";case "ui"->"界面控件布局";case "ui-position"->"界面定位";
        case "skill-layout"->"技能图标布局";case "stage-map"->"关卡选图";default->"城镇小地图";}; }
    @Override protected void modelChanged() {
        if(spatialView!=null && model!=null && (kind.equals("town")||kind.equals("ui"))){
            boolean show=!model.shapes().isEmpty();plane.setVisible(show);
            if(show && spatialView.getTopComponent()==null){spatialView.setTopComponent(canvas);spatialView.setDividerLocation(.4);}
            else if(!show && spatialView.getTopComponent()!=null)spatialView.setTopComponent(null);
        }
        roomPaths.clear();
        if(kind.equals("town") && model!=null){
            for(var field:model.fields())if(field.label().equals("地图路径")){
                String path=field.token().value().replace('\\','/').toLowerCase(Locale.ROOT);
                roomPaths.put(field.group(),path.startsWith("map/")?path:"map/"+path);
            }
        }
        Object last=plane.getSelectedItem();
        plane.removeAllItems();
        if(model!=null) model.shapes().stream().map(Shape::plane).distinct().forEach(plane::addItem);
        for(int i=0;i<plane.getItemCount();i++) if(plane.getItemAt(i).equals(last)) plane.setSelectedIndex(i);
        canvas.repaint();
    }
    @Override protected String statusText() {return model.shapes().size()+" 个区域或标记";}
    static String kind(String path) {
        String p=path.toLowerCase(Locale.ROOT);
        if (p.endsWith(".twn")) return "town";
        if (p.endsWith(".wdm")) return "worldmap";
        if (p.startsWith("region/minimap/")&&p.endsWith(".mm"))return "region-minimap";
        if (p.endsWith(".ui")) return "ui";
        if (p.startsWith("ui/") && p.endsWith(".pos")) return "ui-position";
        if (p.startsWith("clientonly/skilltree/") && p.endsWith(".co")) return "skill-layout";
        if (p.endsWith(".stm")) return "stage-map";
        return p.equals("etc/minimap.mm") ? "minimap" : "";
    }
    @Override Region parse(String text)throws IOException {
        return parseRegion(kind,text,binary,sourcePath);
    }
    static Region parseRegion(String kind,String text,boolean binary)throws IOException {
        return parseRegion(kind,text,binary,"");
    }
    static Region parseRegion(String kind,String text,boolean binary,String path)throws IOException {
        var source=SourceDocument.parse(text);
        if(!source.diagnostics().isEmpty())throw new IOException(source.diagnostics().getFirst().message());
        var builder=new Builder(binary);
        switch(kind) {
            case "worldmap" -> builder.world(source.sections());
            case "town" -> {builder.town(source.sections());RegionPurposeFields.town(builder,source.sections());}
            case "minimap" -> builder.minimap(source.sections());
            case "region-minimap" -> {builder.regionImages(source.sections());builder.minimap(source.sections());}
            case "ui" -> {
                builder.controls(source.sections());RegionPurposeFields.window(builder,source.sections());
                if(builder.fields.isEmpty())RegionPurposeFields.empty(builder,source,path);
            }
            case "ui-position", "skill-layout", "stage-map" -> builder.layout(kind,source.sections());
            default -> throw new IOException("未识别的区域用途");
        }
        if(builder.fields.isEmpty()) throw new IOException("没有识别到此版的区域记录");
        return new Region(source,List.copyOf(builder.fields),List.copyOf(builder.shapes),binary);
    }
    static final class Builder {
        final boolean binary;
        final List<Field> fields=new ArrayList<>();
        final List<Shape> shapes=new ArrayList<>();
        Builder(boolean binary){this.binary=binary;}
        void controls(List<Section> sections)throws IOException {
            for(var s:sections) {
                var v=s.values();
                if(!s.tag().equals("ui controls") || v.size()<4 || v.get(0).kind()!=SourceDocument.Kind.STRING
                        || v.get(1).kind()!=SourceDocument.Kind.STRING)continue;
                String name=NativeField.display(v.get(1),binary);
                add(name,"控件类型",v.get(0));add(name,"控件名",v.get(1));
                // The 86 crane-game text control uses an inline string and a counted integer list, without coordinates.
                if(v.get(0).value().equalsIgnoreCase("[text]") && v.get(2).kind()==SourceDocument.Kind.STRING
                        && integer(v.get(3)) && NativeField.integer(v.get(3).raw())==v.size()-4) {
                    add(name,"文字参数",v.get(2));add(name,RegionPurposeFields.INTS,v.get(3));
                    for(int i=4;i<v.size();i++)add(name,RegionPurposeFields.textParameter(i-4),v.get(i));
                    continue;
                }
                shape(name,"界面坐标",v.subList(2,4),POINT);
                for(int i=4;i<v.size();i++)add(name,RegionPurposeFields.controlParameter(v,i),v.get(i));
            }
        }
        void layout(String kind,List<Section> sections)throws IOException {
            String group="主区域",plane="布局";
            for(var s:sections){
                var v=s.values();
                switch(s.tag()) {
                    case "character job" -> {if(!v.isEmpty())plane=v.getFirst().value();}
                    case "main" -> {group="主区域";plane="主区域";}
                    case "uidata" -> {group="控件";plane="控件坐标";}
                    case "district","area","index" -> {
                        if(v.size()==1 && integer(v.getFirst())) {
                            group=s.tag()+" "+v.getFirst().value();
                            add(group,kind.equals("skill-layout")?"技能 ID":"编号",v.getFirst());
                        }
                    }
                    case "stage" -> {
                        if(!kind.equals("stage-map") || v.size()%4!=0)continue;
                        for(int i=0;i<v.size();i+=4) {
                            if(!v.subList(i,i+4).stream().allMatch(CatalogFieldsPanel::integer))continue;
                            String title=group+" · "+v.get(i).value();
                            add(title,"关卡 ID",v.get(i));shape(title,"关卡",v.subList(i+1,i+3),POINT);add(title,"槽位类型",v.get(i+3));
                        }
                    }
                    case "pos","icon pos" -> shape(group,plane,v,POINT);
                    case "tiletype" -> values(group,v,List.of("布局类型"),false);
                    case "unitnumber" -> values(group,v,List.of("横向单元","纵向单元"),false);
                    case "next skill" -> values(group,v,List.of("后继技能"),true);
                    case "map image","append image" -> values(group,v,List.of("IMG 路径","帧号"),false);
                    case "slot image" -> values(group,v,List.of("插槽图集"),false);
                    case "slot type" -> values(group,v,List.of("槽位值"),true);
                }
            }
        }
        Field add(String group,String title,Token tok)throws IOException {
            var field=new Field(group,title,tok,NativeField.scalarValue(tok,binary));
            fields.add(field);return field;
        }
        void shape(String group,String plane,List<Token> tokens,List<String> labels)throws IOException {
            if(tokens.size()!=labels.size() || !tokens.stream().allMatch(CatalogFieldsPanel::integer))return;
            var xy=new ArrayList<Field>();
            for(int i=0;i<tokens.size();i++)xy.add(add(group,labels.get(i),tokens.get(i)));
            shapes.add(new Shape(group,plane,List.copyOf(xy)));
        }
        void values(String group,List<Token> tokens,List<String> labels,boolean repeat)throws IOException {
            if(tokens.size()%labels.size()!=0 || !repeat && tokens.size()!=labels.size())return;
            for(int i=0;i<tokens.size();i++) {
                Token tok=tokens.get(i);
                if(tok.kind()==SourceDocument.Kind.STRING || integer(tok))
                    add(repeat ? group+" "+(i/labels.size()+1):group,labels.get(i%labels.size()),tok);
            }
        }
        void world(List<Section> sections)throws IOException {
            for(var slot:WdmReferenceFields.scan(sections))add(slot.group(),slot.label(),slot.token());
            for(var s:sections)switch(s.tag()){
                case "dungeon","in progress","hell quest"->{ /* Handled below, across native section boundaries. */ }
                case "map image"->values("底图",s.values(),List.of("IMG 路径","帧号"),false);
                case "minimap points"->{
                    for(int i=0;i+1<s.values().size();i+=2)
                        shape("标记 "+(i/2+1),"选图位置",s.values().subList(i,i+2),POINT);
                }
                case "hell dungeon"->values("深渊条件",s.values(),List.of(s.heading().value()),true);
                case "item condition"->values("物品条件",s.values(),List.of("物品 ID","数量"),true);
            }
        }
        void town(List<Section> sections)throws IOException {
            for(var s:sections) {
                var values=s.values();
                switch(s.tag()) {
                    case "entering title"->values("区域标题",values,List.of("动画路径"),false);
                    case "cutscene image"->values("过场",values,List.of("IMG 路径","帧号"),false);
                    case "dungeon what must be cleared"->values("进入条件",values,List.of("通关地下城"),false);
                    case "area"->{
                        if(values.size()<2 || !integer(values.getFirst()) || values.get(1).kind()!=SourceDocument.Kind.STRING)continue;
                        String group="区域 "+values.getFirst().value();
                        add(group,"区域 ID",values.get(0));add(group,"地图路径",values.get(1));
                        boolean rect=false;
                        for(int i=2;i<values.size();i++) {
                            var token=values.get(i);
                            String marker=token.value().toLowerCase(Locale.ROOT);
                            if(marker.equals("[minimap rect]"))rect=true;
                            else if(marker.equals("[/minimap rect]"))rect=false;
                            else if(rect && i+3<values.size() && values.subList(i,i+4).stream().allMatch(CatalogFieldsPanel::integer)){
                                shape(group,"区域矩形",values.subList(i,i+4),RECT);i+=3;
                            } else if(!rect && marker.equals("[gate]") && i+2<values.size()) {
                                shape(group,"城门位置",values.subList(i+1,i+3),POINT);i+=2;
                            } else if(!rect && marker.equals("[dungeon gate]") && i+1<values.size() && integer(values.get(i+1)))
                                add(group,"地下城入口",values.get(++i));
                        }
                    }
                }
            }
        }
        void regionImages(List<Section> sections)throws IOException {
            boolean inside=false;
            for(var s:sections){
                if(s.tag().equals("image")){if(inside)throw new IOException("地区图像块不能嵌套");inside=true;continue;}
                if(s.tag().equals("/image")){if(!inside)throw new IOException("地区图像块缺少开头");inside=false;continue;}
                if(!inside||!(s.tag().equals("map")||s.tag().equals("background")))continue;
                var v=s.values();
                if(v.size()!=2||v.get(0).kind()!=SourceDocument.Kind.STRING||!integer(v.get(1)))continue;
                String name=s.tag().equals("map")?"地图":"背景";
                add("地区图像",name+"路径",v.get(0));add("地区图像",name+"帧号",v.get(1));
            }
            if(inside)throw new IOException("地区图像块缺少结束标签");
        }
        void minimap(List<Section> sections)throws IOException {
            String town="",area="",world="";
            for(var s:sections) {
                var v=s.values();
                switch(s.tag()) {
                    case "town"->{town="城镇";area="";world="";}
                    case "area"->{if(!town.isEmpty())area="区域";}
                    case "world"->{world="世界";town="";area="";}
                    case "/town"->{town="";area="";}
                    case "/area"->area="";
                    case "/world"->world="";
                    case "index"->{
                        if(v.size()!=1 || !integer(v.getFirst()))continue;
                        if(area.equals("区域")){area="区域 "+v.getFirst().value();add(town+" "+area,"区域 ID",v.getFirst());}
                        else if(town.equals("城镇")){town="城镇 "+v.getFirst().value();add(town,"城镇 ID",v.getFirst());}
                        else if(world.equals("世界")){world="世界 "+v.getFirst().value();add(world,"世界 ID",v.getFirst());}
                    }
                    case "real rect","project rect"->{
                        if(!area.isEmpty())shape(town+" "+area,town+(s.tag().equals("real rect")?" 实景":" 投影"),v,RECT);
                    }
                    case "type"->{if(!area.isEmpty())values(town+" "+area,v,List.of("区域类型"),false);}
                    case "npc"->{
                        if(!area.isEmpty() && v.size()==3 && v.stream().allMatch(CatalogFieldsPanel::integer)){
                            String group=town+" "+area+" NPC "+v.getFirst().value();
                            add(group,"NPC ID",v.getFirst());shape(group,town+" 实景",v.subList(1,3),POINT);
                        }
                    }
                    case "point"->{if(!world.isEmpty())shape(world,"世界标记",v,POINT);}
                }
            }
        }
    }
}
