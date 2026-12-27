package studio.pvf.intellij;

import studio.pvf.workspace.NativeAttachmentCodec;
import studio.pvf.workspace.PvfWorkspace;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** The known failed text conversions can be replaced with a checked same-package tool image. */
final class RemainingExecutableRecovery {
    static final String PEER="equipment/character/mage/equipmentaniadder.exe";
    private static final String DONOR_SHA="2ae023d4e01f8cd9361c050efe454f07d59451b9fdc7def0ea1ae748bd8d2611";
    private static final Map<String,String> DAMAGED=Map.of(
            "equipment/character/thief/equipmentaniadder.exe","6957a9a8248a1c21084d226fb4f7701774bbf752f8a2c663219c2fd5ee9e07cf",
            "equipment/character/fighter/equipmentaniadder.exe","db41ea5bd5452d6ca7671f1a737413026c686f589801b9365162e03975f70387");
    private RemainingExecutableRecovery(){}
    static boolean candidate(String path){return DAMAGED.containsKey(path);}
    static SiblingRecoveryAsset open(PvfWorkspace workspace,String path,byte[] broken)throws IOException {
        if(!candidate(path)||!workspace.contains(PEER))return null;
        return fromSibling(path,broken,workspace.readBytes(PEER));
    }
    static SiblingRecoveryAsset fromSibling(String path,byte[] broken,byte[] peer) {
        if(!candidate(path)||!DAMAGED.get(path).equals(RemainingPayloadRepair.digest(broken))
                ||!DONOR_SHA.equals(RemainingPayloadRepair.digest(peer))||!NativeAttachmentCodec.matches(PEER,peer))return null;
        try{
            var doc=AttachmentDocument.parse("executable",NativeAttachmentCodec.decode(PEER,peer,StandardCharsets.US_ASCII));
            String arch=doc.rows().stream().filter(r->r.label().equals("体系结构")).map(AttachmentDocument.Row::display).findFirst().orElse("");
            if(arch.isEmpty()||doc.rows().stream().noneMatch(r->r.label().equals("映像次版本")))return null;
            return new SiblingRecoveryAsset("executable-recovery","工具附件恢复",PEER,broken,peer,
                    "原件 PE 架构",arch,"原始载荷无法解析为完整 PE。可将已核对的同包工具附件写入此路径。");
        }catch(IOException invalid){return null;}
    }
}
