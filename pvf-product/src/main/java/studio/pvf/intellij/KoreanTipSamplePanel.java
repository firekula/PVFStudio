package studio.pvf.intellij;

import studio.pvf.core.PvfArchive;
import studio.pvf.sceneedit.ScriptEdit;
import javax.swing.*;
import java.awt.BorderLayout;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The sample's unquoted native title, four body lines and IMG path occupy physical source lines. */
final class KoreanTipSamplePanel extends CatalogFieldsPanel<KoreanTipSamplePanel.Tips> {
    private static final List<String> LABELS=List.of("序号","重要度","等级","标题","正文 1","正文 2","正文 3","正文 4","图像路径");
    private static final List<String> TAGS=List.of("[일련번호]","[중요도]","[level]","[제목]","[내용]","[이미지경로]","[튜토리얼팁끝]");
    record Field(int start,int end,String value) {}
    record Tips(String source,List<List<Field>> cards) {
        ScriptEdit edit(int card,int row,String text)throws IOException {
            if(text.chars().anyMatch(Character::isISOControl))throw new IOException("请输入一行文字");
            if(row==0||row==2){
                int n=positive(text);
                if(row==0&&((card>0&&positive(cards.get(card-1).getFirst().value())>=n)
                        ||(card+1<cards.size()&&positive(cards.get(card+1).getFirst().value())<=n)))
                    throw new IOException("提示序号须保持递增");
            }
            if(row==1&&(text.isBlank()||text.codePoints().anyMatch(Character::isWhitespace)))throw new IOException("重要度需要一个原生标记");
            if(row==8){
                if(!text.toLowerCase(Locale.ROOT).endsWith(".img"))throw new IOException("请选择 IMG 图像路径");
                PvfArchive.normalizePath(text);
            }
            if(TAGS.contains(text.strip()))throw new IOException("提示正文不能使用结构标签作为单独一行");
            var field=cards.get(card).get(row);
            return new ScriptEdit("修改教程"+LABELS.get(row),source,List.of(new ScriptEdit.Replacement(field.start,field.end,field.value,text)));
        }
    }
    private static int positive(String value)throws IOException {
        try{int n=Integer.parseInt(value);if(n>0)return n;}catch(NumberFormatException ignored){}
        throw new IOException("序号与等级须为正整数");
    }
    private static final class Lines {
        final String source;int cursor;
        Lines(String text){source=text;}
        Field next()throws IOException {
            if(cursor>=source.length())throw new IOException("教程样例提前结束");
            int start=cursor;
            while(cursor<source.length()&&source.charAt(cursor)!='\r'&&source.charAt(cursor)!='\n')cursor++;
            int end=cursor;
            if(cursor<source.length()&&source.charAt(cursor)=='\r')cursor++;
            if(cursor<source.length()&&source.charAt(cursor)=='\n')cursor++;
            return new Field(start,end,source.substring(start,end));
        }
        Field significant()throws IOException {
            while(cursor<source.length()){var line=next();String s=line.value.strip();if(!s.isEmpty()&&!s.startsWith("//"))return line;}
            throw new IOException("缺少教程结尾标记");
        }
        Field trimmed(Field line,int skip){
            int first=line.start+skip,last=line.end;
            while(last>first&&Character.isWhitespace(source.charAt(last-1)))last--;
            while(first<last&&Character.isWhitespace(source.charAt(first)))first++;
            return new Field(first,last,source.substring(first,last));
        }
        Field inline(Field line,String tag)throws IOException {
            var s=trimmed(line,0);
            if(!s.value.startsWith(tag))throw new IOException("教程页缺少 "+tag);
            return trimmed(s,tag.length());
        }
        void heading(String wanted)throws IOException{
            if(!next().value.strip().equals(wanted))throw new IOException("教程页缺少 "+wanted);
        }
        Field content()throws IOException {
            var line=trimmed(next(),0);
            if(TAGS.contains(line.value))throw new IOException("教程页的正文字段提前结束");
            return line;
        }
    }
    static Tips read(String text)throws IOException {
        var lines=new Lines(text);var cards=new ArrayList<List<Field>>();
        int lastSerial=0;
        while(true){
            var start=lines.significant();
            if(start.value.strip().equals(TAGS.getLast()))break;
            var fields=new ArrayList<Field>();
            fields.add(lines.inline(start,TAGS.get(0)));fields.add(lines.inline(lines.next(),TAGS.get(1)));
            fields.add(lines.inline(lines.next(),TAGS.get(2)));
            int serial=positive(fields.getFirst().value);if(serial<=lastSerial)throw new IOException("提示编号顺序不正确");lastSerial=serial;
            positive(fields.get(2).value);
            lines.heading(TAGS.get(3));fields.add(lines.content());
            lines.heading(TAGS.get(4));for(int i=0;i<4;i++)fields.add(lines.content());
            lines.heading(TAGS.get(5));fields.add(lines.content());
            cards.add(List.copyOf(fields));
        }
        if(!text.substring(lines.cursor).isBlank())throw new IOException("教程结尾后存在额外记录");
        return new Tips(text,List.copyOf(cards));
    }
    private final JComboBox<String> picker=new JComboBox<>();
    private final JTextArea preview=new JTextArea(5,24);
    private final JTable fields;
    private int card;
    private boolean updating;
    KoreanTipSamplePanel(Apply apply){
        super("sample-tutorial",apply);
        fields=grid("resource-values",new String[]{"字段","原生值"},()->model.cards.isEmpty()?0:LABELS.size(),
                (r,c)->c==0?LABELS.get(r):model.cards.get(card).get(r).value,
                (r,c)->c==1?value->model.edit(card,r,value):null);
        picker.setName("sample-tip-card");picker.addActionListener(e->{
            if(updating||picker.getSelectedIndex()<0)return;
            if(!finishEditing()){updating=true;picker.setSelectedIndex(card);updating=false;return;}
            card=picker.getSelectedIndex();refresh(fields);previewCard();
        });
        preview.setEditable(false);preview.setLineWrap(true);
        var top=new JPanel(new BorderLayout(4,3));top.add(picker,BorderLayout.NORTH);top.add(new JScrollPane(preview));
        add(top,BorderLayout.NORTH);add(new JScrollPane(fields));
    }
    void previewCard(){
        if(model==null||model.cards.isEmpty()){preview.setText("");return;}
        var f=model.cards.get(card);preview.setText(f.get(3).value+"\n"+String.join("\n",f.subList(4,8).stream().map(Field::value).toList()));
        preview.setCaretPosition(0);
    }
    @Override protected void modelChanged(){
        updating=true;picker.removeAllItems();
        if(model!=null)for(var fields:model.cards)picker.addItem("提示 "+fields.getFirst().value);
        card=Math.max(0,Math.min(card,picker.getItemCount()-1));if(picker.getItemCount()>0)picker.setSelectedIndex(card);
        updating=false;previewCard();
    }
    @Override String designTitle(){return "韩文教程提示样例";}
    @Override protected String statusText(){return model.cards.size()+" 张提示卡";}
    @Override Tips parse(String text)throws IOException{return read(text);}
}
