package studio.pvf.intellij;

import studio.pvf.core.PvfArchive;
import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Section;
import studio.pvf.sceneedit.SourceDocument.Token;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

/** Field positions and native token kinds are retained independently of rendered item tooltips. */
record ScriptPropertyDocument(SourceDocument source, boolean binary, String kind, List<Cell> cells, List<String> unhandled) {
    enum Kind { INT, NONNEG, POSITIVE, RESULT_ID, SKILL_ID, SKILL_LEVEL, FLOAT, TEXT, PATH, ANI, AI_PATH, ENUM, LINK, OP, NATIVE }
    record Spec(String label, Kind kind, String owner) {
        Spec(String label,Kind kind) { this(label,kind,""); }
    }
    record Cell(String group, String label, String value, Spec spec, Token token) {}
    private static final Pattern INTEGER = Pattern.compile("[+-]?[0-9]+");
    private static final Pattern REFERENCE = Pattern.compile("<[0-9]+::[^\\s<>]+>");
    private static final Pattern ENUM = Pattern.compile("\\[[^\\[\\]\\p{Cntrl}]+\\]");
    static Spec field(String label, Kind kind) { return new Spec(label,kind); }

    record Format(String kind, java.util.function.Function<Section,List<Cell>> read,
                  java.util.function.Predicate<Section> structural) {
        Format(String kind, java.util.function.Function<Section,List<Cell>> read) { this(kind,read,s->false); }
    }
    interface Family { Format select(List<Section> flat, boolean binary); }
    boolean avatar() { return kind.equals("avatar"); }

    static ScriptPropertyDocument parse(String text, boolean binary, Family family) throws IOException {
        return parse(text,binary,family,false);
    }
    // Shipped actor and skill scripts include stray or misspelled closing tags. Preserve those
    // exact tokens while still editing complete fields in the surrounding sections.
    static ScriptPropertyDocument parse(String text, boolean binary, Family family,boolean preserveOrphanEnds) throws IOException {
        SourceDocument source = SourceDocument.parse(text);
        if (!source.diagnostics().isEmpty()) throw new IOException(source.diagnostics().getFirst().message());
        var cells = new ArrayList<Cell>();
        var unhandled = new LinkedHashSet<String>();
        var sections = source.sections();
        var ends = closingSections(sections);
        var flat = new ArrayList<Section>();
        for (int i=0; i<sections.size(); i++) {
            var section = sections.get(i);
            String tag = section.tag();
            if (tag.startsWith("/") && preserveOrphanEnds) { unhandled.add(tag);continue; }
            if (tag.startsWith("/")) throw new IOException("缺少开始标签 [" + tag.substring(1) + "]");
            int end = ends.getOrDefault(i, i);
            if ((tag.equals("if") || tag.equals("then") || tag.equals("avatar select ability")) && end == i)
                throw new IOException("缺少结束标签 [/" + tag + "]");
            // An unknown nested block can contain familiar tag names with unrelated meanings.
            if (end == i || end == i+1) flat.add(section);
            else unhandled.add(tag);
            i = end;
        }
        var format = family.select(List.copyOf(flat), binary);
        for (var section : flat) {
            var fields = format.read().apply(section);
            if (fields.isEmpty() && !format.structural().test(section)) unhandled.add(section.tag());
            else cells.addAll(fields);
        }
        return new ScriptPropertyDocument(source,binary,format.kind(),List.copyOf(cells),List.copyOf(unhandled));
    }

    private static Map<Integer,Integer> closingSections(List<Section> sections) {
        Map<String,Deque<Integer>> opened = new HashMap<>();
        Map<Integer,Integer> closed = new HashMap<>();
        for (int i=0;i<sections.size();i++) {
            String tag=sections.get(i).tag();
            if (!tag.startsWith("/")) opened.computeIfAbsent(tag,k->new ArrayDeque<>()).push(i);
            else {
                var stack=opened.get(tag.substring(1));
                if (stack!=null && !stack.isEmpty()) closed.put(stack.pop(),i);
            }
        }
        return closed;
    }

    static List<Cell> map(Section section, boolean binary, String group, List<Spec> specs) {
        var tokens = section.values();
        if (specs.size() != tokens.size()) return List.of();
        var cells = new ArrayList<Cell>(specs.size());
        for (int i=0;i<tokens.size();i++) {
            Spec spec=specs.get(i);
            if (spec == null) continue;
            Token token=tokens.get(i);
            boolean quoted=token.kind()==SourceDocument.Kind.STRING;
            if (needsQuotes(spec.kind()) != quoted) return List.of();
            try {
                String value = quoted && binary ? decodeLiteral(token.value()) : token.value();
                if (spec.kind()==Kind.FLOAT && binary) {
                    if (!value.endsWith("f")) return List.of();
                    value=value.substring(0,value.length()-1);
                }
                validate(spec,value);
                cells.add(new Cell(group,spec.label(),value,spec,token));
            } catch (IOException invalid) { return List.of(); }
        }
        return cells;
    }
    private static boolean needsQuotes(Kind kind) {
        return switch (kind) { case ENUM, OP, PATH, ANI, AI_PATH, TEXT -> true; default -> false; };
    }
    private static void validate(Spec spec, String value) throws IOException {
        Kind kind=spec.kind();
        if (value.chars().anyMatch(Character::isISOControl))
            throw new IOException("该单行字段不能包含控制字符");
        switch (kind) {
            case INT, NONNEG, POSITIVE, RESULT_ID, SKILL_ID, SKILL_LEVEL -> {
                if (!INTEGER.matcher(value).matches()) throw new IOException("请输入整数");
                try {
                    int n=Integer.parseInt(value);
                    boolean valid = switch (kind) {
                        case NONNEG -> n >= 0;
                        case POSITIVE -> n > 0;
                        case RESULT_ID -> n > 0 && n <= 65535;
                        case SKILL_ID, SKILL_LEVEL -> n > 0 && n <= 255;
                        default -> true;
                    };
                    if (!valid) throw new IOException("数值超出该字段的范围");
                } catch (NumberFormatException bad) { throw new IOException("整数超出范围"); }
            }
            case FLOAT -> {
                if (!value.matches("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?"))
                    throw new IOException("请输入有限小数");
                try { if (!Float.isFinite(Float.parseFloat(value))) throw new NumberFormatException(); }
                catch (NumberFormatException invalid) { throw new IOException("浮点数超出范围"); }
            }
            case PATH -> PvfArchive.normalizePath(value);
            case ANI, AI_PATH -> {
                String link=value.replace('\\','/');
                String suffix=kind==Kind.ANI?".ani":".ai";
                if(link.startsWith("/") || !link.toLowerCase(Locale.ROOT).endsWith(suffix))
                    throw new IOException("请选择相对于当前资源的 "+suffix+" 路径");
                var parent=new ArrayList<>(Arrays.asList(spec.owner().replace('\\','/').split("/")));
                parent.removeLast();
                for(String part:link.split("/",-1)) {
                    if(part.equals("..")) {
                        if(parent.isEmpty()) throw new IOException("引用越过了 PVF 根目录");
                        parent.removeLast();
                    } else if(!part.equals(".")) parent.add(part);
                }
                PvfArchive.normalizePath(String.join("/",parent));
            }
            case ENUM -> { if (!ENUM.matcher(value).matches()) throw new IOException("类型值需要方括号"); }
            case LINK -> { if (!REFERENCE.matcher(value).matches()) throw new IOException("引用格式为 <表编号::文本键>"); }
            case OP -> { if (!Set.of("+","-","*","/","%").contains(value)) throw new IOException("未识别的运算符"); }
            case TEXT -> { /* An empty native string is valid. */ }
        }
    }
    private static String decodeLiteral(String raw) throws IOException {
        if (!raw.contains("\\")) return raw;
        var result = new StringBuilder(raw.length());
        for (int i=0;i<raw.length();i++) {
            char c=raw.charAt(i);
            if (c=='\\') {
                if (++i==raw.length()) throw new IOException("字符串转义不完整");
                c=raw.charAt(i);
                if (c!='\\' && c!='`') throw new IOException("该单行字段含未知转义或控制符");
            }
            result.append(c);
        }
        return result.toString();
    }
    ScriptPropertyDocument withNativeFields() throws IOException {
        var covered=new HashSet<SourceDocument.Range>();
        for(var cell:cells)covered.add(cell.token().range());
        var extended=new ArrayList<>(cells);
        var sections=source.sections().iterator();
        String group="文件头";
        String localized=null;
        int ordinal=0;
        for(var token:source.tokens()){
            if(token.kind()==SourceDocument.Kind.TAG){
                var section=sections.next();
                group=section.heading().raw()+" · "+(section.occurrence()+1);
                var values=section.values();
                localized=binary && Set.of("recipe","consumable","equip","avatar").contains(kind)
                        && values.size()==2 && values.getFirst().raw().matches("@9\\(\\d+\\)") && values.get(1).raw().matches("@10\\(\\d+\\)")
                        ? EquipmentDocument.TEXT_FIELDS.get(section.tag()):null;
                ordinal=0;
                continue;
            }
            ordinal++;
            if(covered.contains(token.range()) || !source.safe(token.range()))continue;
            String label=group+" / "+ordinal;
            if(localized!=null)label=localized+(ordinal==1?" · 文本表":"引用");
            extended.add(new Cell(localized==null?"原生字段":(kind.equals("equip")||kind.equals("avatar")?"装备信息":"物品信息"),label,
                    NativeField.scalarValue(token,binary),field(label,Kind.NATIVE),token));
        }
        return new ScriptPropertyDocument(source,binary,kind,List.copyOf(extended),unhandled);
    }
    ScriptEdit edit(int row, String value) throws IOException {
        var cell = cells.get(row);
        if(cell.spec().kind()==Kind.NATIVE)return source.replace("修改"+cell.label(),cell.token().range(),NativeField.scalarLiteral(cell.token(),value,binary));
        validate(cell.spec(),value);
        if (binary && cell.spec().kind()==Kind.FLOAT) value+="f";
        var range=cell.token().range();
        if (needsQuotes(cell.spec().kind())) {
            char quote=cell.token().raw().charAt(0);
            if (binary) value=value.replace("\\","\\\\").replace("`","\\`");
            else if (value.indexOf(quote)>=0 || trailingOddBackslash(value))
                throw new IOException("当前格式无法保留这段字符串的引号边界");
            range=new SourceDocument.Range(range.start()+1,range.end()-1);
        }
        return source.replace("修改" + cell.label(),range,value);
    }
    private static boolean trailingOddBackslash(String value) {
        int n=0;
        for (int i=value.length()-1; i>=0 && value.charAt(i)=='\\'; i--) n++;
        return n%2!=0;
    }
}
