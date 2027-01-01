# Simply Speakers

Simply Speakers adds configurable speaker blocks that play your own MP3, AAC-LC M4A and WAV audio in Minecraft. Upload files in game, build synchronized speaker networks across large areas, and control playback with redstone.

![A speaker on a stone stand in front of the Summit Lodge wall display](https://raw.githubusercontent.com/UpperMoon0/Simply-Speakers/4413c6f70d53bcc67efbb2f77b42955da6bc5a5a/docs/assets/showcase/lodge-speaker.png)

*The speaker faces the room. The mountain scene behind it uses Simply Screens.*

## Features

- **Speaker block:** Select audio, configure playback, and control a linked network from one main speaker.
- **Portable speaker:** Carry spatial audio in your inventory; nearby players hear the moving source. See the [portable speaker guide](https://github.com/UpperMoon0/Simply-Speakers/blob/main/docs/portable_speaker.md).
- **Playlists and queue:** Create named playlists, repeat or shuffle, queue tracks, pause/resume, seek and play announcements. In singleplayer, pausing the world also pauses custom audio; non-pausing menus do not interrupt playback.
- **Ownership and access:** Restrict playback control to trusted players, owners or operators. Hearing remains range-based.
- **Directional audio and listening preferences:** Adjust the sound cone, personal stereo playback, entry/exit fades and local cache budget. See the [listener settings guide](https://github.com/UpperMoon0/Simply-Speakers/blob/main/docs/listener_audio.md).
- **Sound Physics Remastered** adds optional muffling and reflections to mono and stereo playback on compatible loaders. Pack makers can [configure client processing limits](https://github.com/UpperMoon0/Simply-Speakers/blob/main/docs/listener_audio.md#modpack-configuration).
- **Playback priority** lets building music replace town music for listeners inside. Equal priorities mix. Choose Always mix for sounds that should play alongside both. Update the server and all clients together.
- **Proxy speakers:** Link multiple locations with the same Speaker ID and keep playback synchronized.
- **MP3, AAC-LC M4A and WAV support:** Upload local audio files directly through the speaker interface or install them manually in the world save.
- **Per-speaker controls:** Configure volume, audible range, distance dropoff, and looping.
- **Redstone controllers:** Link a dedicated Speaker Controller by Speaker ID, then choose one job such as pulse playback, lever playback, announcement, or analog volume. Speakers and proxies ignore direct redstone input.
- **Zone preview:** Inspect world-space range and attenuation guides alongside the HUD. Shader and moving-body support depends on the target and shader pack.
- **Optional CC:Tweaked:** Use compatible main speakers as permission-checked peripherals; see the [Lua API](https://github.com/UpperMoon0/Simply-Speakers/blob/main/docs/cc_api.md).
- **Multiplayer synchronization:** Nearby players hear the same playback position while the server remains authoritative.
- **Moving-body audio (compatible builds):** When Sable is installed, speakers mounted on physics bodies follow their actual moving and rotating positions.
- **Internet streams:** When server policy allows remote streams, direct `http(s)` MP3/WAV URLs can be selected as tracks and are streamed live by clients without caching. Private/internal network addresses are always rejected.

## Getting Started

1. Craft and place a **Speaker**.
2. Right-click it to open the interface.
3. Upload or select an audio file.
4. Configure its volume, range, dropoff, looping, and Speaker ID.
5. Add **Proxy Speakers** with the same Speaker ID wherever you want synchronized playback.
6. Use the interface, or link a dedicated Speaker Controller and configure its redstone mode, to control playback.

Open **Library** to search your tracks, start playback and adjust the volume.

![The Library with track search, playback controls and volume](https://raw.githubusercontent.com/UpperMoon0/Simply-Speakers/4413c6f70d53bcc67efbb2f77b42955da6bc5a5a/docs/assets/ui-audit/library-dark.png)

### Preview the listening area

Choose **Settings → Speaker → Preview audio zone**. The white lines show where the speaker points. The cyan outline marks the maximum range. Walk around the preview to check coverage before placing a proxy.

![A speaker at Summit Lodge with a white directional cone and colored distance rings on the floor](https://raw.githubusercontent.com/UpperMoon0/Simply-Speakers/4413c6f70d53bcc67efbb2f77b42955da6bc5a5a/docs/assets/showcase/directional-preview.png)

### Give an FTB party control

In **Settings → Access**, set control to **Trusted players**. Open **Player and team roles** and select your FTB party. **Controller** grants playback and volume control. **Editor** also lets members change range and falloff. Leaving the party removes that grant.

![Player and team roles showing the Aurora FTB party with the Editor role](https://raw.githubusercontent.com/UpperMoon0/Simply-Speakers/4413c6f70d53bcc67efbb2f77b42955da6bc5a5a/docs/assets/showcase/ftb-editor.png)

## Optional In-Game Guide

Install **Patchouli** for your Minecraft version and loader to enable the Simply Speakers guide and its crafting recipe. Patchouli is optional on clients and servers; audio features work without it.

## A CC:Tweaked sound desk

On supported builds, put a computer next to a main speaker and attach a monitor. With **Public** control, the computer can set the volume and range using `simply_speaker`. The monitor shows 65% volume and a 16-block range, read with `getVolume()` and `getRange()`. A Simply Screens display supplies the network name above them.

![A CC:Tweaked monitor beside the speaker shows 65% volume and a range of 16 blocks](https://raw.githubusercontent.com/UpperMoon0/Simply-Speakers/4413c6f70d53bcc67efbb2f77b42955da6bc5a5a/docs/assets/showcase/cc-monitor.png)

## Trains and ships

Mount a main speaker, proxy or redstone controller on a Create train. With Valkyrien Skies 2 and Eureka, assemble a playing speaker into a ship to carry the track with you. These integrations are experimental. Update the server and clients together and check the [compatible builds and controls](https://github.com/UpperMoon0/Simply-Speakers/blob/main/docs/media-and-emitters.md#create-trains).

## Optional Sable Integration

On builds compatible with **Sable**, installing the matching Sable release enables spatial audio for speakers placed on moving physics bodies. Audio follows moving, rotating, and scaled bodies without restarting playback. Networks can span moving bodies and ordinary world speakers.

Sable is optional. Stationary speakers, handheld playback and supported Create train integrations work independently of Sable.

**Create Aeronautics is not required by Simply Speakers.** Install Aeronautics and its dependencies only on compatible builds if you want its physics-body blocks and gameplay. Consult each mod release for supported loaders.

Sable Companion is already bundled with Simply Speakers, and Sable's official jar includes its physics backend. Users should not install those components separately.

## Manual Audio Installation

Audio files are stored in `simply_speakers_audios` inside the world's save directory. To add one manually:

1. Generate a UUID, such as with [uuidgenerator.net](https://www.uuidgenerator.net/).
2. Rename the file to `<your-uuid>.mp3`, `<your-uuid>.m4a` or `<your-uuid>.wav` and place it in `simply_speakers_audios`.
3. Add an entry to `audio_manifest.json`:

```json
{
  "your-uuid": {
    "uuid": "your-uuid",
    "originalFilename": "your-song.mp3",
    "ownerUUID": "intended-player-uuid",
    "durationSeconds": 120.0
  }
}
```

Use the actual owner UUID and audio duration (in seconds). See the [manual installation guide](https://github.com/UpperMoon0/Simply-Speakers#manual-installation) for the complete manifest instructions; prefer the in-game upload where possible.

## Supported Platforms

Simply Speakers provides **Fabric, Forge and NeoForge** builds. Use the
CurseForge file filters and loader metadata to choose a file for your
Minecraft version and loader. Optional integrations such as Sable work
only on compatible builds. See the [native target guide](https://github.com/UpperMoon0/Simply-Speakers/blob/main/docs/requested-generations.md) for target-specific integration and verification limits.

## Required Dependencies

- **Architectury API** must match your Minecraft version and loader. The standalone legacy Forge build does not require Architectury.
- **OpenUI MC** is a separate mod. Install it on every client. Only the standalone legacy Forge build also requires it on the server. Fabric dedicated servers can run without OpenUI.
- **PacketWeave**, at the compatible version declared by the selected mod jar, on **both client and server**
- **Fabric API** on Fabric

## Configuration

For selected uploaders only, set `uploadPolicy=ALLOWLIST` with comma-separated `uploadAllowedUuids`. Exclusions in `uploadDeniedUuids` take priority. Use `remoteStreamAllowedUuids` and `remoteStreamDeniedUuids` for stream links. Admins can run `/ss imports reload` after editing and `/ss imports check <player>` to check an online player.

Explicit [upload and URL import policies](https://github.com/UpperMoon0/Simply-Speakers/blob/main/docs/media-and-emitters.md#restrict-imports) in `config/simplyspeakers-media.properties` override `disableUpload` and `allowRemoteStreams`.

- `speakerRange`: Server ceiling for per-speaker range, from 1 to 512 blocks (default: 64)
- `disableUpload`: Disable in-game uploads
- `allowRemoteStreams`: Whether clients may stream direct `http(s)` MP3/WAV URLs through this server (independent of `disableUpload`, default: off)
- `maxUploadSize`: Maximum upload size in bytes
- `debugLogging`: Enable verbose troubleshooting logs

## Documentation and support

- [User guide and integration reference](https://github.com/UpperMoon0/Simply-Speakers#readme)
- [Release changelogs](https://github.com/UpperMoon0/Simply-Speakers/tree/main/changelog)
- [Join the Discord community](https://discord.gg/4vD9WuT2As)
- [Report bugs on GitHub](https://github.com/UpperMoon0/Simply-Speakers/issues)

## Updating an Installation

Check your selected release's loader metadata and versioned changelog for
exact minimum OpenUI and PacketWeave requirements. Install matching mod
jars for your Minecraft version and loader. When media packet or receipt
formats change, update clients and server together. Mixed protocol
generations may be incompatible. Existing libraries and completed audio
caches remain usable unless the release notes state otherwise.

Servers can restrict file uploads and new audio URLs independently. Library contents belong to each player. The built-in AAC-LC decoder plays supported M4A uploads without conversion. See the [configuration guide](https://github.com/UpperMoon0/Simply-Speakers/blob/main/docs/media-and-emitters.md).
