package com.nstut.simplyspeakers.compat.create;

/** Resolve the Create 6 adapter only after excluding older Create 0.5 installations. */
public final class CreateTrains {
    private CreateTrains() {}

    public static void register() {
        try {
            Class.forName("com.simibubi.create.api.behaviour.movement.MovementBehaviour",
                    false, CreateTrains.class.getClassLoader());
        } catch (ClassNotFoundException legacyCreate) {
            return;
        }
        TrainSpeakers.register();
    }
}
