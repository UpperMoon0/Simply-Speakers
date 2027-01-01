# Simply Speakers

See [media and emitter configuration](docs/media-and-emitters.md) for operator-only imports, empty libraries, map audio, native AAC-LC M4A playback and moving speakers.

[![CurseForge downloads](https://cf.way2muchnoise.eu/1267397.svg)](https://www.curseforge.com/minecraft/mc-mods/simply-speakers)

Simply Speakers is a Minecraft mod that allows players to play custom audio files in-game using placed and portable speakers.

![A speaker on a stone stand in front of the Summit Lodge wall display](docs/assets/showcase/lodge-speaker.png)

*The speaker faces the room. The mountain scene behind it uses Simply Screens.*

## Features

* **Portable Speaker**: Carry custom spatial audio in your inventory using the same Library, Playlist, Queue, transport, Settings and access controls. Nearby players hear the moving source. See [portable speaker behavior](docs/portable_speaker.md).
* **Speaker Block**: Plays custom audio with configurable range, volume and direction.
* **Proxy Speaker Block**: Sync audio playback across multiple locations by linking to a main Speaker.
* **Custom Audio**: Upload or manually add MP3, WAV and AAC-LC M4A files.
* **Per-Speaker Audio Settings**: Fine-tune max volume (0-100%), max range (1-512 blocks), and audio dropoff (0-100%) per speaker.
* **Speaker Controllers**: Link dedicated controllers by Speaker ID for buttons, announcements, lever playback, and analog volume. Each controller has one job and accepts input from any side.
* **In-Game Guide**: An optional Patchouli book in the Simply Speakers creative tab documents setup, playback, automation, permissions, and integrations.
* **Playback priority**: Fade town music out inside a building, or choose **Always mix** to keep a sound audible alongside other networks. See [overlapping speakers](docs/listener_audio.md#overlapping-speakers).
* **Distance fade (%)**: The existing per-speaker setting lowers volume as you move farther away.
* **Timed entry/exit fades (ms)**: New local listener settings control how long volume takes to ramp up when entering audible range and down when leaving. They work independently of Distance fade (%). See [listener audio preferences](docs/listener_audio.md).
* **Sound Physics Remastered**: Mono and stereo playback support wall muffling and reflections on [compatible Minecraft versions and loaders](docs/media-and-emitters.md#client-acoustics). Pack makers can [set processing limits](docs/listener_audio.md#modpack-configuration).
* **Optional Stereo Playback**: A local listener setting preserves left/right channels while retaining network range and gain. Positional mono remains the default. See [listener audio preferences](docs/listener_audio.md).
* **Repeat Playback**: Use the player bar to repeat the current track or the active playlist. Queued requests play once and take priority.
* **Moving Speakers**: Speakers follow moving physics bodies with Sable or Valkyrien Skies 2 on compatible builds. See [ship assembly and compatibility](docs/media-and-emitters.md#ships-and-physics-bodies).
* **Cross-Platform**: Supports Fabric, Forge, and NeoForge across multiple Minecraft versions.
* **Playlists & Queues**: Named saved playlists with create, rename, duplicate and delete controls, shuffle, repeat, and a one-shot play-next queue.
* **Transport Controls**: Pause/resume (position-preserving), seek, restart, next/previous from GUI, redstone, commands, or code.
* **CC:Tweaked Integration** (optional): Main Speakers expose playback, queues, saved playlists, audio settings and events. See the [Lua API reference](docs/cc_api.md).
* **Named Networks & Commands**: Name your speaker networks and drive them with `/simplyspeakers` (`/ss`) or the public Java API.
* **Library Organization**: Display names, categories, and tags for your audio library.
* **Ownership & Access**: Public, trusted, owner-only, or operators-only control per network.
* **Directional Audio**: Focus sound into a cone in front of the speaker with adjustable directionality, angle, and rear attenuation.
* **Internet Streams**: Play direct `http(s)` MP3/WAV stream URLs live.

## Supported Platforms

Simply Speakers provides ten configured builds for **Fabric, Forge and NeoForge**, including standalone legacy and modern ports. See the [native target guide](docs/requested-generations.md) for target-specific support and verification. Choose a
file matching your Minecraft version and loader from the [release files](https://github.com/UpperMoon0/Simply-Speakers/releases) or your mod
distribution's file filters. Optional integrations are available only on
compatible builds, not on every loader.

## Zone preview and integration compatibility

The shader-based range preview uses world-space GPU guides and retains the HUD. The world guide is drawn after world composition; shader installation alone does not disable it. Check the release notes for shader, loader and moving-body compatibility.

Sable is optional on the compatible Fabric and NeoForge targets; accepting a newer version in loader metadata does not guarantee compatibility with its runtime API. Install matching native OpenUI MC and PacketWeave dependencies as specified by the selected release.

## How it works

1. **Main Speaker**: Controls audio playback state (play, pause, stop) and stores the selected audio file and settings.
2. **Proxy Speakers**: Place anywhere and link to a main Speaker by setting the same Speaker ID in their configuration interface.
3. **Synchronization**: When the main Speaker starts playback, all linked Proxy Speakers begin playing the same audio at the same position.
4. **Redstone Control**: Link Speaker Controllers by Speaker ID and choose one job on each. Speakers and proxies ignore direct redstone input.
5. **Range & Dropoff**: Audio fades with distance based on each speaker's configurable max range and dropoff curve.

Opening Minecraft's actual singleplayer pause menu pauses custom audio and the playback clock together, then resumes the same track. Menus that do not pause the world, including the speaker interface and ordinary multiplayer menus, leave playback running.

Open **Library** to search your tracks, start playback and adjust the volume.

![The Library with track search, playback controls and volume](docs/assets/ui-audit/library-dark.png)

### Preview the listening area

Choose **Settings → Speaker → Preview audio zone**. The white lines show where the speaker points. The cyan outline marks the maximum range. Walk around the preview to check coverage before placing a proxy.

![A speaker at Summit Lodge with a white directional cone and colored distance rings on the floor](docs/assets/showcase/directional-preview.png)

## Audio Settings

Each speaker network and individual proxy has its own settings:

| Setting        | Range      | Description                                               |
|----------------|------------|-----------------------------------------------------------|
| Max Volume     | 0% – 100%  | How loud the speaker is at the source                     |
| Max Range      | 1 – 512    | Maximum distance (in blocks) the audio can be heard       |
| Audio Dropoff  | 0% – 100%  | 0% = uniform volume at all distances; 100% = linear fade  |

## Access and streams

Open **Settings → Access** to see your rights and change the control policy. Nearby listeners can hear the speaker under every policy. Public control is the default. Trusted players can use playback and sound settings in Trusted mode. Owners and operators can assign roles or transfer ownership. Transfer clears all trust and roles.

In **Player and team roles**, type an online name or UUID, or choose a Minecraft team or FTB party you belong to. Choose **Controller** for playback and volume, **Editor** to include range and falloff, or **Manager** to also manage policies, trust and links. Control and editing roles apply in Trusted mode. Management rights remain available under every policy. A direct role replaces individual trust. When multiple grants apply, the highest role wins.

FTB Teams is optional. The speaker follows the selected party UUID and checks membership on the server. Leaving the party removes that grant. An unavailable party grants nothing. Minecraft teams follow the scoreboard name and online membership. Revoke the role to stop following the team. Personal playlists remain private.

![Player and team roles showing the Aurora FTB party with the Editor role](docs/assets/showcase/ftb-editor.png)

Both Simply Speakers and Simply Screens use **Public**, **Trusted players**, **Owner only**,
and **Operators only**. Operators retain administrative access in every mode. Owner only
allows the owner plus that operator override; Operators only excludes non-OP owners from
playback control. Owners still retain access management and can change the mode back.
Screens applies these same rules separately to viewing and content control; speaker hearing
remains range-based and unrestricted by the control mode.

Use **+ Add audio** in Library to upload an MP3, WAV or AAC-LC M4A file or add a **Direct audio URL**. The URL option appears only when remote streams are enabled by the server. Enter a public HTTP(S) MP3/WAV file URL (up to 256 characters) and an optional name, then select **Add to Library**. YouTube and Spotify page links are not supported.

Saved links belong to your server-side Library and use the same Play, Queue and playlist actions as uploaded files. Importing never starts playback. Each listener connects directly to the URL when played. Removing a link only removes your Library bookmark; saved playlists and running playback remain intact. Upload permission is independent of remote-stream policy.

## Adding Audio Files

### In-Game Upload
Right-click a Speaker, click the upload button, and select an audio file. Use MP3, WAV or AAC-LC M4A files within the server upload limit. See [media settings and Create trains](docs/media-and-emitters.md).

### Manual Installation
Audio files are stored in `simply_speakers_audios/` inside your world's save folder.

1. Generate a UUID (e.g. from [uuidgenerator.net](https://www.uuidgenerator.net/)).
2. Keep the original extension and rename your file to `<your-uuid>.mp3`, `<your-uuid>.wav` or `<your-uuid>.m4a` and place it in the `simply_speakers_audios/` folder.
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

## Personal listening settings

Open any main or portable speaker, choose **Settings**, then **Your listening settings**.
Stereo playback, entry/exit fade durations (0-5000 ms), and the audio-cache disk budget
(64-4096 MiB) apply only to you across all speakers. Read-only users can change them too.
Changes save automatically on your device and survive reconnecting, switching servers and
restarting the game. Stereo applies to newly started playback; stop and play again to apply now. Fades apply immediately.

The existing **Distance fade (%)** slider changes volume with distance for one speaker.
The new entry/exit durations control timed transitions when crossing audible range;
setting either duration to 0 disables only that timed transition. Stereo preserves left/right
channels and centres playback on you while range and cone attenuation still apply.
Existing personal values are imported from the old mod config once; afterward the UI owns them.
See [the settings audit](docs/settings.md) for personal, speaker and administrator settings.

## Administrator configuration

Edit the mod config file to adjust:
Explicit [upload and URL import policies](docs/media-and-emitters.md#restrict-imports) in `config/simplyspeakers-media.properties` override `disableUpload` and `allowRemoteStreams`.

- `speakerRange`: Server ceiling for per-speaker range (1–512, default: 64)
- `disableUpload`: Disable the in-game upload feature
- `allowRemoteStreams`: Whether clients may stream direct `http(s)` MP3/WAV URLs through this server (independent of `disableUpload`, default: off)
- `maxUploadSize`: Maximum file size for uploads in bytes
- `debugLogging`: Enable verbose logging for troubleshooting

### Per-player import permissions

To let selected players upload files without giving them operator privileges, put these settings in `config/simplyspeakers-media.properties` on the server. Replace the example UUID with a player UUID from your server.

```properties
uploadPolicy=ALLOWLIST
uploadAllowedUuids=12345678-1234-4234-8234-123456789abc
uploadDeniedUuids=
remoteStreamPolicy=DISABLED
remoteStreamAllowedUuids=
remoteStreamDeniedUuids=
```

The first three keys govern files. The last three govern stream links. Use comma-separated full UUIDs. **EVERYONE** keeps access open except for denied players. **OPERATORS** includes operators and listed players. **ALLOWLIST** requires an entry for each uploader, even operators. **DISABLED** blocks everyone. Denials override grants, even for operators. An invalid UUID list disables that operation. Omitting the policy uses the legacy setting. Use authenticated player UUIDs for these lists. A list alone does not enable a disabled feature.

Admins can run `/ss imports` for policy names and list counts, `/ss imports check <player>` for an online player, and `/ss imports reload` after saving the file. A missing or unreadable file on manual reload disables both operations. Startup defaults remain unchanged. Import rights are separate from media ownership and playback permissions.

## Dependencies

Update the server and all clients together. The access snapshot now carries roles and effective rights. Older clients also cannot decode nonzero priority settings.

- **Architectury API** must match your Minecraft version and loader. The standalone legacy Forge build does not require Architectury.
- **Fabric API** (for Fabric versions)
- **OpenUI MC** is a separate mod. Install it on every client. Only the standalone legacy Forge build also requires it on the server. Fabric dedicated servers can run without OpenUI.
- **PacketWeave**, at the minimum version specified in the [release notes](changelog) or newer, on **both client and server**
- **Patchouli** (optional, matching your Minecraft version and loader; enables the in-game guide and its recipe. Included in development environments for guide verification)

## A CC:Tweaked sound desk

On supported builds, put a computer next to a main speaker and attach a monitor. With **Public** control, the computer can set the volume and range using `simply_speaker`. The monitor shows 65% volume and a 16-block range, read with `getVolume()` and `getRange()`. A Simply Screens display supplies the network name above them.

![A CC:Tweaked monitor beside the speaker shows 65% volume and a range of 16 blocks](docs/assets/showcase/cc-monitor.png)

## Speaker Controllers and Guide

Craft a Speaker Controller with an Audio Circuit, iron ingots, redstone, and a comparator. Give your main speaker a Speaker ID, then enter that ID in the controller. Speakers and proxies ignore direct redstone input; existing native modes are retired. Select one job: play/pause, next, previous, stop, restart, announcement, powered playback, volume, or analog track selection. Place multiple controllers for separate controls without assigning settings to block faces.

Each controller has one job and a fixed input rule. Pulse jobs fire once per rising edge; Play While Powered resumes with power and pauses on release; Volume maps strength 0–15 to a chosen ceiling. Playback and volume may target a network or one loaded proxy by coordinates. Links stay within one dimension and recheck the configuring player's current network rights.

Controllers sharing the same target combine playback inputs with OR and use the highest requested volume. Duplicate pulse commands in one tick execute once. Conflicting pulses use the priority Stop > Announcement > Restart > Toggle > Select track > Next > Previous, with the lowest packed block position resolving equal-priority sources. Different target IDs and individual proxy outputs remain independent. Powered playback applies when the combined input changes; holding power does not restart finished tracks or undo a later Stop pulse or manual transport.

Unloading, removal, retargeting and revoked permissions release continuous inputs. Controller volume overrides are transient and preserve saved manual volume across restart; removing the last volume controller restores it. Removing the last proxy playback controller enables that output. Removing a network playback controller leaves its current transport state. Loading a powered pulse controller does not generate a fresh pulse. Manual player transport remains available.

Announcement plays an owned local clip once, even when the network loops or has a playlist. Choose whether another pulse restarts the same active announcement or is ignored. It replaces current playback and stops at the end; it does not resume the previous sound. Internet streams cannot be announcements because their duration is unknown.

Find **Simply Speakers Guide** in the mod creative tab, or craft it from a book and an Audio Circuit. Its 23 chapters cover every player-facing feature, with controller examples, administration details, and troubleshooting.

### Optional integrations

- **Sable**: Enables spatial audio for speakers on compatible moving physics bodies. Match its release to the corresponding Simply Speakers loader build. New, incompatible API generations may require a compatibility update.
- **[Create trains](docs/media-and-emitters.md#create-trains)**: Mount speakers, proxies and controllers on moving carriages. See the linked guide for supported Create builds and experimental limitations.
- **Create Aeronautics**: Optional on compatible builds for physics-body gameplay. It is not required for Simply Speakers or basic Sable integration.

Sable Companion is bundled with Simply Speakers, and Sable's official jar includes its physics backend. Do not install either component separately.

## Building from Source

1. Clone the repository.
2. Run `gradlew.bat build` (or `./gradlew build` on Linux/Mac).
3. JAR files are located in each subproject's `build/libs/` directory.

To target a specific module, run `./gradlew projects` to inspect
the configured targets, then `./gradlew :<module>:build`. Standalone
legacy or generated ports have their own wrappers and instructions.

Some development runtimes load optional CC:Tweaked and moving-physics
dependencies from sibling checkouts. These are **development-only** and are
not bundled in release jars. Build the matching sibling projects and supply
their jars through the dependency paths defined by the selected loader
build. The exact integration matrix is defined by the build configuration.

To run all version-independent tests:

```bash
./gradlew testAllVersions
```

## Mod Structure

The project has shared logic, loader-specific entry points, and standalone
generation targets.

| Directory pattern | Purpose |
|---|---|
| `common/` | Shared pure Java audio and state logic |
| `common-*/` | Minecraft-specific shared code |
| `shared/` | Cross-loader APIs and verification |
| `fabric-*/`, `forge-*/`, `neoforge-*/` | Loader entry points and standalone ports |
| `tools/` | Build, generation and regression tooling |

Use the actual directory names or Gradle project listing from your checkout.

## Changelog

See the versioned release notes in the [changelog directory](changelog/).

## Contributing

Contributions are welcome! Please feel free to submit a pull request or open an issue.

### Player, playlists, and queue

Player controls use 16×16 icons inside 24×24 buttons, rendered from 64×64 textures, including distinct repeat and shuffle states with hover descriptions. The Queue tab omits redundant headings and hides Clear queue when no temporary requests exist.

Saved playlists belong to each player and are available at any speaker they can control.
Speaker networks keep independent playback copies and temporary queues. Browsing or editing
another list leaves playback running; playing a list or entry preserves queued requests.

Queued requests play once before the saved source resumes at its remembered position, even
when Repeat Current Sound is enabled. Play Next inserts at the front; Add to Queue appends.
Clearing the queue keeps saved lists. Deleting the playing list stops its source but keeps
requests; every saved list can be deleted without deleting recordings.

Each player can save 16 lists, 256 entries per list and 512 entries total. Names must be
unique and contain 1–64 characters. Legacy network lists migrate to their owner.

Display name is a label for listings and commands. Speaker ID links speakers, proxies and
controllers within one dimension; a blank ID makes a speaker standalone.

Volume, range, Distance fade (%) and directional controls apply live. The 30-second audio-zone
preview shows a cyan range sphere, white forward/cone guides and green-to-amber spatial gain.
A north-up map marks your listening position in gold and reports 3D distance and spatial volume
as you walk. Cone guides mark the start of rear attenuation, not a hard cutoff. The meter excludes
output volume, game volume, mute and timed entry/exit fades. Opening a menu dismisses the preview.
Proxies have independent volume, range and Distance fade (%); directional settings follow the linked
speaker and use the proxy's own facing.

### Shared crafting ingredient

Craft an **Audio Circuit** with two copper ingots, two redstone dust and one
amethyst shard to make four circuits. Place redstone above and below the shard,
and copper to its left and right. Speakers, proxy speakers, redstone controllers
and the guide book each consume a circuit, giving their recipes a mod-specific
ingredient. The circuit is also in the Simply Speakers creative tab.
The guide's first chapter shows its crafting recipe.

### Coordinated client/server upgrades

Install matching PacketWeave jars on clients and servers. When Speakers or
PacketWeave changes media packet or receipt formats, upgrade the server and
clients together; different protocol generations may not interoperate.
Saved libraries and completed caches remain usable unless the release notes
explicitly state otherwise. Check the selected jar's loader metadata and the
versioned [changelog](changelog/) for exact dependency floors and release
order, rather than relying on pinned numbers in this overview.

### Sable compatibility policy

Sable is an **optional** integration. Loader metadata declares a minimum required Sable version, not a major-version ceiling. The adapter uses the pinned Sable Companion API; loader acceptance alone does not certify future Sable API or gameplay behavior. Test plot/sublevel transforms against newer Sable releases before claiming runtime support.

## License

Simply Speakers, including its code and assets, is licensed under the [GNU General Public License, version 3 only](LICENSE) (GPL-3.0-only). Third-party components retain their own licenses, including the [JAAD decoder](gradle/JAAD-LICENSE.txt).
