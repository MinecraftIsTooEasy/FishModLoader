package org.moddedmite.fishloader.builtin.raytracing.game;

/** Distinguishes a newly allocated client chunk from an explicitly empty section. */
public interface ReceivedSections {
    boolean fish$received(int section);
}
