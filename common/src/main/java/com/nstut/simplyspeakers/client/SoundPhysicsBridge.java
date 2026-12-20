package com.nstut.simplyspeakers.client;

import java.lang.reflect.Method;

/** Optional integration for our own OpenAL sources, which bypass Minecraft's Channel. */
final class SoundPhysicsBridge {
    final Enum<?> category;
    final Object sound;
    private volatile Method process;

    private SoundPhysicsBridge(Method process, Enum<?> category, Object sound) {
        this.process = process;
        this.category = category;
        this.sound = sound;
    }

    // Minecraft renamed ResourceLocation to Identifier. Use the runtime types
    // supplied by the client so this also works under Fabric remapping.
    static SoundPhysicsBridge discover(Enum<?> category, Object sound) {
        try {
            return bind(Class.forName("com.sonicether.soundphysics.SoundPhysics", false,
                    SoundPhysicsBridge.class.getClassLoader()), category, sound);
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return new SoundPhysicsBridge(null, category, sound);
        }
    }

    static SoundPhysicsBridge bind(Class<?> api, Enum<?> category, Object sound) {
        try {
            Method method = api.getMethod("processSound", int.class, double.class,
                    double.class, double.class, category.getDeclaringClass(), sound.getClass());
            return new SoundPhysicsBridge(method, category, sound);
        } catch (NoSuchMethodException | LinkageError unavailable) {
            return new SoundPhysicsBridge(null, category, sound);
        }
    }

    final class Emitter {
        private long nextUpdate;
        void update(boolean stereo, int source, float x, float y, float z) {
            update(System.nanoTime(), stereo, source, x, y, z);
        }

        void update(long now, boolean stereo, int source, float x, float y, float z) {
            Method method = process;
            if (method == null || stereo || source <= 0 || (nextUpdate != 0 && now - nextUpdate < 0)) return;
            nextUpdate = now + 250_000_000L;
            try {
                // We update these emitters ourselves. Sound Physics bypasses RECORDS
                // when update_moving_sounds is off, even for stationary speakers.
                method.invoke(null, source, (double) x, (double) y, (double) z, category, sound);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                process = null;
                java.util.logging.Logger.getLogger("simplyspeakers").log(java.util.logging.Level.WARNING,
                        "Disabling Sound Physics integration after an incompatible call", failure);
            }
        }
    }
}
