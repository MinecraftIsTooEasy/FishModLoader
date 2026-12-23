package net.xiaoyu233.fml.terrain;

/** Render-thread policy. A frame can contain multiple complete updateRenderers calls. */
public final class TerrainBudget {
    private long frame = Long.MIN_VALUE, start, pacing, spent, limit;
    private boolean done;
    private int quiet, pending;

    public void begin(long id, long now, long paced, int fps, boolean forced) {
        if (frame != id) {
            int settle = Math.clamp(fps / 10, 6, 12);
            if (id != frame + 1) {
                quiet = pending = 0;
            } else {
                if (quiet < settle) quiet = done ? quiet + 1 : 0;
                pending = done ? 0 : Math.min(4, pending + 1);
            }
            long other = Math.max(0, now - start - (paced - pacing) - spent);
            start = now;
            pacing = paced;
            frame = id;
            spent = 0;
            limit = Long.MAX_VALUE;
            if (quiet >= settle && fps > 0 && pending < 4) {
                // Reserve part of the previous non-terrain work. Restore vanilla scheduling
                // after four unfinished frames, until the renderer catches up.
                long target = 1_000_000_000L / fps;
                limit = Math.clamp(target - other / 3, 5_000_000L, 12_000_000L) + pending * 700_000L;
            }
        }
        // The screenshot flag is consumed inside the original method.
        if (forced) limit = Long.MAX_VALUE;
    }

    public boolean finish(boolean complete, long duration) {
        done = complete;
        spent += duration;
        return complete || spent >= limit;
    }
}
