package studio.pvf.intellij;

import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.workspace.BinaryScriptCodec;
import java.io.IOException;

final class NativeField {
    private NativeField() {}
    static String display(SourceDocument.Token token, boolean binary) throws IOException {
        return binary && token.kind() == SourceDocument.Kind.STRING
                ? BinaryScriptCodec.unquote(token.raw()) : token.value();
    }
    static final java.util.regex.Pattern TYPED_WORD=java.util.regex.Pattern.compile("@(\\d+)\\((-?\\d+)\\)");
    static String scalarValue(SourceDocument.Token token,boolean binary)throws IOException {
        if(token.kind()==SourceDocument.Kind.STRING)return display(token,binary);
        var word=TYPED_WORD.matcher(token.raw());
        return binary && word.matches()?word.group(2):token.raw();
    }
    static String scalarLiteral(SourceDocument.Token token,String next,boolean binary)throws IOException {
        String raw=token.raw();
        var word=TYPED_WORD.matcher(raw);
        String encoded;
        if(binary && word.matches())encoded="@"+word.group(1)+"("+NativeField.integer(next)+")";
        else if(token.kind()==SourceDocument.Kind.STRING && binary)encoded=BinaryScriptCodec.quote(next);
        else if(token.kind()==SourceDocument.Kind.STRING ||
                raw.matches("[+-]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?[fF]?")){
            String value=next;
            if(token.kind()!=SourceDocument.Kind.STRING && (raw.endsWith("f")||raw.endsWith("F")))value=next.replaceFirst("[fF]$","");
            encoded=NativeField.literal(token,value,binary);
        }
        else {
            if(binary || next.isBlank() || next.contains("//") || next.contains("/*") || next.contains("#") ||
                    next.chars().anyMatch(c->Character.isWhitespace(c)||Character.isISOControl(c)||c=='['||c==']'||c==34||c==96))
                throw new IOException("请输入同一类型的原生单值");
            encoded=next;
        }
        return encoded;
    }
    static int integer(String input) throws IOException {
        try { return Integer.parseInt(input); }
        catch (NumberFormatException bad) { throw new IOException("请输入 32 位整数"); }
    }
    static String literal(SourceDocument.Token token, String value, boolean binary) throws IOException {
        if (token.kind() == SourceDocument.Kind.STRING) {
            if (value.chars().anyMatch(c->Character.isISOControl(c) && c!='\r' && c!='\n' && c!='\t')) throw new IOException("文本含有无法表示的控制字符");
            if (binary) return BinaryScriptCodec.quote(value);
            char delimiter = token.raw().charAt(0);
            if (value.indexOf(delimiter) >= 0) throw new IOException("字符串包含原生分隔符");
            String raw = delimiter + value + delimiter;
            if (!SourceDocument.parse(raw).diagnostics().isEmpty()) throw new IOException("引号边界不完整");
            return raw;
        }
        if (token.raw().matches("[+-]?\\d+")) return Integer.toString(integer(value));
        if (!token.raw().matches("[+-]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][+-]?\\d+)?[fF]?")
                || !value.matches("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?")
                || !Float.isFinite(Float.parseFloat(value))) throw new IOException("请输入有限数值");
        return value + (token.raw().endsWith("f") ? "f" : token.raw().endsWith("F") ? "F" : "");
    }
}
