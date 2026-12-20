package com.nstut.simplyspeakers.speakers;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import java.lang.reflect.Method;

/** Optional VS2 extension method. Both range checks and sounds need the same world space. */
public final class ShipCoordinates {
    private static final Method CONVERT = discover();

    private ShipCoordinates() {}

    private static Method discover() {
        try {
            Class<?> api = Class.forName("org.valkyrienskies.mod.common.VSGameUtilsKt", false,
                    ShipCoordinates.class.getClassLoader());
            return api.getMethod("toWorldCoordinates", Level.class, Vec3.class);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    public static Vec3 world(Level level, Vec3 position) {
        return transform(CONVERT, level, position);
    }

    static Vec3 transform(Method method, Level level, Vec3 position) {
        if (method == null || level == null) return position;
        try {
            Vec3 mapped = (Vec3) method.invoke(null, level, position);
            if (mapped != null && Double.isFinite(mapped.x) && Double.isFinite(mapped.y)
                    && Double.isFinite(mapped.z)) return mapped;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // Fall back to the vanilla position if a ship disappears during unload.
        }
        return position;
    }
}
