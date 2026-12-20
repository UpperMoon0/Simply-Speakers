package com.nstut.simplyspeakers.client;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import java.lang.reflect.Method;

/** Optional integration for our own OpenAL sources, which bypass Minecraft's Channel. */
final class SoundPhysicsBridge {
    private static final ResourceLocation AUDIO = ResourceLocation.fromNamespaceAndPath("simplyspeakers", "speaker");
    private static final SoundPhysicsBridge INSTANCE = discover();
    private volatile Method process;

    SoundPhysicsBridge(Method process) { this.process = process; }

    private static SoundPhysicsBridge discover() {
        try {
            return bind(Class.forName("com.sonicether.soundphysics.SoundPhysics", false,
                    SoundPhysicsBridge.class.getClassLoader()));
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return new SoundPhysicsBridge(null);
        }
    }

    static SoundPhysicsBridge bind(Class<?> api) {
        try {
            return new SoundPhysicsBridge(api.getMethod("processSound", int.class, double.class,
                    double.class, double.class, SoundSource.class, ResourceLocation.class));
        } catch (NoSuchMethodException | LinkageError unavailable) {
            return new SoundPhysicsBridge(null);
        }
    }

    static final class Emitter {
        private long nextUpdate;
        void update(boolean stereo, int source, float x, float y, float z) {
            update(INSTANCE, System.nanoTime(), stereo, source, x, y, z);
        }

        void update(SoundPhysicsBridge bridge, long now, boolean stereo, int source, float x, float y, float z) {
            Method method = bridge.process;
            if (method == null || stereo || source <= 0 || (nextUpdate != 0 && now - nextUpdate < 0)) return;
            nextUpdate = now + 250_000_000L;
            try {
                // We update these emitters ourselves. Sound Physics bypasses RECORDS
                // when update_moving_sounds is off, even for stationary speakers.
                method.invoke(null, source, (double) x, (double) y, (double) z, SoundSource.BLOCKS, AUDIO);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                bridge.process = null;
                com.nstut.simplyspeakers.SimplySpeakers.LOGGER.warn(
                        "Disabling Sound Physics integration after an incompatible call", failure);
            }
        }
    }
}
