package studio.pvf.preview;

import java.util.Objects;

/** The original ANI and zero-based source frame which produced one layer in a rendered pose. */
public record AnimationLayer(String key, String label, String path, int frameIndex) {
    public AnimationLayer {
        Objects.requireNonNull(key);
        Objects.requireNonNull(label);
        Objects.requireNonNull(path);
        if(path.isBlank() || frameIndex<0)throw new IllegalArgumentException("Missing ANI source frame");
    }
    @Override public String toString() {
        return label+" · "+path.substring(path.lastIndexOf('/')+1)+" · 第 "+(frameIndex+1)+" 帧";
    }
}
