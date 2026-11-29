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
    static int integer(String input) throws IOException {
        try { return Integer.parseInt(input); }
        catch (NumberFormatException bad) { throw new IOException("请输入 32 位整数"); }
    }
    static String literal(SourceDocument.Token token, String value, boolean binary) throws IOException {
        if (token.kind() == SourceDocument.Kind.STRING) {
            if (value.chars().anyMatch(Character::isISOControl)) throw new IOException("请输入单行参数");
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
