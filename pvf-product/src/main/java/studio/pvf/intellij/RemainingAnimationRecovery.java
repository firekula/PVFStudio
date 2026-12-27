package studio.pvf.intellij;

import studio.pvf.workspace.BinaryAniCodec;
import studio.pvf.workspace.PvfWorkspace;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.Locale;

/** A complete same-path source is required before a damaged animation copy can be replaced. */
final class RemainingAnimationRecovery {
    private RemainingAnimationRecovery() {}
    static SiblingRecoveryAsset open(PvfWorkspace workspace,String path,byte[] original,Charset charset) throws IOException {
        String peer=canonicalSibling(path);
        if(peer.isEmpty() || !workspace.contains(peer))return null;
        return fromSibling(peer,original,workspace.readBytes(peer),charset);
    }
    static String canonicalSibling(String path) {
        String candidate=path.toLowerCase(Locale.ROOT);
        if(!BinaryAniCodec.isVariant(candidate))return "";
        while(candidate.endsWith("(copy)") || candidate.endsWith("(diff)"))candidate=candidate.substring(0,candidate.length()-6);
        return candidate.endsWith(".ani")?candidate:"";
    }
    static SiblingRecoveryAsset fromSibling(String path,byte[] broken,byte[] donor,Charset charset) {
        if(!BinaryAniCodec.isBinary(path,donor))return null;
        try {
            var frames=AnimationDesignPanel.read(BinaryAniCodec.decode(donor,charset)).frames();
            if(frames.isEmpty())return null;
            return new SiblingRecoveryAsset("animation-recovery","动画副本恢复",path,broken,donor,
                    "原件帧数",Integer.toString(frames.size()),"副本无法解码。可将已校验的同包原件完整写入副本路径。");
        } catch(IOException malformed) {return null;}
    }
}
