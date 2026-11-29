package studio.pvf.intellij;

import java.io.IOException;
import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.workspace.BinaryScriptCodec;

/** Adds the first job reward inside the original root, or a missing field inside an existing job. */
final class EventGiftSeed {
    static boolean available(SourceDocument source,String tag) {
        return source.sections("/create character gift").size()==1 && (tag.equals("item") ||
                !tag.equals("apply job") && source.sections("/apply job").size()==1);
    }
    static ScriptEdit add(SourceDocument source,boolean binary,String tag,String value)throws IOException {
        if(!available(source,tag))throw new IOException("请选择唯一的创角赠礼组");
        String data;
        if(tag.equals("item")){
            int n=NativeField.integer(value);if(n<=0)throw new IOException("物品编号必须为正整数");
            data=Integer.toString(n);
        } else {
            if(value.isBlank() || value.chars().anyMatch(Character::isISOControl) || !binary && value.contains("`"))
                throw new IOException("请输入单行赠礼参数");
            data=binary?BinaryScriptCodec.quote(value):"`"+value+"`";
        }
        String nl=source.newline();
        var close=source.sections("/apply job");
        if(close.size()>1)throw new IOException("请选择明确的职业组");
        boolean first=close.isEmpty();
        var target=(first?source.sections("/create character gift"):close).getFirst().heading().range().start();
        String field="["+tag+"]"+nl+data+nl;
        String record=(first?"[apply job]"+nl+"`common`"+nl+field+"[/apply job]"+nl:field);
        if(target>0 && source.text().charAt(target-1)!='\n' && source.text().charAt(target-1)!='\r')record=nl+record;
        return source.replace("新增创角赠礼",new SourceDocument.Range(target,target),record);
    }
    private EventGiftSeed(){}
}
