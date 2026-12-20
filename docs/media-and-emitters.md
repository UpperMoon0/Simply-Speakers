# Media and emitter configuration

These draft features require matching Simply Speakers builds on both sides. The Library response adds permission flags and the play packet can include a world origin. Restart the game or dedicated server after editing the files below.

## Restrict imports

Create `config/simplyspeakers-media.properties` in the server or single-player instance. A public server can allow only operators to upload files and prohibit remote streaming.

```properties
uploadPolicy=OPERATORS
remoteStreamPolicy=DISABLED
```

Each setting accepts `EVERYONE`, `OPERATORS` or `DISABLED`. Omitted values inherit `disableUpload` and `allowRemoteStreams` respectively. Explicit values override those switches. Invalid values disable the corresponding feature. Enabling a remote policy allows clients to connect to remote hosts for playback. The existing URL checks still apply.

Operators use the same native check as speaker administration. Ownership, speaker controls and size limits still apply. In operators-only mode, automation cannot introduce a new URL. Existing selections still use their normal access rules. Reopen the Library after an operator change to refresh the buttons. The server checks upload access at request, chunk and publication time.

### Empty library on a hosted server

Check that the server and client both have the same mod build and PacketWeave. The Library lists your own recordings for this world. Another player's uploads or files on your computer do not automatically appear. Check the import permissions above. On an Aternos server that still shows an empty list, collect the game version, loader, mod versions and both logs from the same upload attempt. No Aternos-specific failure has been reproduced.

## Pack audio

For a map with existing recording IDs, distribute `config/simplyspeakers-audio/<uuid>.mp3` or `<uuid>.wav` alongside the instance. Copy the UUID from the map's manifest. The server seeds missing files when it first loads the world. Existing files and manifest entries take precedence. New entries are ownerless so they can back preconfigured playback without being assigned to an arbitrary player's library. To allow manual selection, provision an owner in the world manifest as described in the README.

## M4A files

To opt in, install FFmpeg with libmp3lame on the client and pass the absolute path to its executable in the JVM argument `-Dsimplyspeakers.ffmpeg=/absolute/path/to/ffmpeg`. Select an M4A file through Add audio. The client converts the first audio track to a temporary 128 kbps stereo MP3. The limit applies to the converted file. Conversion is limited to one at a time and two minutes per file. This is lossy conversion. The original stays on disk. Remote streams still require direct MP3 or WAV links.

## Map emitters

Create `config/simplyspeakers-emitters.csv` on the server. Use one row per speaker or proxy. Lines beginning with # are comments.

```csv
# dimension,blockX,blockY,blockZ,soundX,soundY,soundZ,extraRange,volumeMultiplier,restartLoop
minecraft:overworld,10,64,12,80,70,-3,16,1.5,true
minecraft:the_nether,2,64,0,,,,0,1,true
```

The first row projects sound from the center of block (80, 70, -3). The physical block at (10, 64, 12) keeps the controls and permissions. Leave all three sound coordinates blank to use the normal position. A boost adds 0–512 blocks and multiplies volume by 1–4, capped at the server range and full volume. These are map settings. No new item is required.

Enable restartLoop for a looping speaker to rewind when the next listener enters after the audience empties. Another current listener prevents a rewind. A new track or seek supersedes the pending restart.

## Compatibility checks before release

- NeoForge 1.21.1 with Create 6.0.10. Assemble a playing main speaker on a train. Check movement, right-click interaction near and far, disassembly, unloading, portals and restart. Relink while stationary and disassembled. Mounted proxies and controllers still require separate integration.
- Minecraft 1.21.1 with Sound Physics Remastered. Use positional mono. Compare occlusion with a solid wall and an open passage. Check that stereo stays centered. Verify the installed version supports processing moving record sources.
- Minecraft 1.20.1 with Valkyrien Skies 2. Compare position and direction on a rotating ship on the client and server. Check the ordinary world fallback without VS2.
- Forge 1.12.2. Play an untagged VBR MP3 followed by another track on a main speaker and proxies. Let the first track end without changing volume. Confirm the next track starts at the expected time. Check the saved duration again after restarting.
- Use a weak connection with a second client downloading a new track. Verify that the first client stays connected, late receipts do not affect a later transfer and a failed transfer can be retried.
