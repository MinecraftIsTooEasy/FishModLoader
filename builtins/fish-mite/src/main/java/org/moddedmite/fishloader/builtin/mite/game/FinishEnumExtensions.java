package org.moddedmite.fishloader.builtin.mite.game;

import net.xiaoyu233.fml.util.EnumExtends;

public final class FinishEnumExtensions implements Runnable {
    @Override
    public void run() {
        EnumExtends.buildEnumExtending();
    }
}
