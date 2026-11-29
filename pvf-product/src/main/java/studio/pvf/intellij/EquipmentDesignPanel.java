package studio.pvf.intellij;

import java.io.IOException;
import java.util.Locale;

final class EquipmentDesignPanel extends PropertySheetPanel {
    static String kind(String path) {
        String normalized=path.replace('\\','/').toLowerCase(Locale.ROOT);
        if (!normalized.endsWith(".equ")) return "";
        return normalized.contains("/avatar/") ? "avatar" : "equip";
    }

    EquipmentDesignPanel(String path, Apply apply, boolean binaryScript) {
        super(kind(path),apply,binaryScript);
    }
    @Override ScriptPropertyDocument parse(String text) throws IOException { return EquipmentDocument.parse(text,binary).withNativeFields(); }
}
