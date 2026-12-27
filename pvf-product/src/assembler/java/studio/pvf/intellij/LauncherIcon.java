package studio.pvf.intellij;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import javax.swing.UIManager;

/** Pack the same vector mark as the Swing frame into a multi-size Windows icon. */
public final class LauncherIcon {
    public static void main(String[] args)throws IOException{
        UIManager.put("Panel.background",new Color(0x171c22));
        var images=StudioArt.windowIcons();
        var index=ByteBuffer.allocate(6+16*images.size()).order(ByteOrder.LITTLE_ENDIAN);
        index.putShort((short)0).putShort((short)1).putShort((short)images.size());
        var data=new ByteArrayOutputStream();
        for(var image:images){
            int size=image.getWidth(null);
            int start=data.size();
            if(!ImageIO.write((BufferedImage)image,"png",data))throw new IOException("PNG encoder missing");
            // ICO encodes a 256-pixel edge as zero.
            index.put((byte)size).put((byte)size).putShort((short)0).putShort((short)1).putShort((short)32);
            index.putInt(data.size()-start).putInt(index.capacity()+start);
        }
        Path file=Path.of(args[0]);
        Files.createDirectories(file.getParent());
        try(var out=Files.newOutputStream(file)){
            out.write(index.array());data.writeTo(out);
        }
    }
}
