# Player UI and audio verification for PR #54

## Player controls

All ten native targets ran with OpenUI MC 0.0.20 on Windows. Each cell counts four views (Library, Playlists, Queue and Settings) in dark and light themes. The [case list](assets/player-audit/cases.csv) records the actual PNG dimensions, GUI scale and SHA-256 for each of the 232 captures. No target was skipped.

| Target | 640 × 480, scale 2 | 1280 × 720, scale 2 | 1920 × 1080, scale 3 |
| --- | ---: | ---: | ---: |
| Forge 1.12.2 | 8 | not run | 8 |
| Fabric 1.16.5 | 8 | 8 | 8 |
| Forge 1.16.5 | 8 | 8 | 8 |
| Fabric 1.20.1 | 8 | 8 | 8 |
| Forge 1.20.1 | 8 | 8 | 8 |
| Fabric 1.21.1 | 8 | 8 | 8 |
| NeoForge 1.21.1 | 8 | 8 | 8 |
| NeoForge 26.1.2 | 8 | 8 | 8 |
| Fabric 26.2 | 8 | 8 | 8 |
| NeoForge 26.2 | 8 | 8 | 8 |

The native fixture seeds a playlist and queue without connecting to a server. In each view it checks transport button dimensions and tooltips, clicks shuffle, focuses it and uses Enter to switch it back. It then removes control permission and checks that the disabled button cannot take focus or change shuffle. The shared fixture also drags the seek bar in Library and checks layout bounds. Forge 1.12.2 uses its own LWJGL 2 fixture. It checks that Settings mounts the priority slider.

The first Windows runs exposed a stale initial GUI scale and a 1061-pixel framebuffer on some decorated windows. The fixture now checks the logical size and removes window decorations for the vector audit. The 1.12.2 fixture now supplies a speaker even without a world, flushes layout before testing hit targets and uses a separate Gradle launch that preserves the game exit status.

Representative captures include [Library on Forge 1.12.2](assets/player-audit/forge-1.12.2-library.png), [Playlists on NeoForge 26.2](assets/player-audit/neoforge-26.2-playlist.png), [Queue on Fabric 1.16.5](assets/player-audit/fabric-1.16.5-queue.png) and [Settings on Forge 1.20.1](assets/player-audit/forge-1.20.1-settings.png).

### Reproduce the UI checks

Use the repository Java toolchains and staged OpenUI and PacketWeave dependencies. Run each launch separately in a disposable game directory. Look for the per-case marker and the final `SIMPLYSPEAKERS_UI_AUDIT_PASS` marker, a successful Gradle exit and PNG files in the run directory’s screenshots folder.

1. For the root Gradle projects, run the selected loader with `gradlew.bat :fabric-1.21.1:runClient -PuiPreview=true -PuiAuditGroup=vectors`. Substitute each 1.20.1, 1.21.1 or 26.1.2 target from the table.
2. For standalone 1.16.5 and 26.2 projects, set `JAVA_TOOL_OPTIONS` for the launch to include `-Dsimplyspeakers.uiPreview=true -Dsimplyspeakers.uiAuditGroup=vectors`. Run the module wrapper with `runClient -PopenuiJar=<absolute path>`. Forge 1.16.5 also uses `--init-script ../tools/forge_1165_repositories.gradle`. Clear the two audit properties afterward.
3. From forge-1.12.2, use Java 8 with JAVA17_HOME set. Run `gradlew.bat runPlayerUiAudit -PopenuiJar=<absolute path>` and repeat with `-Pui1080=true`. Captures go under run/player-ui-audit.
4. On Fabric 1.21.1, change the audit group from vectors to priority. Four additional cases click a positive level and then [Always mix](assets/player-audit/priority.png) and verify the localized tooltip at 640 × 480 and 1280 × 720 in both themes.

## Overlapping tracks

The shared tests cover independent indoor and outdoor decisions, ties, opt-out, muted and stopped tracks, fades, persistence and playback packets. The adapter test moves the building source across the range boundary relative to a fixed listener, verifies both gains at the mocked OpenAL boundary and checks that neither source is replaced.

A local Fabric 1.21.1 server ran two clients with temporary logging of OpenAL source IDs and gains on the null driver. Two town emitters shared a looping fixture at priority 0 and range 64. A separate building network played the same fixture at priority 5 and range 6. Swapping player positions swapped which client had zero town gain. The outside gain stayed at 0.549. Muting the building restored indoor town gain to 0.751. Equal priorities and Always mix both gave nonzero gains for both indoor sources. Resetting town priority to 0 suppressed the indoor town track again. Stopping the building then removed its source and restored town playback. Both clients kept the same town source ID throughout.

The [gain samples](assets/player-audit/priority-gains.csv) show the last reading logged for each client within selected 20-tick windows. The indoor position was x = 6.5, the outdoor position x = 20.5. A source ID of -1 means no active source.

To check in game, play two loops with separate IDs at priority 0. Leave one listener outside the building and walk the other inside. Both tracks mix inside. Set the building to 1, then leave and re-enter. The outdoor listener should hear uninterrupted town music and the indoor listener should hear the crossfade. Swap listeners. Mute or stop the building to restore the town track. Set the town to Always mix to hear both. Add a linked proxy to confirm a single network source.

## Minecraft 1.12.2 startup and reload

The Cleanroom 0.7.21-alpha patched game classes use a direct loaded-field write in SoundManager$1.run. Forge uses a synthetic setter on SoundManager. Both retain the unload hook. LWJGLy creates a fresh wrapper for each context lookup, so readiness now compares native handles through ALCcontext.equals.

| Integrated client | First decoded bytes | Decoded after reload | Context epoch | Playback generation |
| --- | ---: | ---: | --- | ---: |
| Forge 14.23.5.2864, Java 8 | 132300 | 129748 | 2 → 3 | 1 |
| Cleanroom 0.7.21-alpha, Java 25 | 132300 | 132300 | 2 → 3 | 1 |

Both clients reached the main menu, launched a disposable world and played the WAV fixture through a speaker and proxy. Reload replaced the resource and restored one playing source. The OpenAL null driver verifies playback state without measuring physical audibility. The minimal Cleanroom profile used OpenUI 0.0.20 and PacketWeave 0.1.7 with the optional Fugue/Scalar presence check disabled. The original 169-mod pack and OptiFine were not tested.

On Forge run `gradlew.bat runGamePauseAcceptance -PsoundReloadAcceptance=true -PopenuiJar=<absolute path>` from forge-1.12.2. For a packaged Cleanroom client use an isolated test profile named SSPauseClient with `-Dsimplyspeakers.gamePauseAcceptance=true -Dsimplyspeakers.soundReloadAcceptance=true`. Keep the client focused or turn off pause on focus loss in that profile. Require both `SS_SOUND_BEFORE_RELOAD` and `SS_SOUND_RELOAD_PASS` with a clean exit.
