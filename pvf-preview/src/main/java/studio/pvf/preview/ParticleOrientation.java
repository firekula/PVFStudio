package studio.pvf.preview;

import java.util.List;

/**
 * The PTL's launch basis and the ANI's local pose are separate. There is no skill, file
 * name or chapter in this decision. Local +X is the tail of a free particle, whereas
 * a flying passive object's facing axis is forward. A passive actor keeps its own pose.
 */
enum ParticleOrientation {
    FIXED, TRAIL, UP, DOWN, PROJECTILE;

    static boolean hasSpread(ParticleScript script) {
        return script.horizontalRange() > 0
                || (script.rangeType().equals("rectangle") && script.verticalRange() > 0);
    }

    static ParticleOrientation of(ParticleScript script) {
        var angles = script.angles();
        var axes = script.axes();
        boolean x = linear(axes.get(0)), y = linear(axes.get(1)), z = linear(axes.get(2));
        if (!x && !y && !z) return FIXED;
        boolean directed = hasSpread(script) || angles.x() != 0 || angles.y() != 0 || (y || z) && angles.z() != 0;
        if (script.passive()) {
            // Only axial projectiles have a defined local forward vector. Do not tilt actors,
            // thrown objects or multipart decorations according to their owner's motion.
            return directed && x && script.gravity() == 0 && axes.get(1).type().equals("stop")
                    && axes.get(2).type().equals("stop") ? PROJECTILE : FIXED;
        }
        if (!x && !y) {
            // A vertical launch is authored upright. Pure yaw around Z cannot tilt it.
            boolean lean = !axes.get(0).type().equals("stop") || !axes.get(1).type().equals("stop")
                    || angles.y() != 0 || angles.z() != 0
                    || (script.rangeType().equals("circle") ? script.horizontalRange() : script.verticalRange()) > 0;
            if (!lean) return FIXED;
            var axis = axes.get(2);
            return (axis.start() == 0 ? axis.end() : axis.start()) < 0 ? DOWN : UP;
        }
        // Random scaling is independent per linear axis, so an unrotated launch can
        // still produce a fan. A changing velocity ratio can bend a multi-axis path.
        boolean multiple = x && y || x && z || y && z;
        boolean divergent = multiple && (script.random() != 0 || script.term() > 0);
        return directed || divergent || script.gravity() != 0 ? TRAIL : FIXED;
    }

    private static boolean linear(ParticleScript.Axis axis) {
        return axis.type().equals("straight line") && (axis.start() != 0 || axis.end() != 0);
    }

    double angle(double dx, double dy) {
        if (this == FIXED || !Double.isFinite(dx) || !Double.isFinite(dy) || Math.hypot(dx, dy) < 1e-9) return 0;
        return switch (this) {
            case TRAIL -> Math.atan2(-dy, -dx);
            case UP -> Math.atan2(dx, -dy);
            case DOWN -> Math.atan2(-dx, dy);
            case PROJECTILE -> Math.atan2(dy, dx);
            case FIXED -> 0;
        };
    }

    static boolean expandingStrip(ResourceScript.Animation source) {
        var frames=source.frames();
        if(frames.size()!=2)return false;
        var a=frames.get(0);var b=frames.get(1);
        return a.interpolation() && b.delay()==0 && a.image().equals(b.image()) && a.index()==b.index()
                && Math.abs(a.scaleX())>10*Math.abs(a.scaleY()) && Math.abs(b.scaleY())>Math.abs(a.scaleY());
    }

    AnimationTimeline timeline(ParticleScript script, ResourceScript.Animation source) {
        var frames = source.frames();
        if (this == PROJECTILE && frames.size() == 1) {
            // Some single-pose bullets already encode the launch pitch in game coordinates.
            // The projected flight includes that pitch (with screen Y down). Count it once.
            var frame = frames.get(0);
            double pitch = Math.toRadians(script.angles().y());
            if (pitch != 0 && Math.abs(Math.IEEEremainder(frame.rotation() - pitch, 2 * Math.PI)) < 1e-6)
                return clip(source, frame.withRotation(0));
        }
        if (!script.passive() && frames.size() == 2) {
            var a = frames.get(0);
            var b = frames.get(1);
            // A narrow strip interpolating into a zero-duration size key uses the long
            // axis of its launch. Preserve the source angles for ordinary animated sprites.
            if (expandingStrip(source)) {
                double sweep = Math.IEEEremainder(b.rotation() - a.rotation(), 2 * Math.PI);
                // Only a travelling strip is constrained to its forward cone. A stationary
                // strip keeps its authored spin unless both keys describe the same axis.
                boolean moving = linear(script.axes().get(0));
                if (moving || Math.abs(sweep) < .01) {
                    double rotation = a.rotation() + (this == TRAIL ? Math.PI : 0);
                    if (moving && Math.abs(sweep) > Math.PI / 4) sweep = 0;
                    return clip(source, a.withRotation(rotation), b.withRotation(rotation + sweep));
                }
            }
        }
        return new AnimationTimeline(source);
    }

    private static AnimationTimeline clip(ResourceScript.Animation source, ResourceScript.Frame... frames) {
        return new AnimationTimeline(new ResourceScript.Animation(source.loop(), List.of(frames), source.warnings()));
    }
}
