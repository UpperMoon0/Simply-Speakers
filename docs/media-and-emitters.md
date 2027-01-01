# Media and emitter configuration

These features require matching Simply Speakers builds on both sides. The Library response adds permission flags and the play packet can include a world origin. Use `/ss imports reload` for media permissions. Restart the game or dedicated server for other file changes.

## Restrict imports

Create `config/simplyspeakers-media.properties` in the server or single-player instance. A public server can allow only operators to upload files and prohibit remote streaming.

```properties
uploadPolicy=OPERATORS
remoteStreamPolicy=DISABLED
```

Each setting accepts `EVERYONE`, `OPERATORS`, `ALLOWLIST` or `DISABLED`. Omitted values inherit `disableUpload` and `allowRemoteStreams` respectively. Explicit values override those switches. Invalid values disable the corresponding feature. Enabling a remote policy allows clients to connect to remote hosts for playback. The existing URL checks still apply.

See [per-player rules and live reload](../README.md#per-player-import-permissions) for the UUID keys and command examples.

Operators use the same native check as speaker administration. Ownership, speaker controls and size limits still apply. In operators-only mode, automation cannot introduce a new URL. Existing selections still use their normal access rules. Reopen the Library after an operator change to refresh the buttons. The server checks upload access at request, chunk and publication time.

### Empty library on a hosted server

Check that the server and client both have the same mod build and PacketWeave. The Library lists your own recordings for this world. Another player's uploads or files on your computer do not automatically appear. Check the import permissions above. On an Aternos server that still shows an empty list, collect the game version, loader, mod versions and both logs from the same upload attempt. No Aternos-specific failure has been reproduced.

## Pack audio

Use one of these layouts for a preconfigured map.

- To retain ownership and Library entries, ship the world's `simply_speakers_audios` directory with its manifest and matching media together.
- To seed ownerless tracks, put `<uuid>.mp3`, `<uuid>.m4a` or `<uuid>.wav` in `config/simplyspeakers-audio/` on the server or in the single-player pack. Match each UUID to the map's saved speaker or playlist. In the distribution copy, omit both the corresponding world media file and its manifest entry. Keep the original world intact.

Seeding skips IDs already in the manifest, even if the media file is missing. It also skips files already in the world library. An ownerless track can play from an existing selection but does not appear in a player's personal Library. See the [manual import instructions](../README.md) for assigning ownership.

## M4A files

Select an M4A file in **Add audio**. Simply Speakers uploads the original file and decodes AAC-LC directly during playback. The server upload limit applies to the original bytes. No external executable or JVM option is required.

Use unencrypted, non-fragmented M4A files with one mono or stereo AAC-LC audio track. The reader supports a single media data box and a single optional trim edit, up to 500,000 AAC frames and 16 MiB of movie metadata. ALAC, protected files and direct M4A URLs are unsupported. Remote streams still require direct MP3 or WAV links.

## Ships and physics bodies

Valkyrien Skies 2 support is experimental on Fabric and Forge 1.20.1. With Eureka installed, place the speaker on the ship, start playback, then sneak and right-click the helm and select **Assemble**. Playback should continue on the ship without a second copy at the launch point. For testing, use a fresh ship or save a backup first. The fix prevents new duplicate playback and cannot reconstruct tracks already reset by an older build.

Sable uses its own moving-body integration on Fabric and NeoForge 1.21.1. Install the matching Sable build for your loader. Simply Speakers bundles Sable Companion. Create train support is separate from Sable and Create Aeronautics.

## Create trains

Train integration is experimental. Install the matching Create 6 build on the server and clients. Simply Speakers can run without Create. The older 0.5 train API is unsupported.

| Minecraft | Loader | Reference build |
| --- | --- | --- |
| 1.20.1 | Forge | [Create 6.0.8](https://www.curseforge.com/minecraft/mc-mods/create) |
| 1.20.1 | Fabric | [Create Fabric 6.0.8.1](https://www.curseforge.com/minecraft/mc-mods/create-fabric) |
| 1.21.1 | NeoForge | [Create 6.0.10](https://www.curseforge.com/minecraft/mc-mods/create) |

Update Simply Speakers on both sides before using mounted proxy and controller screens on 1.20.1. The carriage sends additional settings when those screens open.

Assemble a main speaker, proxy or redstone controller on a Create train. Right-click it while nearby to open the corresponding screen. The server checks the live carriage position, interaction rights and current network permissions. You can change a link while assembled. A mounted main keeps the placed speaker limit of 256 characters for new network IDs. Handheld speakers store up to 128 characters. Reopen the controller screen to refresh its signal and status.

Named networks are dimension-specific. When a carriage crosses a portal, its main speaker takes a standalone copy of its previous playback, settings and permissions. Proxies and controllers disconnect from the old network. Relink them in the destination dimension.

Controllers sample adjacent power on the carriage and in the world at their current position. For a proxy on the same carriage, use its coordinates from before assembly. Those coordinates stay in the saved configuration. After disassembling at a different location, update the target to its new world coordinates. The mod does not simulate a ticking redstone circuit inside a contraption.

## Map emitters

Create `config/simplyspeakers-emitters.csv` on the server. Use one row per speaker or proxy. Lines beginning with # are comments.

```csv
# dimension,blockX,blockY,blockZ,soundX,soundY,soundZ,restartLoop
minecraft:overworld,10,64,12,80,70,-3,true
minecraft:the_nether,2,64,0,,,,true
```

The first row projects sound from the center of block (80, 70, -3). The physical block at (10, 64, 12) keeps the controls and permissions. Leave all three sound coordinates blank to use the normal position.

Enable restartLoop for a looping speaker to rewind when the next listener enters after the audience empties. Another current listener prevents a rewind. A new track or seek supersedes the pending restart.

## Client acoustics

Pack makers can [configure Sound Physics Remastered](listener_audio.md#modpack-configuration) independently of the server media policies. Stereo and mono share the source budget. Train and ship speakers use the placed speaker setting. Check the [loader matrix](../changelog/0.11.1.md#sound-physics-remastered) before bundling the optional mod.

## Compatibility checks before release

- Repeat on all three Create builds above. Check startup without Create, then install the listed build and assemble a playing main speaker on a train. Check movement, right-click interaction near and far, disassembly, unloading, portals and restart. Relink the main and proxy while assembled, run a controller over a powered block, and verify its saved settings after reload and disassembly. Check for stale audio at the assembly point.
- Each [supported Sound Physics Remastered combination](listener_audio.md#sound-physics-remastered). Play both mono and stereo tracks. Close and reopen a solid wall at fixed distance. Verify that high frequencies recover and distinct left and right signals stay on their original sides. Repeat with a moving portable speaker. Leave `update_moving_sounds=false` at its default. Simply Speakers updates positional emitters itself and uses the block category for Sound Physics calculations only.
- Minecraft 1.20.1 with Valkyrien Skies 2. Compare position and direction on a rotating ship on the client and server. Check the ordinary world fallback without VS2.
- Forge 1.12.2. Play an untagged VBR MP3 followed by another track on a main speaker and proxies. Let the first track end without changing volume. Confirm the next track starts at the expected time. Check the saved duration again after restarting.
- Use a weak connection with a second client downloading a new track. Verify that the first client stays connected, late receipts do not affect a later transfer and a failed transfer can be retried.
