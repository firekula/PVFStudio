package studio.pvf.sceneedit;

import studio.pvf.sceneedit.SourceDocument.Token;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Native cash-shop sections. Only records whose field and string boundaries are verified become editable. */
public final class CashShopDocument {
    private static final Set<String> STOCK = Set.of("avatar", "coin", "item", "premium", "creature", "package",
            "material", "recoveryitem", "visual", "avatar coin");
    private static final Set<String> RULES = Set.of("gift disallowance", "cart disallowance", "max gift count",
            "cerapoint disallowance", "not stackable buy", "gift only");

    public record Row(String section, List<Token> tokens) {
        public Row { tokens = List.copyOf(tokens); }
        public int priceIndex() { return family(section).equals("avatar") ? -1 : section.equals("package") ? 4 : 5; }
        public int labelIndex() { return family(section).equals("avatar") ? -1 : priceIndex() + 1; }
        public int quantityIndex() { return section.equals("package") ? -1 : 2; }
        public String fieldName(int index) {
            if (index == 0) return "商品号";
            if (index == 1) return "物品编号";
            if (index == quantityIndex()) return family(section).equals("avatar") ? "装扮属性" : "数量";
            if (index == priceIndex()) return "售价";
            if (index == labelIndex()) return "商品名称";
            if (labelIndex() >= 0 && index == labelIndex() + 1) return "贴纸标记";
            return "原始整数 " + (index + 1);
        }
        public int commodity() { return Integer.parseInt(tokens.get(0).raw()); }
    }

    public record Rule(String section, Token token) { }

    private final SourceDocument source;
    private final boolean binary;
    private final List<Row> rows;
    private final List<Rule> rules;
    private final List<String> notes;
    private final Map<Integer,Integer> last = new HashMap<>();

    private CashShopDocument(SourceDocument source, boolean binary, List<Row> rows, List<Rule> rules, List<String> notes) {
        this.source = source;
        this.binary = binary;
        this.rows = List.copyOf(rows);
        this.rules = List.copyOf(rules);
        this.notes = List.copyOf(notes);
        for (int i = 0; i < rows.size(); i++) {
            int number = rows.get(i).commodity();
            if (number > 0) last.put(number, i);
        }
    }

    public static CashShopDocument parse(String text, boolean binary) throws IOException {
        var source = SourceDocument.parse(text);
        if (!source.diagnostics().isEmpty()) throw new IOException(source.diagnostics().get(0).message());
        var rows = new ArrayList<Row>();
        var rules = new ArrayList<Rule>();
        var notes = new ArrayList<String>();
        var sections = source.sections();
        for (int s = 0; s < sections.size(); s++) {
            var section = sections.get(s);
            String name = section.tag();
            if (name.startsWith("/") || section.values().isEmpty()) continue;
            if (!STOCK.contains(family(name)) && !RULES.contains(name)) {
                notes.add("[" + name + "] 保留原区段");
                continue;
            }
            if (!name.equals("max gift count") && (s + 1 >= sections.size() || !sections.get(s + 1).tag().equals("/" + name))) {
                notes.add("[" + name + "] 缺少相邻的结束标签");
                continue;
            }
            var tokens = section.values();
            if (RULES.contains(name)) {
                if (name.equals("max gift count") && tokens.size() != 1 || !tokens.stream().allMatch(CashShopDocument::integer)) {
                    notes.add("[" + name + "] 规则结构待核对");
                } else for (var token : tokens) rules.add(new Rule(name, token));
            } else if (binary) {
                int width = packedWidth(family(name), tokens);
                if (width == 0) notes.add("[" + name + "] 二进制记录边界待核对");
                else for (int i = 0; i < tokens.size(); i += width)
                    rows.add(new Row(name, tokens.subList(i, i + width)));
            } else {
                int skipped = 0, start = 0;
                for (int i = 1; i <= tokens.size(); i++) {
                    if (i < tokens.size() && !lineBreak(text, tokens.get(i - 1), tokens.get(i))) continue;
                    var record = tokens.subList(start, i);
                    if (valid(family(name), record)) rows.add(new Row(name, record));
                    else skipped++;
                    start = i;
                }
                if (skipped > 0) notes.add("[" + name + "] 有 " + skipped + " 行结构待核对");
            }
        }
        return new CashShopDocument(source, binary, rows, rules, notes);
    }

    private static boolean lineBreak(String source, Token previous, Token next) {
        for (int i = previous.range().end(); i < next.range().start(); i++)
            if (source.charAt(i) == '\n' || source.charAt(i) == '\r') return true;
        return false;
    }
    private static String family(String section){
        return switch(section){
            case "national item","national coin","national creature","national avatar" -> section.substring(9);
            default -> section;
        };
    }

    public boolean acceptsFirstItem() { return rows.isEmpty() && notes.isEmpty(); }
    public ScriptEdit firstItem(boolean regional,int commodity,String itemValue)throws IOException {
        int item=parseNumber(itemValue);
        if(!acceptsFirstItem() || commodity<=0 || item<=0)throw new IOException("商品号与物品编号须为正整数");
        String tag=regional?"national item":"item",nl=source.newline(),text=source.text();
        String row=commodity+" "+item+" 1 0 0 0 `` 0 0"+nl;
        var sections=source.sections();
        for(int i=0;i<sections.size();i++)if(sections.get(i).tag().equals(tag)){
            if(!sections.get(i).values().isEmpty() || i+1>=sections.size() || !sections.get(i+1).tag().equals("/"+tag))
                throw new IOException("原有货架边界不完整");
            int pos=sections.get(i+1).heading().range().start();
            return insertItem(pos,row);
        }
        return insertItem(text.length(),"["+tag+"]"+nl+row+"[/"+tag+"]"+nl);
    }
    private ScriptEdit insertItem(int pos,String row)throws IOException{
        String text=source.text();
        if(pos>0 && text.charAt(pos-1)!='\n' && text.charAt(pos-1)!='\r')row=source.newline()+row;
        return source.replace("创建首条商城商品",new SourceDocument.Range(pos,pos),row);
    }

    private static int packedWidth(String name, List<Token> tokens) {
        int[] candidates = switch (name) {
            case "avatar" -> new int[]{6};
            case "package" -> new int[]{10};
            case "coin" -> new int[]{8, 9};
            default -> new int[]{9};
        };
        for (int width : candidates) {
            if (tokens.size() % width != 0) continue;
            boolean ok = true;
            for (int i = 0; i < tokens.size() && ok; i += width) ok = valid(name, tokens.subList(i, i + width));
            if (ok) return width;
        }
        return 0;
    }

    private static boolean valid(String section, List<Token> row) {
        int size = row.size();
        boolean avatar = section.equals("avatar"), pack = section.equals("package");
        if (avatar ? size != 6 : pack ? size != 10 : size != 9 && !(section.equals("coin") && size == 8))
            return false;
        int label = avatar ? -1 : pack ? 5 : 6;
        for (int i = 0; i < size; i++) {
            if (i == label) {
                if (row.get(i).kind() != SourceDocument.Kind.STRING || !row.get(i).raw().startsWith("`")) return false;
            } else if (!integer(row.get(i))) return false;
        }
        return true;
    }

    private static boolean integer(Token token) {
        try { Integer.parseInt(token.raw()); return true; }
        catch (NumberFormatException invalid) { return false; }
    }

    public List<Row> rows() { return rows; }
    public List<Rule> rules() { return rules; }
    public List<String> notes() { return notes; }
    public boolean lastCandidate(int row) { return last.getOrDefault(rows.get(row).commodity(), -1) == row; }

    public String value(int rowIndex, int nativeIndex) {
        if (nativeIndex < 0) return "";
        var row = rows.get(rowIndex);
        var token = row.tokens().get(nativeIndex);
        if (nativeIndex != row.labelIndex()) return token.raw();
        String value = token.value();
        if (!binary || !value.contains("\\")) return value;
        var decoded = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length()) {
                c = switch (value.charAt(++i)) {
                    case 'r' -> '\r'; case 'n' -> '\n'; case 't' -> '\t'; case '0' -> '\0';
                    default -> value.charAt(i);
                };
            }
            decoded.append(c);
        }
        return decoded.toString();
    }

    public ScriptEdit change(int rowIndex, int nativeIndex, String value) throws IOException {
        var row = rows.get(rowIndex);
        String encoded;
        if (nativeIndex == row.labelIndex() && nativeIndex >= 0) {
            if (value.indexOf('\0') >= 0 || value.contains("\r") || value.contains("\n"))
                throw new IOException("商品名称应为单行文本。");
            if (!binary && value.indexOf('`') >= 0) throw new IOException("商品名称含有原生分隔符。");
            encoded = "`" + (binary ? value.replace("\\","\\\\").replace("`","\\`").replace("\t","\\t") : value) + "`";
        } else {
            int number = parseNumber(value);
            if (nativeIndex == 0 && number <= 0 && !(family(row.section()).equals("avatar") && number == -1))
                throw new IOException("请输入正商品号，装扮续行可使用原生 -1。");
            if (nativeIndex == 1 && number <= 0) throw new IOException("物品编号必须为正数。");
            if ((nativeIndex == row.quantityIndex() || nativeIndex == row.priceIndex()) && number < 0)
                throw new IOException("数量、属性与售价必须为非负整数。");
            encoded = Integer.toString(number);
        }
        return source.replace("修改商城" + row.fieldName(nativeIndex), row.tokens().get(nativeIndex).range(), encoded);
    }

    public ScriptEdit changeRule(int index, String value) throws IOException {
        var rule = rules.get(index);
        int number = parseNumber(value);
        if (number < 0 || rule.section().equals("max gift count") && number > 255)
            throw new IOException("商品限制参数超出允许范围。");
        return source.replace("修改商城限制", rule.token().range(), Integer.toString(number));
    }

    private static int parseNumber(String value) throws IOException {
        try { return Integer.parseInt(value.strip()); }
        catch (NumberFormatException invalid) { throw new IOException("请输入 32 位整数。"); }
    }
}
