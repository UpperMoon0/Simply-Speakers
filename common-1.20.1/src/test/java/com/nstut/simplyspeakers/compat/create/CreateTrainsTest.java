package com.nstut.simplyspeakers.compat.create;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;

import java.io.IOException;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CreateTrainsTest {
    @Test void architecturyCanComputeFramesWithoutCreate() throws IOException {
        // The transformer rebuilds frames before the optional registration guard runs.
        try (var bytes = CreateTrains.class.getResourceAsStream("TrainSpeakers.class")) {
            var reader = new ClassReader(Objects.requireNonNull(bytes));
            var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            reader.accept(writer, ClassReader.SKIP_FRAMES);
        }
    }

    @Test void missingCreate6ApiDoesNotLinkCarriageClasses() {
        // Create 0.5 has the same mod id. Its movement API lives in a different package.
        assertThrows(ClassNotFoundException.class, () ->
                Class.forName("com.simibubi.create.api.behaviour.movement.MovementBehaviour"));
        assertDoesNotThrow(CreateTrains::register);
    }
}
