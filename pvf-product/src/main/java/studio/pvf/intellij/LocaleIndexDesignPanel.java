package studio.pvf.intellij;

import javax.swing.*;
import java.awt.*;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Locale-specific index content retains the base family's native ID/path pairs. */
final class LocaleIndexDesignPanel extends IndexDesignPanel {
    private static final Map<String,String> LOCALES=Map.of("chi","中文","kor","韩文","jap","日文","jpn","日文");
    record Region(String locale,String base){}
    static Region region(String path){
        int end=path.lastIndexOf('.');
        if(end<0)return null;
        String tail=path.substring(end+1).toLowerCase(Locale.ROOT);
        String stem=path.substring(0,end);
        if(LOCALES.containsKey(tail)&&stem.toLowerCase(Locale.ROOT).endsWith(".lst"))return new Region(tail,stem);
        if(!tail.equals("lst"))return null;
        int before=stem.lastIndexOf('.');
        if(before<=stem.lastIndexOf('/'))return null;
        String locale=stem.substring(before+1).toLowerCase(Locale.ROOT);
        return LOCALES.containsKey(locale)?new Region(locale,stem.substring(0,before)+path.substring(end)):null;
    }
    static String kind(String path){
        return region(path)==null?"":"locale-index";
    }
    LocaleIndexDesignPanel(String path,Apply apply,boolean binary,Consumer<String> open){
        super("locale-index",apply,binary);
        Region regional=region(path);String base=regional.base(),suffix=regional.locale();
        var layout=(BorderLayout)getLayout();var search=layout.getLayoutComponent(BorderLayout.NORTH);
        var header=new JPanel(new BorderLayout(4,3));
        var route=new JPanel(new FlowLayout(FlowLayout.LEADING,5,0));
        route.add(new JLabel(LOCALES.get(suffix)+"（."+suffix+"）"));
        var link=new JButton(base);link.setName("locale-base-index");link.setToolTipText("打开基础索引");
        link.addActionListener(e->open.accept(base));route.add(link);
        header.add(route,BorderLayout.NORTH);header.add(search,BorderLayout.CENTER);
        add(header,BorderLayout.NORTH);
    }
    @Override String designTitle(){return "地区文件映射";}
}
