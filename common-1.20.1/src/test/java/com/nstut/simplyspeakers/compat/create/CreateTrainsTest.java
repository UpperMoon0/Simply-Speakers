package com.nstut.simplyspeakers.compat.create;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CreateTrainsTest {
    @Test void missingCreate6ApiDoesNotLinkCarriageClasses() {
        // Create 0.5 has the same mod id. Its movement API lives in a different package.
        assertThrows(ClassNotFoundException.class, () ->
                Class.forName("com.simibubi.create.api.behaviour.movement.MovementBehaviour"));
        assertDoesNotThrow(CreateTrains::register);
    }
}
