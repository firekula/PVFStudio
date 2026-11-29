package studio.pvf.intellij;

import javax.swing.*;
import java.awt.*;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Locale-specific index content retains the base family's native ID/path pairs. */
final class LocaleIndexDesignPanel extends IndexDesignPanel {
    private static final Map<String,String> LOCALES=Map.of("chi","中文","kor","韩文","jap","日文","jpn","日文");
    static String kind(String path){
        int period=path.lastIndexOf('.');
        if(period<0)return "";
        String locale=path.substring(period+1).toLowerCase(Locale.ROOT);
        return path.substring(0,period).toLowerCase(Locale.ROOT).endsWith(".lst")&&LOCALES.containsKey(locale)?"locale-index":"";
    }
    LocaleIndexDesignPanel(String path,Apply apply,boolean binary,Consumer<String> open){
        super("locale-index",apply,binary);
        int period=path.lastIndexOf('.');String base=path.substring(0,period),suffix=path.substring(period+1).toLowerCase(Locale.ROOT);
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
