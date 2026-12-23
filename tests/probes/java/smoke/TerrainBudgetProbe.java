package smoke;

import net.xiaoyu233.fml.terrain.TerrainBudget;

/** Exercise scheduling without a window, timer or live game. */
final class TerrainBudgetProbe {
    static void verify() {
        var policy = new TerrainBudget();
        for (int i = 0; i < 12; i++) {
            policy.begin(i, i * 8_000_000L, 0, 120, false);
            if (policy.finish(false, 20_000_000)) throw new AssertionError("Throttled initial load");
            if (!policy.finish(true, 0)) throw new AssertionError("Lost vanilla completion");
        }
        policy.begin(12, 96_000_000, 0, 120, false);
        if (policy.finish(false, 4_000_000)) throw new AssertionError("Early yield");
        policy.begin(12, 100_000_000, 0, 120, false);
        if (!policy.finish(false, 5_000_000)) throw new AssertionError("Forgot previous batch");
        policy.begin(13, 106_000_000, 0, 120, false);
        if (policy.finish(false, 8_500_000)) throw new AssertionError("No catch-up allowance");
        for (int i = 14; i < 16; i++) {
            policy.begin(i, i * 8_000_000L, 0, 120, false);
            if (!policy.finish(false, 11_000_000)) throw new AssertionError("Unbounded catch-up");
        }
        policy.begin(16, 140_000_000, 0, 120, false);
        if (policy.finish(false, 30_000_000)) throw new AssertionError("Persistent backlog throttled");
        policy.finish(true, 0);
        policy.begin(17, 147_000_000, 0, 120, true);
        if (policy.finish(false, 30_000_000)) throw new AssertionError("Screenshot throttled");
        policy.begin(17, 178_000_000, 0, 120, false);
        if (policy.finish(false, 30_000_000)) throw new AssertionError("Forgot screenshot");
        policy.begin(20, 210_000_000, 0, 120, false);
        if (policy.finish(false, 30_000_000)) throw new AssertionError("World reset throttled");
    }
}
