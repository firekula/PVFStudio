package studio.pvf.intellij;

import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import studio.pvf.sceneedit.ScriptEdit;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;

/** Uses the native order of each independent rule, including fields after a section terminator. */
final class RemainingCatalog extends CatalogFieldsPanel<RemainingCatalog.Book> {
    record Page(String key,String title,List<String> columns,List<Token> tokens) {
        int width(){return columns.size();}
        int rows(){return tokens.size()/width();}
        Token token(int r,int c){return tokens.get(r*width()+c);}
        @Override public String toString(){return title;}
    }
    record Book(SourceDocument source,List<Page> pages,NativeSectionsPanel.Outline words,String purpose) {
        boolean writable(Page page,int row,int col) {
            String raw=page.token(row,col).value();
            return !(purpose.equals("catalog-quest-remap") && raw.equals("->"))
                    && !(purpose.equals("catalog-raid-switch") && raw.equals("<-"));
        }
        ScriptEdit edit(Page page,int row,int col,String value)throws IOException {
            if(!writable(page,row,col))throw new IOException("这是原生结构分隔符");
            if(purpose.equals("catalog-raid-switch") && page.key.isEmpty() && page.width()==3 && col==2
                    && !value.equals("True") && !value.equals("False"))throw new IOException("调试开关使用 True 或 False");
            return words.edit(page.token(row,col),value);
        }
    }
    private final String path;
    private final RemainingCatalogProfiles.Profile profile;
    private final boolean binary;
    private final JComboBox<Page> selector=new JComboBox<>();
    private final JComboBox<String> newType = new JComboBox<>(new String[]{"整数","浮点数","字符串","区段名"});
    private final JTable table;
    private final JComponent diagram;
    private boolean installing;
    private int choice;

    static String kind(String path) {
        var profile=RemainingCatalogProfiles.forPath(path);
        return profile==null?"":profile.id();
    }
    static RemainingCatalog create(String path,Apply apply,boolean binary) {
        return new RemainingCatalog(path,apply,binary);
    }
    private RemainingCatalog(String path,Apply apply,boolean binary) {
        super(kind(path),apply);
        this.path=path;this.profile=RemainingCatalogProfiles.forPath(path);this.binary=binary;
        selector.setName("catalog-rule-record");
        var heading=new JPanel(new BorderLayout(8,0));
        heading.add(new JLabel(profile.selector()),BorderLayout.LINE_START);heading.add(selector);
        newType.setToolTipText("此版本中没有现成记录。选择首个原生字段的类型");
        newType.setName("catalog-empty-field-type");
        heading.add(newType,BorderLayout.LINE_END);
        add(heading,BorderLayout.NORTH);
        table=grid("resource-values",this::columns,this::rows,this::cell,this::binding);
        table.setRowHeight(24);table.setCellSelectionEnabled(true);
        var scroll=new JScrollPane(table);add(scroll);
        selector.addActionListener(e->{
            if(installing)return;
            int next=selector.getSelectedIndex();
            if(!finishEditing()){installing=true;selector.setSelectedIndex(choice);installing=false;return;}
            choice=next;refreshPage();
        });
        diagram=switch(profile.id()) {
            case "catalog-experience","catalog-price","catalog-world-pattern","catalog-marble-board" -> new Plot();
            default -> null;
        };
        if(diagram!=null) {
            var split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,scroll,diagram);
            split.setResizeWeight(.68);add(split);
            table.getSelectionModel().addListSelectionListener(e->diagram.repaint());
        }
    }
    private Page page(){return model==null||choice<0||choice>=model.pages.size()?null:model.pages.get(choice);}
    private boolean canStart() {return model!=null;}
    private int rows(){return page()==null?(canStart()?1:0):page().rows();}
    private List<String> columns() {
        var cols=new ArrayList<String>();cols.add(profile.rowLabel());
        if(page()!=null)cols.addAll(page().columns);
        else cols.add(switch(profile.id()){case "catalog-monster-stats"->"新行等级";case "catalog-constants"->"新整数常量名";default->"新字段的值";});
        return cols;
    }
    private String cell(int row,int col) {
        var p=page();
        if(col==0)return p==null?"新增":Integer.toString(row+1);
        if(p==null)return "";
        try{return model.words.value(p.token(row,col-1));}
        catch(IOException invalid){return p.token(row,col-1).raw();}
    }
    private Change binding(int row,int col) {
        if(col==0)return null;
        var p=page();
        if(p==null)return canStart()&&row==0&&col==1?value->start(model,value):null;
        return model.writable(p,row,col-1)?value->model.edit(p,row,col-1,value):null;
    }
    private ScriptEdit start(Book book,String value)throws IOException {
        String line;
        if(profile.id().equals("catalog-monster-stats")) {
            int level=NativeField.integer(value);
            if(level<1)throw new IOException("等级须为正整数");
            line=level+" 0".repeat(23);
        } else if(profile.id().equals("catalog-constants")){
            if(value.isBlank()||value.indexOf('`')>=0||value.indexOf('\\')>=0||value.chars().anyMatch(Character::isISOControl))
                throw new IOException("请输入单行常量名");
            line="[int]\n`"+value+"` 0\n[/int]";
        } else {
            if(profile.id().equals("catalog-event-room") && book.source.sections().stream().anyMatch(s->s.tag().equals("seria blessing")))
                line=NativeField.integer(value)+" 0 0 0 0 0";
            else line=switch(newType.getSelectedIndex()){
                case 0 -> Integer.toString(NativeField.integer(value));
                case 1 -> {
                    try {float number=Float.parseFloat(value);if(!Float.isFinite(number))throw new NumberFormatException();
                        yield Float.toString(number)+(binary?"f":"");}
                    catch(NumberFormatException bad){throw new IOException("请输入有限浮点数");}
                }
                case 2 -> studio.pvf.workspace.BinaryScriptCodec.quote(value);
                default -> {
                    if(value.isBlank() || value.chars().anyMatch(c->c=='['||c==']'||c=='`'||Character.isISOControl(c)))
                        throw new IOException("请输入原生区段名");
                    yield "["+value+"]\n[/"+value+"]";
                }
            };
        }
        String original=book.source.text();
        String newline=book.source.newline();
        int pos=book.source.sections().stream().filter(s->s.tag().startsWith("/")).mapToInt(s->s.heading().range().start())
                .findFirst().orElse(original.length());
        String prefix=pos==0 || original.charAt(pos-1)=='\n'||original.charAt(pos-1)=='\r'?"":newline;
        return book.source.replace("添加"+profile.rowLabel(),new SourceDocument.Range(pos,pos),
                prefix+line.replace("\n",newline)+newline);
    }
    private void refreshPage(){
        ((AbstractTableModel)table.getModel()).fireTableStructureChanged();
        table.setAutoResizeMode(table.getColumnCount()>5?JTable.AUTO_RESIZE_OFF:JTable.AUTO_RESIZE_ALL_COLUMNS);
        for(int c=0;c<table.getColumnCount();c++)table.getColumnModel().getColumn(c).setPreferredWidth(c==0?72:130);
        if(diagram!=null)diagram.repaint();
    }
    @Override protected void modelChanged(){
        installing=true;
        try {
            int old=choice;
            var pages=model==null?new Page[0]:model.pages.toArray(Page[]::new);
            selector.setModel(new DefaultComboBoxModel<>(pages));
            choice=pages.length==0?-1:Math.clamp(old,0,pages.length-1);
            if(choice>=0)selector.setSelectedIndex(choice);
            if(model!=null && pages.length==0) {
                String empty=model.source.sections().stream().filter(s->!s.tag().startsWith("/"))
                        .map(s->s.heading().raw()).findFirst().orElse("文件正文");
                selector.addItem(new Page("",empty+"（空）",List.of(),List.of()));
            }
            newType.setVisible(model!=null && pages.length==0
                    && !profile.id().equals("catalog-monster-stats") && !profile.id().equals("catalog-constants")
                    && model.source.sections().stream().noneMatch(s->s.tag().equals("seria blessing")));
            if(model!=null && pages.length==0)
                selector.setToolTipText(model.source.sections().stream().map(s->s.heading().raw()).toList().toString());
        }finally{installing=false;}
        refreshPage();
    }
    @Override protected String statusText(){
        if(model.pages.isEmpty())return "此版本没有数据行。在“新增”行输入首个字段。";
        return model.pages.size()+" 个记录组 · "+model.pages.stream().mapToInt(p->p.tokens.size()).sum()+" 个原生字段";
    }
    @Override String designTitle(){return profile.title();}
    @Override Book parse(String text)throws IOException{return read(path,text,binary);}
    static Book read(String path,String text,boolean binary)throws IOException {
        var profile=RemainingCatalogProfiles.forPath(path);
        if(profile==null)throw new IOException("未识别的用途 "+path);
        var source=SourceDocument.parse(text);
        if(!source.diagnostics().isEmpty())throw new IOException(source.diagnostics().getFirst().message());
        var pages=new ArrayList<Page>();
        int first=source.sections().isEmpty()?text.length():source.sections().getFirst().heading().range().start();
        List<Token> preamble=source.tokens().stream().takeWhile(t->t.range().start()<first).toList();
        if(!preamble.isEmpty())add(pages,profile,path,"",1,preamble);
        for(var s:source.sections())if(!s.values().isEmpty())add(pages,profile,path,s.tag(),s.occurrence()+1,s.values());
        return new Book(source,List.copyOf(pages),new NativeSectionsPanel.Outline(source,List.of(),binary),profile.id());
    }
    private static void add(List<Page> pages,RemainingCatalogProfiles.Profile profile,String path,String tag,int occurrence,List<Token> values) {
        String title=tag.isEmpty()?profile.title():tag+" · "+occurrence;
        if(tag.equals("revision table") && values.getFirst().kind()==SourceDocument.Kind.STRING
                && (values.size()-1)%14==0 && values.size()>1) {
            pages.add(new Page(tag,title+" · 类型",List.of("修正对象"),values.subList(0,1)));
            pages.add(new Page(tag,title+" · 数值",RemainingCatalogSchema.numbered("参数 1","参数",14),values.subList(1,values.size())));
            return;
        }
        if(tag.equals("board") && path.endsWith("/bingoevent.evt") && counted(values,26)) {
            pages.add(new Page(tag,title+" · 棋盘总数",List.of("棋盘数"),values.subList(0,1)));
            pages.add(new Page(tag,title+" · 棋盘",RemainingCatalogSchema.numbered("编号","格子",26),values.subList(1,values.size())));
            return;
        }
        if(tag.equals("quiz value") && path.endsWith("/bingoevent.evt") && counted(values,2)) {
            pages.add(new Page(tag,title+" · 总数",List.of("题目数"),values.subList(0,1)));
            pages.add(new Page(tag,title+" · 题目",List.of("题号","题值"),values.subList(1,values.size())));
            return;
        }
        if (profile.id().equals("catalog-shop-counters") && RemainingCatalogSchema.shopRows(pages,tag,title,values))return;
        var labels=RemainingCatalogSchema.columns(profile.id(),path,tag,values);
        if(values.size()%labels.size()!=0)labels=List.of("原生参数");
        pages.add(new Page(tag,title,labels,values));
    }
    private static boolean counted(List<Token> values,int width){
        return (values.size()-1)%width==0 && Integer.toString((values.size()-1)/width).equals(values.getFirst().raw());
    }
    private final class Plot extends JPanel {
        Plot() {
            setMinimumSize(new Dimension(120,80));setPreferredSize(new Dimension(220,230));
            setBorder(BorderFactory.createTitledBorder(profile.id().equals("catalog-world-pattern")?"图案坐标":
                    profile.id().equals("catalog-marble-board")?"格子顺序":"等级曲线"));
            addMouseListener(new java.awt.event.MouseAdapter(){
                @Override public void mousePressed(java.awt.event.MouseEvent e){
                    var p=page();if(p==null||!profile.id().equals("catalog-marble-board")||!finishEditing())return;
                    int width=Math.max(1,(getWidth()-24)/4),height=Math.max(1,(getHeight()-40)/((p.rows()+3)/4));
                    int col=(e.getX()-12)/width,row=(e.getY()-26)/height,i=row*4+col;
                    if(e.getX()>=12&&e.getY()>=26&&col<4&&i>=0&&i<p.rows()){
                        table.changeSelection(i,1,false,false);table.scrollRectToVisible(table.getCellRect(i,1,true));
                    }
                }
            });
        }
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);var p=page();if(p==null||p.rows()==0)return;
            int w=Math.max(1,getWidth()-24),h=Math.max(1,getHeight()-40);
            if(profile.id().equals("catalog-marble-board")) {
                int cw=Math.max(1,w/4),ch=Math.max(1,h/((p.rows()+3)/4));
                for(int i=0;i<p.rows();i++){
                    int x=12+(i%4)*cw,y=26+(i/4)*ch;
                    g.setColor(i==table.getSelectedRow()?seriesColor(this):getForeground());
                    g.drawRect(x,y,cw,ch);g.drawString((i+1)+"",x+3,y+Math.min(ch-1,15));
                }
                return;
            }
            boolean coords=profile.id().equals("catalog-world-pattern");
            if(coords&&p.width()!=2 || !coords&&p.width()!=1)return;
            double[] xx=new double[p.rows()],yy=new double[p.rows()];
            double xmin=Double.POSITIVE_INFINITY,xmax=Double.NEGATIVE_INFINITY,ymin=xmin,ymax=xmax;
            try {for(int i=0;i<p.rows();i++){
                xx[i]=coords?Double.parseDouble(p.token(i,0).raw()):i;
                yy[i]=Double.parseDouble(p.token(i,coords?1:0).raw());
                xmin=Math.min(xmin,xx[i]);xmax=Math.max(xmax,xx[i]);ymin=Math.min(ymin,yy[i]);ymax=Math.max(ymax,yy[i]);
            }}catch(NumberFormatException unknown){return;}
            g.setColor(seriesColor(this));int prevX=0,prevY=0;
            for(int i=0;i<p.rows();i++){
                int x=12+(int)((xx[i]-xmin)*w/Math.max(1,xmax-xmin));
                int y=26+(int)((coords?yy[i]-ymin:ymax-yy[i])*h/Math.max(1,ymax-ymin));
                if(i>0&&!coords)g.drawLine(prevX,prevY,x,y);
                if(coords||i==table.getSelectedRow())g.fillOval(x-2,y-2,4,4);
                prevX=x;prevY=y;
            }
        }
    }
}
