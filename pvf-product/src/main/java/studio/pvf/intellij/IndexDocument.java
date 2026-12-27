package studio.pvf.intellij;

import studio.pvf.core.PvfArchive;
import studio.pvf.sceneedit.ScriptEdit;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Positions refer to the editor's exact text, including every separator and repeated key. */
record IndexDocument(String text, boolean strings, boolean binary, List<Row> rows) {
    record Row(String key, String value, int keyStart, int keyEnd, int valueStart, int valueEnd, int line) {}
    private static final Pattern LINE = Pattern.compile("[^\\r\\n]*(?:\\r\\n|\\r|\\n|\\z)");
    private static final Pattern TEXT_PAIR = Pattern.compile(
            "[ \\t]*([0-9]+)[ \\t]+`([^`\\r\\n]*)`[ \\t]*(?://.*)?");
    private static final Pattern BINARY_PAIR = Pattern.compile(
            "[ \\t]*([0-9]+)[ \\t]+`((?:[^`\\\\]++|\\\\.)*+)`(?=[ \\t]|$)");
    private static final Pattern RANGE_COMMENT=Pattern.compile("/\\s+\\d+\\s*~\\s*\\d+\\s*:.*");
    private static final Pattern UNSAFE_LINE = Pattern.compile("[\\x00\\r\\n\\x0b\\f\\x85\\u2028\\u2029]");

    static IndexDocument parse(String kind, String text, boolean binary) throws IOException {
        boolean strings = kind.equals("strings");
        if (binary && strings) throw new IOException("此本地化表是二进制脚本，无法按键与译文解析");
        List<Row> rows = new ArrayList<>();
        Matcher lines = LINE.matcher(text);
        int number = 0;
        boolean blockComment=false;
        while (lines.find() && lines.start() < text.length()) {
            number++;
            int start = lines.start(), end = lines.end();
            while (end > start && (text.charAt(end - 1) == '\r' || text.charAt(end - 1) == '\n')) end--;
            if (start == 0 && end > 0 && text.charAt(0) == '\uFEFF') start++;
            String line = text.substring(start, end), trimmed = line.strip();
            if(!strings && !binary){
                if(blockComment){
                    int close=line.indexOf("*/");
                    if(close<0)continue;
                    blockComment=false;start+=close+2;line=text.substring(start,end);trimmed=line.strip();
                }
                while(trimmed.startsWith("/*")){
                    int close=line.indexOf("*/",line.indexOf("/*")+2);
                    if(close<0){blockComment=true;break;}
                    start+=close+2;line=text.substring(start,end);trimmed=line.strip();
                }
                if(blockComment || trimmed.startsWith("/")&&RANGE_COMMENT.matcher(trimmed).matches())continue;
            }
            if (trimmed.isEmpty() || trimmed.startsWith("//") || (!strings && trimmed.equals("#PVF_File"))) continue;
            try {
                if (strings) {
                    int split = line.indexOf('>');
                    if (split < 1) {
                        rows.add(new Row("原文行",line,-1,-1,start,end,number));continue;
                    }
                    String key = line.substring(0, split).trim();
                    checkKey(key);
                    int keyStart = start + line.indexOf(key);
                    rows.add(new Row(key, line.substring(split + 1), keyStart, keyStart + key.length(),
                            start + split + 1, end, number));
                } else if (binary) {
                    Matcher pair = BINARY_PAIR.matcher(line);
                    int offset = 0;
                    while (offset < line.length()) {
                        pair.region(offset, line.length());
                        if (!pair.lookingAt()) {
                            if (line.substring(offset).isBlank()) break;
                            throw new IOException("需要交替出现整数 ID 与路径字符串");
                        }
                        rows.add(indexRow(pair, start, number, true));
                        offset = pair.end();
                    }
                } else {
                    Matcher pair = TEXT_PAIR.matcher(line);
                    if (!pair.matches()) throw new IOException("需要一组整数 ID 与反引号路径");
                    rows.add(indexRow(pair, start, number, false));
                }
            } catch (IOException invalid) {
                throw new IOException("第 " + number + " 行：" + invalid.getMessage(), invalid);
            }
        }
        if(strings && !rows.isEmpty() && rows.stream().allMatch(row->row.keyStart()<0))
            throw new IOException("需要“键>译文”");
        if(blockComment)throw new IOException("块注释尚未结束");
        return new IndexDocument(text, strings, binary, List.copyOf(rows));
    }

    private static Row indexRow(Matcher pair, int offset, int number, boolean binary) throws IOException {
        String key = pair.group(1), raw = pair.group(2);
        checkId(key);
        String value = binary ? decodePath(raw) : raw;
        checkMappingValue(value, binary);
        return new Row(key, value, offset + pair.start(1), offset + pair.end(1),
                offset + pair.start(2), offset + pair.end(2), number);
    }

    private static String decodePath(String raw) throws IOException {
        if (!raw.contains("\\")) return raw;
        StringBuilder path = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\\') {
                if (++i == raw.length()) throw new IOException("路径转义不完整");
                c = raw.charAt(i);
                if (c != '\\' && c != '`') throw new IOException("路径中含控制字符或未知转义");
            }
            path.append(c);
        }
        return path.toString();
    }
    private static void checkId(String value) throws IOException {
        if (value.isEmpty() || !value.chars().allMatch(c -> c >= '0' && c <= '9'))
            throw new IOException("编号须为非负十进制整数");
        try { Integer.parseInt(value); }
        catch (NumberFormatException bad) { throw new IOException("编号超过整数范围"); }
    }
    private static void checkMappingValue(String value, boolean binary) throws IOException {
        if (value.chars().anyMatch(Character::isISOControl) || UNSAFE_LINE.matcher(value).find()
                || (!binary && value.indexOf('`') >= 0))
            throw new IOException("索引值含有当前格式无法表示的字符");
        if (reservedChoice(value)) {
            if (value.substring("RANDOM - ".length()).isBlank()) throw new IOException("随机地图指令需要单行说明");
            return;
        }
        PvfArchive.normalizePath(value);
        if (!value.contains("/") && !value.contains("\\") && !value.contains("."))
            throw new IOException("索引值缺少可识别的资源路径");
    }
    private static void checkKey(String key) throws IOException {
        if (key.isBlank() || !key.equals(key.strip()) || key.indexOf('>')>=0 || key.startsWith("//") || key.chars().anyMatch(Character::isISOControl))
            throw new IOException("键不可为空，也不能包含首尾空白、分隔符或注释前缀");
    }
    // The ACT1 map list includes a numbered RANDOM selector among real MAP references.
    private static boolean reservedChoice(String value) { return value.startsWith("RANDOM - "); }
    boolean editable(int row) { return row>=0 && row<rows.size(); }

    ScriptEdit firstMapping(String id,String path)throws IOException {
        if(!rows.isEmpty())throw new IOException("此文档已有记录");
        String nl=studio.pvf.sceneedit.SourceDocument.parse(text).newline();
        String sep=text.isEmpty()||text.endsWith("\r")||text.endsWith("\n")?"":nl;
        if(strings){
            checkKey(id);
            if(UNSAFE_LINE.matcher(path).find())throw new IOException("译文须保存在同一行");
            return new ScriptEdit("添加首条译文",text,List.of(new ScriptEdit.Replacement(text.length(),text.length(),"",sep+id+">"+path+nl)));
        }
        checkId(id);checkMappingValue(path,binary);
        String encoded=binary?studio.pvf.workspace.BinaryScriptCodec.quote(path):"`"+path+"`";
        return new ScriptEdit("添加地区资源映射",text,List.of(new ScriptEdit.Replacement(text.length(),text.length(),"",sep+id+"\t"+encoded+nl)));
    }

    ScriptEdit edit(int rowIndex, int column, String value) throws IOException {
        Row row = rows.get(rowIndex);
        int start, end;
        if (column == 0) {
            if(row.keyStart()<0)throw new IOException("原文行没有独立的键");
            if (strings) checkKey(value); else checkId(value);
            start = row.keyStart(); end = row.keyEnd();
        } else if (column == 1) {
            if (strings) {
                if (UNSAFE_LINE.matcher(value).find()) throw new IOException("译文须保存在同一行，换行可输入字面 \\n");
            } else {
                checkMappingValue(value, binary);
                if (binary) value = value.replace("\\", "\\\\").replace("`", "\\`");
            }
            start = row.valueStart(); end = row.valueEnd();
        } else throw new IOException("该列用于定位源码");
        String label = strings ? "修改本地化记录" : "修改资源索引";
        return new ScriptEdit(label, text, List.of(new ScriptEdit.Replacement(start, end, text.substring(start, end), value)));
    }
}
