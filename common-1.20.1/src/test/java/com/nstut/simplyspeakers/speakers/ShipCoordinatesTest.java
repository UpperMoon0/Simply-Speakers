package com.nstut.simplyspeakers.speakers;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class ShipCoordinatesTest {
    public static Vec3 toWorldCoordinates(Level level, Vec3 local) {
        return new Vec3(10 - local.z, local.y, local.x);
    }

    @Test void optionalTransformPreservesFractionalMotionAndFallsBackWhenAbsent() throws Exception {
        Level level = mock(Level.class);
        Vec3 source = new Vec3(2.5, 64, 5.75);
        assertSame(source, ShipCoordinates.transform(null, level, source));
        var method = getClass().getMethod("toWorldCoordinates", Level.class, Vec3.class);
        assertEquals(new Vec3(4.25, 64, 2.5), ShipCoordinates.transform(method, level, source));
    }
}
