package com.nstut.simplyspeakers.audio;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Resolve one listener frame after spatial blending, once per independent audio network. */
public final class PriorityMix {
    private final List<Runnable> outputs = new ArrayList<>();
    private int highest;

    public void offer(int priority, boolean active, float gain, Consumer<Boolean> setAudible) {
        if (active && gain > 0) highest = Math.max(highest, priority);
        // Negative priority opts out. An in-range muted source must apply its zero gain
        // immediately instead of fading from a stale audible level.
        outputs.add(() -> setAudible.accept(active && (gain <= 0 || priority < 0 || priority == highest)));
    }

    public void apply() {
        for (Runnable output : outputs) output.run();
    }
}
