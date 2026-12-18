package com.nstut.simplyspeakers.client;
import com.nstut.packetweave.api.OutboundTransfers;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BoundDownloadTest {
    @Test void bothPeersFinishWithoutGameThreadDispatch() throws Exception {
        byte[] fixture = new byte[480044];
        new Random(1L).nextBytes(fixture);
        Path source = Files.createTempFile("transfer", ".wav");
        Files.write(source, fixture);
        ExecutorService disk = Executors.newSingleThreadExecutor();
        try {
            OutboundTransfers sends = OutboundTransfers.shared();
            CompletableFuture<Void> done = new CompletableFuture<>();
            CountDownLatch both = new CountDownLatch(2);
            for (int i = 0; i < 2; i++) {
                Object peer = new Object();
                UUID id = UUID.randomUUID();
                DownloadWindow window = new DownloadWindow();
                ByteArrayOutputStream copy = new ByteArrayOutputStream();
                assertTrue(sends.start(peer, id, source, fixture.length, Runnable::run, (index, total, chunk) -> {
                    long credit = window.submit(index, chunk.length, 4096, fixture.length, index == total - 1,
                            disk, () -> copy.write(chunk, 0, chunk.length),
                            () -> sends.acknowledge(peer, id, copy.size()));
                    if (credit > 0) sends.acknowledge(peer, id, credit);
                }, error -> {
                    if (error != null) done.completeExceptionally(error);
                    if (!Arrays.equals(fixture, copy.toByteArray())) done.completeExceptionally(new IOException("mismatch"));
                    both.countDown();
                    if (both.getCount() == 0) done.complete(null);
                }));
            }
            done.get(30, TimeUnit.SECONDS);
        } finally {
            disk.shutdownNow();
            Files.deleteIfExists(source);
        }
    }
}
