package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.workspace.PvfWorkspace;
import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** A paged byte table for opaque or malformed payloads. Original offsets survive every in-place edit. */
final class OpaqueBinaryAsset extends BinaryAssetEditor {
    private final byte[] source;
    private byte[] saved;
    private final String diagnostic;
    OpaqueBinaryAsset(byte[] bytes,String diagnostic) { source=bytes;saved=bytes;this.diagnostic=diagnostic; }
    @Override String kind(){return "native-bytes";}
    @Override String projection(){return "// PVF 字节修改（偏移与字节均为十六进制）\n";}
    record State(String text,Map<Integer,Integer> bytes) {}
    State parse(String text)throws IOException{
        if(!text.startsWith(projection()))throw new IOException("缺少字节修改表头");
        var changes=new LinkedHashMap<Integer,Integer>();
        for(String line:text.substring(projection().length()).split("\n")){
            if(line.isBlank())continue;
            if(!line.matches("[0-9A-Fa-f]{1,8} [0-9A-Fa-f]{2}"))throw new IOException("期望十六进制偏移和两位字节");
            int offset=Integer.parseUnsignedInt(line.substring(0,line.indexOf(' ')),16);
            int value=Integer.parseInt(line.substring(line.length()-2),16);
            if(offset<0 || offset>=source.length || changes.putIfAbsent(offset,value)!=null)throw new IOException("字节越界或偏移重复");
        }
        return new State(text,Map.copyOf(changes));
    }
    int value(State state,int offset){return state.bytes().getOrDefault(offset,Byte.toUnsignedInt(source[offset]));}
    ScriptEdit change(State state,int offset,String input)throws IOException{
        if(!input.matches("[0-9A-Fa-f]{2}"))throw new IOException("请输入两位十六进制数");
        String key=String.format(Locale.ROOT,"%08X ",offset);
        // Hand-edited projections may contain lowercase or short offsets.
        int start=projection().length(),end=start;
        for(String line:state.text().substring(start).split("\n",-1)){
            end=start+line.length();
            if(!line.isBlank() && Integer.parseUnsignedInt(line.substring(0,line.indexOf(' ')),16)==offset)break;
            start=Math.min(end+1,state.text().length());end=start;
        }
        String literal=key+input.toUpperCase(Locale.ROOT);
        if(start==state.text().length())literal=(state.text().endsWith("\n")?"":"\n")+literal+"\n";
        return new ScriptEdit("修改字节 "+key.strip(),state.text(),List.of(new ScriptEdit.Replacement(start,end,state.text().substring(start,end),literal)));
    }
    private byte[] render(String projection)throws IOException{
        var state=parse(projection);byte[] out=source.clone();
        state.bytes().forEach((offset,value)->out[offset]=value.byteValue());
        return out;
    }
    @Override void stage(PvfWorkspace workspace,String path,String text)throws IOException{
        synchronized(workspace){
            if(!Arrays.equals(saved,workspace.readBytes(path)))throw new IOException("载荷已变化，请重开资源");
            byte[] out=render(text);if(!Arrays.equals(saved,out))workspace.stageBytes(path,out);
            saved=out;
        }
    }
    @Override String describeChanges(byte[] original,byte[] live,String text)throws IOException {
        if(!Arrays.equals(live,saved))throw new IOException("载荷已变化，请重开资源");
        byte[] out=render(text);var summary=new StringBuilder();int total=0;
        for(int i=0;i<Math.min(out.length,original.length);i++)if(out[i]!=original[i]){
            total++;if(total<=256)summary.append(String.format(Locale.ROOT,"%08X    %02X → %02X%n",i,original[i],out[i]));
        }
        return summary+"长度 "+original.length+" → "+out.length+" 字节，重叠范围有 "+total+" 处差异";
    }
    @Override ResourceDesignPanel<?> panel(ResourceDesignPanel.Apply apply){return new Bytes(apply);}
    private final class Bytes extends CatalogFieldsPanel<State>{
        private static final HexFormat HEX=HexFormat.of().withUpperCase();
        Bytes(Apply apply){
            super("native-bytes",apply);
            String[] headers=new String[17];headers[0]="偏移";
            for(int i=1;i<headers.length;i++)headers[i]=Integer.toHexString(i-1).toUpperCase(Locale.ROOT);
            var table=grid("resource-values",headers,()->(int)((source.length+15L)/16),(r,c)->{
                if(c==0)return String.format(Locale.ROOT,"%08X",r*16);
                int pos=r*16+c-1;
                return pos<source.length?HEX.toHexDigits((byte)value(model,pos)):"";
            },(r,c)->{
                int pos=r*16+c-1;return c>0 && pos<source.length ? input->change(model,pos,input) : null;
            });
            table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
            for(int i=0;i<headers.length;i++)table.getColumnModel().getColumn(i).setPreferredWidth(i==0?95:42);
            table.setCellSelectionEnabled(true);add(new JScrollPane(table));
            var address=new JTextField(10);
            address.addActionListener(e->{try{
                int pos=Integer.parseUnsignedInt(address.getText().strip(),16);
                if(pos<0||pos>=source.length)throw new NumberFormatException();
                if(finishEditing()){table.changeSelection(pos/16,pos%16+1,false,false);table.scrollRectToVisible(table.getCellRect(pos/16,pos%16+1,true));}
            }catch(NumberFormatException bad){message.setText("十六进制偏移超出范围");}});
            var top=new JPanel(new FlowLayout(FlowLayout.LEADING));top.add(new JLabel("跳到偏移"));top.add(address);add(top,BorderLayout.NORTH);
        }
        @Override State parse(String text)throws IOException{return OpaqueBinaryAsset.this.parse(text);}
        @Override String designTitle(){return "字节检查";}
        @Override protected void modelChanged(){}
        @Override protected String statusText(){return source.length+" 字节 · "+diagnostic;}
    }
}
