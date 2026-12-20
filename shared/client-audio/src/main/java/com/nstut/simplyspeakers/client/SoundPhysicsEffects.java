package com.nstut.simplyspeakers.client;

import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.EXTEfx;
import org.lwjgl.openal.SOFTDeferredUpdates;

/** Restore the OpenAL defaults of a source owned exclusively by Simply Speakers. */
final class SoundPhysicsEffects implements SoundPhysicsBridge.Effects {
    static final SoundPhysicsEffects INSTANCE = new SoundPhysicsEffects();

    private SoundPhysicsEffects() {}

    @Override public void position(int source, double x, double y, double z) {
        AL10.alSource3f(source, AL10.AL_POSITION, (float) x, (float) y, (float) z);
    }

    // Sound Physics skips relative sources. Let it calculate EFX from the supplied
    // world pose, but never keep its redirected position on a centered stereo stream.
    @Override public void withWorldSource(int source, SoundPhysicsBridge.Processing processing)
            throws ReflectiveOperationException {
        boolean defer = AL.getCapabilities().AL_SOFT_deferred_updates
                && !AL10.alGetBoolean(SOFTDeferredUpdates.AL_DEFERRED_UPDATES_SOFT);
        if (defer) SOFTDeferredUpdates.alDeferUpdatesSOFT();
        try {
            AL10.alSourcei(source, AL10.AL_SOURCE_RELATIVE, AL10.AL_FALSE);
            processing.run();
        } finally {
            try {
                position(source, 0, 0, 0);
                AL10.alSourcei(source, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
            } finally {
                if (defer) SOFTDeferredUpdates.alProcessUpdatesSOFT();
            }
        }
    }

    // Sound Physics setDefaultEnvironment retains air absorption and does nothing
    // if the mod was disabled. Detach its filters directly under the resource gate.
    @Override public void clear(int source) {
        long context = ALC10.alcGetCurrentContext();
        if (context == 0 || !AL.getCapabilities().ALC_EXT_EFX) return;
        long device = ALC10.alcGetContextsDevice(context);
        int sends = Math.min(4, ALC10.alcGetInteger(device, EXTEfx.ALC_MAX_AUXILIARY_SENDS));
        AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, EXTEfx.AL_FILTER_NULL);
        AL10.alSourcef(source, EXTEfx.AL_AIR_ABSORPTION_FACTOR, 0f);
        for (int index = 0; index < sends; index++) {
            AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER,
                    EXTEfx.AL_EFFECTSLOT_NULL, index, EXTEfx.AL_FILTER_NULL);
        }
    }
}
