package com.nstut.simplyspeakers.client;

import com.nstut.simplyspeakers.audio.AudioContextGate;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Optional integration for our own OpenAL sources, which bypass Minecraft's Channel. */
final class SoundPhysicsBridge {
    final Enum<?> category;
    final Object sound;
    final SoundPhysicsSettings settings;
    interface Effects {
        void clear(int source);
        void withWorldSource(int source, Processing processing) throws ReflectiveOperationException;
        void position(int source, double x, double y, double z);
    }
    @FunctionalInterface
    interface Processing {
        void run() throws ReflectiveOperationException;
    }
    private final Effects effects;
    private volatile Method process;
    private Field config, enabled;
    private Method getEnabled;

    SoundPhysicsBridge(Class<?> api, Class<?> mod, Enum<?> category, Object sound,
                       SoundPhysicsSettings settings, Effects effects) {
        this.category = category;
        this.sound = sound;
        this.settings = settings;
        this.effects = effects;
        if (api != null && effects != null && settings.enabled && settings.maxSources > 0) {
            try {
                config = mod.getField("CONFIG");
                enabled = config.getType().getField("enabled");
                getEnabled = enabled.getType().getMethod("get");
                process = api.getMethod("processSound", int.class, double.class,
                        double.class, double.class, category.getDeclaringClass(), sound.getClass());
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                process = null;
            }
        }
    }

    // Minecraft renamed ResourceLocation to Identifier. Use the client's runtime types
    // so the same lookup also works under Fabric remapping.
    static SoundPhysicsBridge discover(Enum<?> category, Object sound, Path directory, Effects effects) {
        if (effects == null) return inactive(category, sound);
        try {
            Class<?> api = Class.forName("com.sonicether.soundphysics.SoundPhysics", false,
                    SoundPhysicsBridge.class.getClassLoader());
            Class<?> mod = Class.forName("com.sonicether.soundphysics.SoundPhysicsMod", false,
                    SoundPhysicsBridge.class.getClassLoader());
            return new SoundPhysicsBridge(api, mod, category, sound, SoundPhysicsSettings.load(directory), effects);
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return inactive(category, sound);
        }
    }

    private static SoundPhysicsBridge inactive(Enum<?> category, Object sound) {
        return new SoundPhysicsBridge(null, null, category, sound, new SoundPhysicsSettings(new Properties()), null);
    }

    // A disabled Sound Physics returns without clearing previous filters. Check
    // its live flag once per frame, including after replacement of the config.
    private boolean active() {
        if (process == null) return false;
        try {
            Object current = config.get(null);
            return current != null && Boolean.TRUE.equals(getEnabled.invoke(enabled.get(current)));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            disable(failure);
            return false;
        }
    }

    // One emitter per playback resource, never per recyclable numeric OpenAL name.
    final class Emitter {
        private final int source;
        private final Consumer<Runnable> guarded;
        private long nextUpdate;
        private boolean applied;

        Emitter(int source, Consumer<Runnable> guarded) {
            this.source = source;
            this.guarded = guarded;
        }

        private void clear() {
            if (!applied) return;
            try {
                effects.clear(source);
                applied = false;
            } catch (RuntimeException | LinkageError failure) {
                disable(failure);
            }
        }

        private void apply(Candidate candidate, long now) {
            Method method = process;
            if (method == null || candidate == null) {
                clear();
                return;
            }
            if (nextUpdate != 0 && now - nextUpdate < 0) return;
            nextUpdate = now + settings.intervalMs * 1_000_000L;
            try {
                // Sound Physics bypasses RECORDS when update_moving_sounds is off.
                applied = true;
                if (candidate.stereo) {
                    effects.withWorldSource(source, () -> method.invoke(null, source,
                            candidate.x, candidate.y, candidate.z, category, sound));
                    return;
                }
                Object redirected = method.invoke(null, source, candidate.x, candidate.y, candidate.z, category, sound);
                // The game continuously positions moving speakers. Keep its world pose
                // even on frames when Sound Physics redirects the OpenAL source.
                if (redirected != null) effects.position(source, candidate.x, candidate.y, candidate.z);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                disable(failure);
                clear();
            }
        }
    }

    private void disable(Throwable failure) {
        if (process == null) return;
        process = null;
        Logger.getLogger("simplyspeakers").log(Level.WARNING,
                "Disabling Sound Physics integration after an incompatible call", failure);
    }

    private static final class Candidate {
        final Emitter emitter;
        final boolean stereo;
        final double distanceSquared, x, y, z;

        Candidate(Emitter emitter, boolean stereo, double distanceSquared, double x, double y, double z) {
            this.emitter = emitter;
            this.stereo = stereo;
            this.distanceSquared = distanceSquared;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    /** Snapshot before queuing on the client thread. Never share mutable poses across frames. */
    final class Frame {
        private final double listenerX, listenerY, listenerZ;
        private final List<Candidate> eligible = new ArrayList<>();
        private final List<Emitter> excluded = new ArrayList<>();

        Frame(double x, double y, double z) {
            listenerX = x;
            listenerY = y;
            listenerZ = z;
        }

        void exclude(Emitter emitter) {
            if (process != null || emitter.applied) excluded.add(emitter);
        }

        void offer(Emitter emitter, boolean stereo, boolean allowed, float gain, double x, double y, double z) {
            if (process == null || !allowed || !(gain > 0) || emitter.source <= 0) {
                exclude(emitter);
                return;
            }
            double dx = x - listenerX, dy = y - listenerY, dz = z - listenerZ;
            double distanceSquared = dx * dx + dy * dy + dz * dz;
            if (distanceSquared <= (double) settings.maxDistance * settings.maxDistance) {
                eligible.add(new Candidate(emitter, stereo, distanceSquared, x, y, z));
            } else {
                exclude(emitter);
            }
        }

        boolean empty() { return eligible.isEmpty() && excluded.isEmpty(); }

        void apply(long now) {
            eligible.sort(Comparator.comparingDouble((Candidate c) -> c.distanceSquared)
                    .thenComparingInt(c -> c.emitter.source));
            int count = !eligible.isEmpty() && active() ? Math.min(eligible.size(), settings.maxSources) : 0;
            for (int i = count; i < eligible.size(); i++) excluded.add(eligible.get(i).emitter);
            // Detach old filters before admitting replacements, even inside the update interval.
            for (Emitter emitter : excluded) {
                if (emitter.applied) run(emitter, null, now);
            }
            for (int i = 0; i < count; i++) {
                Candidate candidate = eligible.get(i);
                run(candidate.emitter, candidate, now);
            }
        }

        private void run(Emitter emitter, Candidate candidate, long now) {
            try {
                emitter.guarded.accept(() -> emitter.apply(candidate, now));
            } catch (AudioContextGate.StaleContextException ignored) {
                // Resource or context was replaced while the frame was queued.
            }
        }
    }
}
