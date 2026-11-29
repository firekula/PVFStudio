package studio.pvf.intellij;

import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Section;
import studio.pvf.sceneedit.SourceDocument.Token;
import java.util.ArrayList;
import java.util.List;

final class WdmReferenceFields {
    enum Kind { DUNGEON, QUEST }
    record Slot(Kind kind,String group,String label,Token token) {}

    static List<Slot> scan(List<Section> sections) {
        var slots=new ArrayList<Slot>();
        int position=-1;
        for(var section:sections) {
            String tag=section.tag();
            if(tag.equals("dungeon"))position=0;
            else if(!tag.equals("in progress"))position=-1;
            if(position>=0) {
                for(var token:section.values()) {
                    boolean dungeon=(position%2)==0;
                    slots.add(new Slot(dungeon?Kind.DUNGEON:Kind.QUEST,"地下城 "+(position/2+1),
                            dungeon?"地下城 ID":"所需任务 ID",token));
                    position++;
                }
            } else if(tag.equals("hell quest")){
                int i=0;
                for(var token:section.values())slots.add(new Slot(Kind.QUEST,"深渊条件 "+(++i),"深渊任务 ID",token));
            }
        }
        return List.copyOf(slots);
    }

    static studio.pvf.sceneedit.ScriptEdit edit(SourceDocument source,Token token,String value)throws java.io.IOException {
        return source.replace("修改选图引用",token.range(),Integer.toString(NativeField.integer(value)));
    }
    static Kind kind(String label) {
        return switch(label){case "地下城 ID"->Kind.DUNGEON;case "所需任务 ID","深渊任务 ID"->Kind.QUEST;default->null;};
    }
}
