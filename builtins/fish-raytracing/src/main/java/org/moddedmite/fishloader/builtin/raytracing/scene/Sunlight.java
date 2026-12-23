package org.moddedmite.fishloader.builtin.raytracing.scene;

/** RenderGlobal rotates the +Y sun quad by Rx(angle), then Ry(-90 degrees). */
public record Sunlight(float x, float y, float strength) {
    public static Sunlight at(double angle, float rain) {
        double height = Math.cos(angle);
        double fade = Math.clamp(height / 0.15, 0, 1);
        double strength = 0.6 * fade * (1 - Math.clamp(rain, 0, 1));
        if (!(strength > 0)) return null;
        return new Sunlight((float) -Math.sin(angle), (float) height, (float) strength);
    }
}
