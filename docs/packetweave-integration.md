# PacketWeave integration

Simply Speakers uses PacketWeave for receipt-paced audio transfers.
Install the compatible PacketWeave jar declared by your selected loader
build on **both client and server**. When a release changes transfer or
receipt formats, update Speakers and PacketWeave together on all endpoints.
Exact version requirements and release ordering belong in loader metadata
and the versioned changelog.

## Development
[Stage the verified Maven binaries](requested-generations.md#verified-maven-dependencies)
before invoking Gradle. The core API is compile-only in the production
modules. Game launches use the matching standalone native mod.

## Upload contract
The authenticated owner and transaction identify an upload. The server admits
at most five uploads and one per owner, including final validation. The client
has one 4,096-byte chunk outstanding, indexed from zero. Empty, oversized,
duplicate and out-of-order packets are rejected. Chunk packet decode is bounded.

A response with a positive chunk size approves a transfer. A response with
allowed=true, chunk size zero and a cumulative byte count is a write receipt.
The client ignores duplicate/stale/out-of-window receipts and waits on a worker,
never on the game thread. The server writes and closes files on PacketWeave's
dedicated worker; main-thread callbacks only send packets. The final receipt
precedes the terminal audio-validation acknowledgement.

The disk writer retains at most five queued chunk arrays plus the current worker chunk
(24,576 bytes of payload, plus bounded transient packet/copy allocations), rather than a whole audio file.
Slow writes reduce throughput instead of growing queues. File opening, disk
writes, partial-file deletion and expiry cleanup run off the server thread.
The per-chunk acknowledgement naturally limits ordinary gameplay-thread dispatch.
Untrusted connections still need the loader/server's ordinary packet flood policy.

Cancellation on disconnect, disabled-upload policy, invalid data, idle timeout
or shutdown stops admission immediately. Cancellation wins until the worker atomically
claims the terminal commit after validation and duration calculation. A commit already
claimed finishes off-thread even if disconnect/shutdown follows; shutdown drains these
commits without blocking the server. Unpublished files use unique paths and remain owned
by PacketWeave until manifest persistence succeeds. Persistence failure propagates and
cleanup is retried without exposing a manifest entry. File cleanup occurs after any current
filesystem call returns. Final audio validation is serialized on the upload
worker, isolated from the download executor. Uploads and downloads use PacketWeave's
shared receipt-paced scheduler: at most two active sends per authenticated connection
across Screens and Speakers, 32 globally, and one outstanding 4 KiB chunk per send.
There is no waiting send queue. A worker waits for a receiver receipt after each
chunk; game-thread dispatch and keepalives remain free to progress. A stalled
receipt or dispatch times out after ten seconds. This deliberately trades media
throughput for bounded game-connection backlog. Audio-specific cache/playback
state remains here.

## Deferred playback downloads

The first receipt waits for the client to open the partial file and write the
first chunk. For subsequent chunks, the client validates each chunk and sends
a cumulative receipt when the FIFO disk executor accepts the write. At four pending writes per transfer
(16 KiB), the receipt waits for the writer to catch up. The last receipt always
waits for cache publication. A failed write cancels the transfer. The client
checks the connection before sending receipts, and the server signals only
the matching PacketWeave gate from the packet handler. Player lookups and
outbound dispatch stay on the server thread.

The client keeps its own queue of pending tracks. Discarding a stopped request
or failing to start it clears its busy-retry count so a later play can request
the same track again.

A playback grant lasts 120 seconds. During listener scans the server refreshes
a local track's grant when it has at most 60 seconds left and the listener
remains subscribed. Listeners leaving in that scan receive no renewal. Existing
grants expire normally. The owner can still download their own track.

An empty chunk with index `-1` signals a busy or transiently failed transfer
eligible for bounded retry. Index `-2` ends the request without retry when
access has expired or the track is unavailable. This includes a missing file
reported by PacketWeave after it accepts the request. Both results apply only to the matching
connection and transfer ID.

## Verification
PacketWeave tests cover 60 MiB receive/content parity, an intentionally blocked
writer, fixed session/owner/window limits, ordering/replay, existing-file safety,
disconnect, expiry and shutdown cleanup. These are JVM/disk regression tests,
not multiplayer tick-time measurements.

Before playback, both clients report that the world has loaded, the loading
screen has closed and the audio context is available. Each client and then
the server must observe at least 40 separate tick intervals over five seconds.
Catch-up ticks less than 25 ms apart do not count. A stall over 500 ms restarts
the readiness check. The existing harness timeout includes this preparation.
The server checks both connections before starting the transfer clock. The two
clients use 480 × 270 windows with a four-chunk render distance so software
rendering leaves CPU time for packet handling on a shared worker.

The fixture serves an uncached 480,044-byte WAV to both real clients. It contains
120 seconds of nonzero 2 kHz, mono 16-bit PCM, preserving seek and context-reload
coverage while using only 118 receipt windows. At a conservative 100 ms per window,
the transfer needs about 12 seconds; a 60 MiB fixture would need 15,360 windows and
at least 768 seconds even at one 50 ms tick per receipt. Each client must
report `SIMPLYSPEAKERS_DOWNLOAD_PLAY_PASS` with download time and request-to-decoded
OpenAL playback time, within the isolated fixture's 30-second budget. A cached
playback or server-only dispatch timing cannot satisfy this marker. The server waits
for both authenticated fixture connections to report their own initial decoded
playback before advancing pause/seek/restart controls. That readiness barrier has
its own fixed 30-second deadline and never resets either client's latency clock.

The two-player live harness uploads the same bounded, valid WAV using real
request/data/receipt packets while the second player exercises spatial playback.
It requires `SIMPLYSPEAKERS_CLIENT_UPLOAD_PASS` and
`SIMPLYSPEAKERS_SERVER_UPLOAD_PASS`, reporting sampled completed server tick
p50/p95/max before, during and after the upload. Run
`python3 tools/verify.py live --target <loader-target>`.

For constrained disk/network profiling, record the Minecraft version, loader, mod versions,
player count, disk/network limits and a server profiler trace. Upload a 60 MiB
valid WAV with another player moving/interacting. Record tick-time p50/p95/max
for idle baseline, transfer, validation and recovery, and repeat with multiple
uploaders and constrained disk/network. Compare against a previous release in a separate
test world under the same conditions; do not infer live TPS from the regression suite.
