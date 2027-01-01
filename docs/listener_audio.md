# Listener audio preferences

Open a speaker or portable speaker, choose **Settings**, then use **Your listening settings**. These choices apply only on your device and do not require permission to manage the speaker. Server configuration synchronization does not override them. Changes save automatically; fade durations apply immediately, while stereo mode applies to newly started playback.

| Setting | Config key | Default | Behavior |
| --- | --- | --- | --- |
| Stereo playback | `listening.stereo` | `false` | `true` preserves the original left/right channels of stereo MP3, AAC-LC M4A and WAV files and HTTP(S) audio streams. |
| Entry fade duration (ms) | `listening.fadeInMillis` | `250` | Time to ramp volume up when entering audible range, from 0 to 5000 ms. Set 0 to disable this timed fade. |
| Exit fade duration (ms) | `listening.fadeOutMillis` | `250` | Time to ramp volume down when leaving audible range, from 0 to 5000 ms. Set 0 to disable this timed fade. |

All loaders save these personal choices in `config/simplyspeakers-ui.properties`, alongside the theme. The same card includes an **Audio cache size** target of 64–4096 MiB (500 MiB by default), stored as `listening.cacheMiB`. Older cached files are removed as downloads finish; the current completed download is kept even when larger than the target. Server originals are unchanged.

On the first launch after upgrading, existing `stereoPlayback`, `rangeFadeInMillis`, and `rangeFadeOutMillis` entries are imported from the old Fabric properties or Forge/NeoForge common TOML file. Those old entries are not used after migration. Use the in-game controls thereafter. If editing the personal file manually, close the client first and relaunch to load it.

## Distance fade (%) and timed entry/exit fades (ms)

These are independent settings:

| Feature | What changes the volume? | Where it is configured |
| --- | --- | --- |
| **Distance fade (%) (existing)** | Your distance from a speaker. Moving farther away lowers the calculated volume. | Each speaker/network or proxy's in-game Distance fade slider. |
| **Entry/exit fade duration (ms) (new)** | Time since entering or leaving audible range. Volume ramps over the configured duration. | Settings > Your listening settings on each listener's device. |

For example, with **Distance fade at 0%** and both durations at **250 ms**, volume takes a quarter-second to ramp up after entry, stays at the configured volume while in range, and takes a quarter-second to ramp down after exit. With Distance fade above 0%, its calculated volume also decreases as you move farther away. Setting a duration to 0 disables that timed transition; the Distance fade slider still works independently.

The existing Distance fade slider does not set an entry or exit duration. Entry ramps up the calculated distance/direction gain. On exit the most recent spatial gain ramps down to silence; movement beyond the boundary may therefore produce a short, bounded tail. The game Master and Records volume controls continue to apply during the tail. The server briefly retains departed listeners only for lifecycle stop notifications; they do not count as subscribers or remote-stream EOF voters. A rapid return reverses the same envelope and reuses the network source when the playback occurrence is unchanged. Re-entry after cleanup joins the current server playback position.

Transport stop, pause, dimension/disconnect cleanup, speaker removal, and network replacement cancel resources immediately through the existing cleanup path. In contrast, when Minecraft actually pauses an integrated singleplayer world, Simply Speakers keeps the active source and queued audio paused, freezes its playback clock, and resumes that same occurrence. A non-pausing GUI or multiplayer Escape menu does not pause playback. Looping does not restart the entry fade. Missing moving-body positions remain silent.

## Stereo behavior

Positional mono remains the default, including the existing stereo/surround downmix. Stereo mode plays one listener-relative stream per linked network, preserving the recording's left/right mix rather than panning it toward individual speaker locations. Proxies and portable speakers still contribute to distance/direction gain and range eligibility; overlapping emitters use the dominant gain, without duplicating or summing the stereo recording. Mono files work in either mode. Files with more than two channels retain the mono downmix.

Streaming, cache identity, seek and loop positions are unchanged: seek uses decoded frame sizes, including four-byte stereo frames. Downloaded files remain the original encoded audio and can be used in either mode. Stereo preference changes take effect on the next source allocation, not halfway through queued OpenAL buffers.

The range-exit stop packet now includes an explicit reason flag; update the server and clients together when the packet protocol changes.

## Sound Physics Remastered

Install [Sound Physics Remastered](https://modrinth.com/mod/sound-physics-remastered/versions) on the listening client. Both mono and **Stereo playback** support the effect. If you changed that setting, stop and restart the track. Placed and portable speakers use their world position for muffling and reflections. The **Jukebox/Note Blocks** volume slider still controls playback.

Choose a build matching your Minecraft version and loader. See the [compatibility guide](media-and-emitters.md#client-acoustics) for the loader matrix.

Stereo keeps the original left and right channels centered on the listener. Muffling and reflections follow the same world position used for mono, including moving speakers. A linked network uses one gain-weighted position for the whole mix. Disabling Sound Physics clears its filters. Without a compatible Sound Physics API, playback continues with the usual distance and direction controls.

### Modpack configuration

Ship **`config/simplyspeakers-sound-physics.properties`** with the client pack. On a client with Sound Physics installed, Simply Speakers creates this file when the audio player initializes if the file is absent. Restart the game after editing it. Dedicated servers do not synchronize these settings. The file is separate from the player's listening preferences.

```properties
soundPhysics.enabled=true
soundPhysics.placedSpeakers=true
soundPhysics.portableSpeakers=true
soundPhysics.updateIntervalMs=250
soundPhysics.maxActiveSources=16
soundPhysics.maxProcessingDistance=64
```

| Setting | Effect |
| --- | --- |
| `enabled` | Set to `false` to bypass acoustic effects for Simply Speakers alone. |
| `placedSpeakers` | Include placed speakers and proxies, including blocks on Create trains. |
| `portableSpeakers` | Include carried speakers. |
| `updateIntervalMs` | Minimum time between acoustic updates per source, 50–5000 ms. Higher values reduce work and slow the response to movement. |
| `maxActiveSources` | Process the nearest 0–256 audible mono or stereo sources. Zero disables the integration. |
| `maxProcessingDistance` | Process sources at most 1–512 blocks from the listener. This does not change audible range. |

Missing or malformed values use the defaults above. Integers outside the supported ranges are clamped. Sources outside the budget keep normal positional audio. Each linked network uses one slot at its blended playback position. If a disabled speaker type contributes to that mix, the entire network bypasses effects while that type is audible.

To compare, play a looping track, stay within processing distance and put a solid wall between the speaker and the listener. Remove the wall and listen for the high frequencies to return. For portable playback, ask a second player to carry the speaker behind the wall. Sound Physics controls absorption and reflections globally. The apparent source follows the speaker position even when Sound Physics would redirect it. Its moving-sound option can stay at the default.

## Overlapping speakers

Open **Settings → Playback priority** on a main or portable speaker. A manager can set the priority for the whole network, including its proxies. The default is **0**, so existing speakers keep playing together.

For a town, leave the outdoor track at **0** and set the building to **1**. A player entering the building hears the outdoor music fade out. Players outside still hear it. Moving back outside brings the outdoor track back at its current position. The decoder keeps running while the track is suppressed. The listener’s entry and exit fade durations control the transition.

- The highest audible level from **0** to **10** wins. Equal levels play together.
- Slide left past **0** to **Always mix**. That network plays alongside the winners and never silences another network.
- Muted, stopped and out-of-range networks cannot win. Linked proxies contribute to one source and never compete with each other.

Update the server and clients together to use priority.
