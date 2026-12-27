package studio.pvf.preview;

import java.io.IOException;
import java.util.*;

/** Explicit placements, initial visuals, and native particle-factory parameters; never executes AI or drops. */
public final class EntityScript {
    private EntityScript() {}
    public enum Kind {
        NPC("NPC", "npc/npc.lst", "field animation", "field action"),
        MONSTER("怪物", "monster/monster.lst", "waiting motion", "waiting action"),
        PASSIVE("被动对象", "passiveobject/passiveobject.lst", "basic motion", "basic action");
        private final String label, list, motion, action;
        Kind(String label, String list, String motion, String action) { this.label = label; this.list = list; this.motion = motion; this.action = action; }
        public String label() { return label; }
        public String list() { return list; }
        public String motion() { return motion; }
        public String action() { return action; }
    }

    public static Layout placements(String text) {
        List<Spawn> spawns = new ArrayList<>(); List<String> warnings = new ArrayList<>();
        Map<String,Integer> occurrences = new HashMap<>();
        for (var section : ResourceScript.sections(text)) {
            int occurrence=occurrences.merge(section.tag(),1,Integer::sum)-1, ordinal=0;
            Kind kind = switch (section.tag()) {
                case "npc" -> Kind.NPC;
                case "monster", "monster condition" -> Kind.MONSTER;
                case "passive object", "special passive object" -> Kind.PASSIVE;
                default -> null;
            };
            if (kind == null) continue;
            boolean special = section.tag().equals("special passive object");
            List<ResourceScript.Row> rows;
            try { rows = placementRows(section, kind, special); }
            catch (IOException failure) { warnings.add("第 " + section.line() + " 行 [" + section.tag() + "]：" + failure.getMessage()); continue; }
            for (int i = 0; i < rows.size(); i++) {
                int recordOrdinal=ordinal++;
                if (spawns.size() >= 8192) { warnings.add("实体超过 8192 个，后续未加载"); return new Layout(List.copyOf(spawns), List.copyOf(warnings)); }
                var row = rows.get(i); var fields = row.values();
                try {
                    int expected = kind == Kind.MONSTER ? 10 : kind == Kind.NPC ? 4 : special ? 3 : 4;
                    if (fields.size() < expected) throw new IOException("实体坐标参数不完整");
                    int id = integer(fields, 0);
                    int offset = kind == Kind.MONSTER ? 3 : kind == Kind.NPC ? 2 : 1;
                    double x = number(fields, offset), y = number(fields, offset + 1);
                    double z = fields.size() > offset + 2 ? number(fields, offset + 2) : 0;
                    String facing = kind == Kind.NPC ? SceneScript.flag(fields.get(1)) : "right";
                    if (!facing.equals("left") && !facing.equals("right")) throw new IOException("未知朝向：" + facing);
                    spawns.add(new Spawn(kind, id, x, y, z, facing.equals("left"),
                            section.tag().equals("monster condition"), special, row.line(), new SceneSource(section.tag(),occurrence,recordOrdinal)));
                    if (special) {
                        // The following count/payload rows describe the container's contents, not extra map spawns.
                        int count;
                        if (fields.size() >= 5) count = integer(fields, 4);
                        else {
                            if (i + 1 >= rows.size() || rows.get(i + 1).values().size() != 1)
                                throw new IOException("特殊被动对象缺少内容数量；仅显示容器待机");
                            count = integer(rows.get(++i).values(), 0);
                        }
                        if (count < 0 || count > 4096) throw new IOException("特殊被动对象内容数量无效");
                        for (int item = 0; item < count; item++) {
                            if (i + 1 >= rows.size()) throw new IOException("特殊被动对象内容不足");
                            var next = rows.get(i + 1).values(); String flag = SceneScript.flag(next.get(0));
                            if (!List.of("item", "monster", "trap", "quest", "hellparty").contains(flag))
                                throw new IOException("特殊被动对象内容格式不符");
                            i++;
                        }
                    }
                } catch (IOException failure) { warnings.add("第 " + row.line() + " 行 [" + section.tag() + "]：" + failure.getMessage()); }
            }
        }
        return new Layout(List.copyOf(spawns), List.copyOf(warnings));
    }

    /** Binary token scripts have no record newlines; split schema records rather than discarding a row's tail. */
    private static List<ResourceScript.Row> placementRows(ResourceScript.Section section, Kind kind, boolean special) throws IOException {
        if (special) return specialPlacementRows(section);
        List<ResourceScript.Row> result = new ArrayList<>();var fields=section.values();
        for(int start=0;start<fields.size();) {
            int count;
            if(kind==Kind.PASSIVE)count=4;
            else if(kind==Kind.MONSTER)count=NativeMonsterRecord.read(fields,start).width();
            else {int left=fields.size()-start;boolean nextAtFour=left>=6&&List.of("left","right").contains(SceneScript.flag(fields.get(start+5)));count=left==4||nextAtFour?4:5;}
            int end=Math.min(fields.size(),start+count);result.add(new ResourceScript.Row(section.valueLines().get(start),fields.subList(start,end)));start=end;
        }
        return result;
    }
    private static List<ResourceScript.Row> specialPlacementRows(ResourceScript.Section section) throws IOException {
        List<ResourceScript.Row> result = new ArrayList<>(); var fields = section.values();
        for (int start = 0; start < fields.size();) {
            int line = section.valueLines().get(start);
            // Old text may omit Z when the next line contains only the content count.
            boolean noZ = fields.size() - start >= 4 && section.valueLines().get(start + 2).equals(line)
                    && !section.valueLines().get(start + 3).equals(line)
                    && (fields.size() - start == 4 || !section.valueLines().get(start + 4).equals(section.valueLines().get(start + 3)));
            int header = noZ ? 4 : 5;
            if (fields.size() - start < header) { result.add(new ResourceScript.Row(line, fields.subList(start, fields.size()))); break; }
            int count;
            try { count = integer(fields, start + header - 1); }
            catch (IOException failure) { result.add(new ResourceScript.Row(line, fields.subList(start, start + header))); return result; }
            var row = noZ ? List.of(fields.get(start), fields.get(start + 1), fields.get(start + 2), "0", fields.get(start + 3)) : fields.subList(start, start + header);
            result.add(new ResourceScript.Row(line, row)); start += header;
            if (count < 0 || count > 4096) return result;
            for (int i = 0; i < count; i++) {
                if (start == fields.size()) return result;
                String flag = SceneScript.flag(fields.get(start)); int end;
                if (flag.equals("hellparty")) {
                    end = start + 1;
                    while (end < fields.size() && !SceneScript.flag(fields.get(end)).equals("/hellparty")) end++;
                    if (end == fields.size()) { result.add(new ResourceScript.Row(line, List.of("invalid hellparty"))); return result; }
                    end++;
                } else {
                    if (!List.of("item", "monster", "trap", "quest").contains(flag) || fields.size() - start < 6) {
                        result.add(new ResourceScript.Row(line, List.of("invalid contents"))); return result;
                    }
                    end = start + 6;
                }
                result.add(new ResourceScript.Row(section.valueLines().get(start), fields.subList(start, end))); start = end;
            }
        }
        return result;
    }

    public static Map<Integer, String> catalog(String text) throws IOException {
        List<String> tokens = ResourceScript.listTokens(text);
        if (!tokens.isEmpty() && tokens.get(0).equalsIgnoreCase("#PVF_File")) tokens = tokens.subList(1, tokens.size());
        if (tokens.size() % 2 != 0) throw new IOException("索引列表须由编号与文件路径成对组成");
        Map<Integer, String> result = new LinkedHashMap<>();
        for (int i = 0; i < tokens.size(); i += 2) {
            int id = integer(tokens, i); String path = tokens.get(i + 1);
            if (path.isBlank()) throw new IOException("索引 " + id + " 的文件路径为空");
            if (result.putIfAbsent(id, path) != null) throw new IOException("重复的实体索引：" + id);
        }
        return Map.copyOf(result);
    }

    public static Definition definition(String text, Kind kind) throws IOException {
        String idle = "", action = "", layer = "normal"; List<String> equipment = new ArrayList<>(), effects = new ArrayList<>();
        double width = 0, depth = 0; int pass = 0;
        boolean found = false;
        for (var section : ResourceScript.sections(text)) {
            if (kind == Kind.PASSIVE && section.tag().equals("width")) {
                width = number(section.values(), 0); depth = number(section.values(), 1);
                if (width < 0 || depth < 0) throw new IOException("对象碰撞宽度不能为负数");
            } else if (kind == Kind.PASSIVE && section.tag().equals("pass type") && !section.values().isEmpty()) {
                pass = switch (SceneScript.flag(section.values().get(0))) {
                    case "pass all" -> 0; case "pass only float type" -> 1; case "do not pass" -> 2;
                    default -> -1; // Preserve visuals when the original package contains an unresolved/localized string link.
                };
            } else if (section.tag().equals(kind.motion()) && !found) {
                if (!section.values().isEmpty()) idle = section.values().get(0); found = true;
            } else if (section.tag().equals(kind.action()) && action.isEmpty() && !section.values().isEmpty()) {
                action = section.values().get(0);
            } else if (section.tag().equals("layer") && !section.values().isEmpty()) layer = SceneScript.flag(section.values().get(0));
            else if (kind == Kind.MONSTER && section.tag().equals("equipment")) {
                // Chapter Two greatgoleml/r repeat the bare opening tag after the counted list.
                if (section.values().isEmpty() && !equipment.isEmpty()) continue;
                int count = integer(section.values(), 0);
                if (count < 0 || count > 128 || section.values().size() != count + 1) throw new IOException("怪物装备数量与列表不符");
                equipment.addAll(section.values().subList(1, section.values().size()));
            } else if (kind == Kind.PASSIVE && section.tag().equals("add object effect")) {
                int count = integer(section.values(), 0);
                if (count < 0 || count > 128 || section.values().size() != 1 + count * 2) throw new IOException("对象附加动画数量与列表不符");
                effects.addAll(section.values().subList(1, section.values().size()));
            }
        }
        if (!List.of("distantback", "middleback", "closeback", "bottom", "normal", "close").contains(layer))
            throw new IOException("未知实体绘制层：" + layer);
        return new Definition(idle, layer, List.copyOf(equipment), List.copyOf(effects), width, depth, pass, action);
    }

    record Projectile(String trajectory, int object, int frame, int x, int y, int z,
                      boolean global,boolean reverse,int repeats) {
        Projectile(String trajectory,int object,int frame,int x,int y,int z){
            this(trajectory,object,frame,x,y,z,false,false,1);
        }
        int firstFrame(boolean chapterTwo){return chapterTwo?frame:Math.addExact(frame,1);}
    }

    static List<Projectile> projectiles(String text, int ordinal) throws IOException {
        List<Projectile> projectiles = new ArrayList<>();
        for (var section : ResourceScript.sections(text)) {
            if (!section.tag().equals("throw attack")) continue;
            var fields = subfields(section);
            if (throwValue(fields, "attack index", -1) != ordinal)continue;
            int type=throwValue(fields,"object type",-1);
            if(type!=0&&type!=1)continue;
            if(throwValue(fields,"start kind",0)==1)throw new IOException("此攻击需要客户端锁定目标的位置");
            var files = fields.getOrDefault("passive object filename", List.of());
            int count=throwValue(fields,"passive object number",0);
            if(count<1||count>64||files.size()!=count||projectiles.size()+count>128)continue;
            int attacks=throwValue(fields,"attack number",1);
            if(attacks<=0)continue;
            for(int i=0;i<count;i++){
                int object=shotValue(fields,"passive object index",i,count,-1);
                int frame=shotValue(fields,"throw frame",i,count,-1);
                if(object<=0||frame<0||frame==Integer.MAX_VALUE)continue;
                if(!files.get(i).isEmpty()&&!files.get(i).toLowerCase(Locale.ROOT).endsWith(".ptl"))continue;
                projectiles.add(new Projectile(files.get(i),object,frame,
                        shotValue(fields,"passive object start x cood",i,count,0),
                        shotValue(fields,"passive object start y cood",i,count,0),
                        shotValue(fields,"passive object start z cood",i,count,0),type==0,
                        shotValue(fields,"direction",i,count,0)!=0,attacks));
            }
        }
        return List.copyOf(projectiles);
    }

    private static Map<String,List<String>> subfields(ResourceScript.Section section) {
        var fields = new LinkedHashMap<String,List<String>>();
        List<String> current = null;
        for (String token : section.values()) {
            if (token.startsWith("[") && token.endsWith("]")) {
                current = new ArrayList<>();
                fields.put(SceneScript.flag(token), current);
            } else if (current != null) current.add(token);
        }
        return fields;
    }

    static Map<Integer,List<Motion>> preparationEffects(String text) throws IOException {
        Map<Integer,List<Motion>> result=new LinkedHashMap<>();
        for(var section:ResourceScript.sections(text)){
            if(!section.tag().equals("ready action")) continue;
            var fields=subfields(section);
            int attack=throwValue(fields,"motion index",-1);
            var values=fields.getOrDefault("effect ani file & layer index",List.of());
            if(attack<0 || values.isEmpty())continue;
            int count=integer(values,0);
            if(count<0 || count>128 || values.size()!=1+count*2)throw new IOException("准备动作附效数量与列表不符");
            var effects=result.computeIfAbsent(attack,k->new ArrayList<>());
            for(int i=0;i<count;i++)effects.add(new Motion(values.get(1+2*i),integer(values,2+2*i)));
        }
        return result;
    }

    private static int shotValue(Map<String,List<String>> fields,String key,int index,int count,int fallback)throws IOException{
        var values=fields.get(key);
        if(values==null||values.isEmpty())return fallback;
        if(values.size()!=1&&values.size()!=count)throw new IOException("投射物参数数量不匹配 "+key);
        return integer(values,values.size()==1?0:index);
    }

    private static int throwValue(Map<String,List<String>> fields, String name, int fallback) throws IOException {
        List<String> values=fields.get(name);
        return values==null || values.isEmpty()?fallback:integer(values,0);
    }

    public static Part equipment(String text) throws IOException {
        return equipment(text,"waiting motion",0);
    }
    static Part equipment(String text, String selectedMotion, int ordinal) throws IOException {
        String idle = "", slot = ""; int layer = 0; List<Integer> variation = List.of(0, 0);
        List<Motion> motions = new ArrayList<>(); List<Integer> hidden = new ArrayList<>();
        for (var section : ResourceScript.sections(text)) {
            if (section.tag().equals(selectedMotion) && ordinal < section.values().size()) {
                String path = section.values().get(ordinal); motions.add(new Motion(path, layer));
                if (idle.isEmpty()) idle = path;
            }
            if (section.tag().equals("layer")) layer = integer(section.values(), 0);
            if (section.tag().equals("hide layer")) for (int i = 0; i < section.values().size(); i++) hidden.add(integer(section.values(), i));
            if (section.tag().equals("equipment type") && !section.values().isEmpty()) slot = SceneScript.flag(section.values().get(0));
            if (section.tag().equals("variation")) {
                int first = integer(section.values(), 0), second = integer(section.values(), 1);
                if (first < 0 || second < 0 || first > 9999 || second > 9999) throw new IOException("装备 variation 超出范围");
                variation = List.of(first, second);
            }
        }
        return new Part(idle, motions.isEmpty() ? layer : motions.get(0).layer(), slot, variation, List.copyOf(motions), List.copyOf(hidden));
    }

    /** 0x56E6A0 selects CNParticleFactory for these ACT1 passive-object IDs. */
    public static Factory particleFactory(String text, int id) throws IOException {
        if (!Set.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 13, 14, 15, 16, 17, 18, 19, 20, 51, 52).contains(id)) return null;
        String path = ""; List<String> integers = List.of();
        for (var section : ResourceScript.sections(text)) {
            if (section.tag().equals("string data") && !section.values().isEmpty()) path = section.values().get(0);
            if (section.tag().equals("int data")) integers = section.values();
        }
        if (!path.toLowerCase(Locale.ROOT).endsWith(".ptl")) return null;
        long initial = integers.isEmpty() ? 0 : integer(integers, 0);
        if (initial < 0) throw new IOException("粒子初始时间不能为负数");
        return new Factory(path, initial, integers.size() > 2 && integer(integers, 2) == 1);
    }
    /** ACT1 scrolling scenery (0x56DBC0 / 0x578AF0), plus the verified sea-train scroll object. */
    // Moving panoramic backgrounds declare the horizontal stride and vertical cycle.
    static int sceneryCycle(String text)throws IOException{
        boolean backdrop=false;
        for(var section:ResourceScript.sections(text)){
            if(section.tag().equals("layer")&&!section.values().isEmpty())
                backdrop=java.util.Set.of("distantback","middleback").contains(GameScript.flag(section.values().get(0)));
            if(backdrop&&section.tag().equals("int data")&&section.values().size()==2){
                int dx=GameScript.integer(section.values().get(0),0),dy=GameScript.integer(section.values().get(1),0);
                if(dx>=64&&dx<=16384&&dy>=64&&dy<=16384)return dy;
            }
        }
        return 0;
    }
    public static int sceneryPeriod(String text, int id) throws IOException {
        if ((id < 333 || id > 337) && id != 723 && sceneryCycle(text)==0) return 0;
        for (var section : ResourceScript.sections(text)) if (section.tag().equals("int data")) {
            int period = integer(section.values(), 0);
            if (period < 0 || period > 1_000_000) throw new IOException("背景平铺间距超出范围");
            return period;
        }
        return 0;
    }
    static int integer(List<String> fields, int index) throws IOException {
        try { return Integer.parseInt(fields.get(index)); }
        catch (NumberFormatException | IndexOutOfBoundsException failure) { throw new IOException("需要整数参数"); }
    }
    private static double number(List<String> fields, int index) throws IOException {
        try {
            double value = Double.parseDouble(fields.get(index));
            if (!Double.isFinite(value) || Math.abs(value) > 1_000_000) throw new IOException("实体坐标超出范围");
            return value;
        } catch (NumberFormatException | IndexOutOfBoundsException failure) { throw new IOException("需要坐标参数"); }
    }
    public record Spawn(Kind kind, int id, double x, double y, double z, boolean mirrored, boolean conditional,
                        boolean special, int line, SceneSource source) {
        public Spawn(Kind kind,int id,double x,double y,double z,boolean mirrored,boolean conditional,boolean special,int line) {
            this(kind,id,x,y,z,mirrored,conditional,special,line,null);
        }
        public String label() { return kind.label() + " #" + id; }
    }
    public record Layout(List<Spawn> spawns, List<String> warnings) {}
    public record Definition(String idle, String layer, List<String> equipment, List<String> effects, double width, double depth, int pass, String action) {}
    public record Motion(String path, int layer) {}
    public record Part(String idle, int layer, String slot, List<Integer> variation, List<Motion> motions, List<Integer> hidden) {}
    public record Factory(String path, long initialTime, boolean fillMap) {}
}
