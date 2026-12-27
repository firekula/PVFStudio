package studio.pvf.intellij;

import studio.pvf.preview.GameScript;
import studio.pvf.sceneedit.SourceDocument;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Read-only display projection. A translated string never becomes an editable token. */
record ActorText(Map<String,String> labels, List<Line> lines, String motion) {
    record Line(String title, String text, String dictionary, String key, SourceDocument.Range range) {}
    static final ActorText EMPTY=new ActorText(Map.of(),List.of(),"");
    private static final Pattern REF=Pattern.compile("<(\\d+)::([^>]+)>");
    private static final Pattern SPEAKER=Pattern.compile("\\h*<npc::\\d+>\\h*");
    static int bodyOffset(String text,int start) {
        var marker=SPEAKER.matcher(text).region(start,text.length());
        return marker.lookingAt()?marker.end():start;
    }
    String label(String raw){return labels.getOrDefault(raw,raw);}

    static ActorText read(ScriptPropertyDocument model, GameScript.Lookup lookup) throws IOException {
        var labels=new LinkedHashMap<String,String>();
        var lines=new ArrayList<Line>();
        var strings=new GameScript.Strings(lookup,new ArrayList<>());
        var dictionaries=GameScript.catalog(lookup.read("string.lst"));
        int dialog=0;
        for(var section:model.source().sections()){
            String title=switch(section.tag()){
                case "quest speech" -> "任务提示";
                case "dialog" -> "日常对白  "+(++dialog);
                case "name" -> "名称";
                case "field name" -> "场景名称";
                default -> "";
            };
            if(title.isEmpty())continue;
            boolean caption=section.tag().endsWith("name");
            for(var token:section.values()){
                String raw=token.value();
                var ref=REF.matcher(raw);
                boolean linked=ref.matches();
                if(!linked && token.kind()!=SourceDocument.Kind.STRING)continue;
                String text=raw,key="",path="";
                if(linked){
                    key=ref.group(2);
                    try{text=strings.resolve(raw).strip();}
                    catch(IOException badReference){text=raw;}
                    if(!text.equals(raw)){
                        path=dictionaries.getOrDefault(GameScript.integer(ref.group(1),-1),"");
                        labels.put(raw,text);
                    }
                }
                if(caption||text.isBlank())continue;
                // An NPC speaker marker is control data. Preserve other, unknown tags literally.
                String body=text.substring(bodyOffset(text,0));
                lines.add(new Line(title,body,path,key,token.range()));
            }
        }
        return new ActorText(Map.copyOf(labels),List.copyOf(lines),
                model.source().sections("field animation").stream()
                        .flatMap(s->s.values().stream()).map(SourceDocument.Token::value).findFirst().orElse(""));
    }
}
