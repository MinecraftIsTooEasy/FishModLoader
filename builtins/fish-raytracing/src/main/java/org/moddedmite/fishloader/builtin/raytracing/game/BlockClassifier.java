package org.moddedmite.fishloader.builtin.raytracing.game;

import net.minecraft.Block;

final class BlockClassifier {
    // R196's metadata-dependent solid/opaque query is an error stub. Require all variants to qualify.
    static Block registered(int id) {
        return id > 0 && id < Block.blocksList.length ? Block.blocksList[id] : null;
    }
}
