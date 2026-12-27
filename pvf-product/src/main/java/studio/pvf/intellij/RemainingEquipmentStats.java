package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.workspace.PvfWorkspace;
import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A B0 integer matrix. One equipment ID and 33 preserved stat slots occur in every native record. */
final class RemainingEquipmentStats extends BinaryAssetEditor {
    static final String PATH="equipment/oldequipmentstatinfolist.dat";
    private static final int WORDS_PER_RECORD=34;
    private static final String HEADER="// 旧版装备属性：行 原生列 = 整数\n";
    private final byte[] source;
    private byte[] saved;
    private final ByteBuffer words;
    private final int rows;
    private RemainingEquipmentStats(byte[] bytes){
        source=bytes;saved=bytes;words=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        rows=(bytes.length-2)/(5*WORDS_PER_RECORD);
    }
    static RemainingEquipmentStats open(String path,byte[] bytes)throws IOException {
        if(!PATH.equals(path))return null;
        if(bytes.length<2+5*WORDS_PER_RECORD || (bytes.length-2)%(5*WORDS_PER_RECORD)!=0 || bytes[0]!=(byte)0xb0 || bytes[1]!=(byte)0xd0)
            throw new IOException("旧装备属性记录长度与 B0 矩阵不符");
        var asset=new RemainingEquipmentStats(bytes);
        for(int i=2;i<bytes.length;i+=5)if(bytes[i]!=2)throw new IOException("旧装备属性表含非整数记录");
        int previous=-1;
        for(int i=0;i<asset.rows;i++){
            int id=asset.original(i*WORDS_PER_RECORD);
            if(id<=previous)throw new IOException("装备编号必须依原始顺序递增");
            previous=id;
        }
        return asset;
    }
    @Override String kind(){return "legacy-equipment-stats";}
    @Override String projection(){return HEADER;}
    record State(String text,Map<Integer,Integer> values) {}
    private int original(int key){return words.getInt(3+key*5);}
    private int read(State state,int key){return state.values().getOrDefault(key,original(key));}
    private int key(int row,int col)throws IOException{
        if(row<0||row>=rows||col<0||col>=WORDS_PER_RECORD)throw new IOException("装备记录或属性列越界");
        return row*WORDS_PER_RECORD+col;
    }
    State parse(String text)throws IOException {
        if(!text.startsWith(HEADER))throw new IOException("缺少旧装备属性表头");
        var changes=new HashMap<Integer,Integer>();
        for(String line:text.substring(HEADER.length()).split("\n")){
            if(line.isEmpty())continue;
            String[] fields=line.split("\t",-1);
            if(fields.length!=3)throw new IOException("每项改动需要行、列和数值");
            int index=key(NativeField.integer(fields[0]),NativeField.integer(fields[1]));
            if(changes.putIfAbsent(index,NativeField.integer(fields[2]))!=null)throw new IOException("同一属性存在重复写入");
        }
        var state=new State(text,Map.copyOf(changes));
        for(int index:changes.keySet())if(index%WORDS_PER_RECORD==0){
            int id=read(state,index);
            if(id<0 || index>0&&id<=read(state,index-WORDS_PER_RECORD) || index+WORDS_PER_RECORD<rows*WORDS_PER_RECORD&&id>=read(state,index+WORDS_PER_RECORD))
                throw new IOException("装备编号必须非负，并保持原生行序和唯一性");
        }
        return state;
    }
    ScriptEdit change(State state,int row,int col,String value)throws IOException {
        int index=key(row,col);
        int number=NativeField.integer(value);
        var patches=new java.util.TreeMap<>(state.values());
        if(original(index)==number)patches.remove(index);else patches.put(index,number);
        var text=new StringBuilder(HEADER);
        patches.forEach((k,v)->text.append(k/WORDS_PER_RECORD).append('\t').append(k%WORDS_PER_RECORD).append('\t').append(v).append('\n'));
        String next=text.toString();parse(next);
        return new ScriptEdit("修改装备属性",state.text(),List.of(new ScriptEdit.Replacement(0,state.text().length(),state.text(),next)));
    }
    byte[] render(String text)throws IOException{
        var changes=parse(text);if(changes.values().isEmpty())return source;
        var bytes=source.clone();var b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        changes.values().forEach((k,v)->b.putInt(3+5*k,v));return bytes;
    }
    @Override void stage(PvfWorkspace workspace,String path,String text)throws IOException{
        synchronized(workspace){
            if(!Arrays.equals(saved,workspace.readBytes(path)))throw new IOException("旧装备属性表已变化，请重开此条目");
            byte[] result=render(text);if(!Arrays.equals(saved,result))workspace.stageBytes(path,result);
            saved=result;
        }
    }
    @Override String describeChanges(byte[] original,byte[] live,String text)throws IOException{
        if(!Arrays.equals(live,saved))throw new IOException("旧装备属性表已变化，请重开此条目");
        byte[] result=render(text);
        if(original.length!=result.length)return "原始表 "+original.length+" 字节，导出 "+result.length+" 字节";
        var old=ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN);
        var edited=ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN);
        var summary=new StringBuilder();int changed=0;
        for(int index=0;index<rows*WORDS_PER_RECORD;index++){
            int offset=3+5*index, before=old.getInt(offset),after=edited.getInt(offset);
            if(before!=after&&++changed<=256)summary.append("行 ").append(index/WORDS_PER_RECORD+1).append(" 列 ")
                    .append(index%WORDS_PER_RECORD).append("   ").append(before).append(" → ").append(after).append('\n');
        }
        return summary+"共 "+changed+" 处属性变化";
    }
    @Override ResourceDesignPanel<?> panel(ResourceDesignPanel.Apply apply){return new StatsPanel(apply);}
    private final class StatsPanel extends CatalogFieldsPanel<State> {
        StatsPanel(Apply apply){
            super("legacy-equipment-stats",apply);
            String[] columns=new String[WORDS_PER_RECORD];columns[0]="装备 ID";
            for(int i=1;i<WORDS_PER_RECORD;i++)columns[i]="原生属性 "+i;
            var table=grid("resource-values",columns,()->rows,(r,c)->String.valueOf(read(model,r*WORDS_PER_RECORD+c)),
                    (r,c)->v->change(model,r,c,v));
            table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);table.setCellSelectionEnabled(true);
            add(new JScrollPane(table));
            var query=new JTextField(12);query.addActionListener(e->{
                if(!finishEditing()||model==null)return;
                try{
                    int id=NativeField.integer(query.getText().strip());
                    int low=0,high=rows;
                    while(low<high){int mid=(low+high)>>>1;if(read(model,mid*WORDS_PER_RECORD)<id)low=mid+1;else high=mid;}
                    if(low==rows || read(model,low*WORDS_PER_RECORD)!=id)throw new IOException("未找到此装备编号");
                    table.changeSelection(low,0,false,false);table.scrollRectToVisible(table.getCellRect(low,0,true));
                }catch(IOException invalid){message.setText(invalid.getMessage());}
            });
            var bar=new JPanel(new FlowLayout(FlowLayout.LEADING));bar.add(new JLabel("定位装备 ID"));bar.add(query);add(bar,BorderLayout.NORTH);
        }
        @Override State parse(String text)throws IOException{return RemainingEquipmentStats.this.parse(text);}
        @Override String designTitle(){return "旧版装备属性";}
        @Override protected String statusText(){return rows+" 条装备记录，每条含 33 个原生整数属性";}
        @Override protected void modelChanged(){}
    }
}
