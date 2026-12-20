package com.nstut.simplyspeakers.audio;

import net.sourceforge.jaad.aac.Decoder;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Non-fragmented AAC-LC. Keep only bounded sample tables and one decoded frame in memory. */
public final class M4aAudio extends InputStream {
    private final RandomAccessFile input;
    private final boolean stereo;
    private final byte[] pcm = new byte[4096];
    private int cursor, limit, frame, rate, channels;
    private int[] sizes;
    private long[] offsets;
    private long start, end;
    private Decoder decoder;

    private M4aAudio(RandomAccessFile input, boolean stereo) {
        this.input = input;
        this.stereo = stereo;
    }

    public static AudioInputStream open(File file, boolean stereo) throws IOException {
        M4aAudio stream = new M4aAudio(new RandomAccessFile(file, "r"), stereo);
        try {
            stream.index();
            stream.nextFrame(); // Validate actual AAC, including uploads with a valid container but no audio.
            return new AudioInputStream(stream, new AudioFormat(stream.rate, 16, stream.channels, true, false),
                    stream.end - stream.start);
        } catch (IOException | RuntimeException failure) {
            stream.close();
            throw new IOException("Invalid or unsupported AAC M4A", failure);
        }
    }

    public static float duration(File file) {
        try (AudioInputStream audio = open(file, false)) {
            return audio.getFrameLength() / audio.getFormat().getSampleRate();
        } catch (IOException failure) {
            return 0;
        }
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException("Invalid M4A sample table or unsupported codec");
    }

    private static int type(String name) {
        return ByteBuffer.wrap(name.getBytes(StandardCharsets.US_ASCII)).getInt();
    }

    // Always slice to the containing box. A truncated table cannot borrow bytes from a sibling.
    private static ByteBuffer find(ByteBuffer parent, String name) throws IOException {
        int wanted = type(name);
        while (parent.remaining() >= 8) {
            int size = parent.getInt();
            int kind = parent.getInt();
            require(size >= 8 && size - 8 <= parent.remaining());
            ByteBuffer body = parent.slice();
            body.limit(size - 8);
            parent.position(parent.position() + size - 8);
            if (kind == wanted) return body;
        }
        return null;
    }

    private static ByteBuffer box(ByteBuffer parent, String name, int skip) throws IOException {
        ByteBuffer copy = parent.duplicate();
        copy.position(skip);
        ByteBuffer body = find(copy, name);
        require(body != null);
        return body;
    }

    private void index() throws IOException {
        long length = input.length();
        long first = -1, last = -1;
        ByteBuffer movie = null;
        int boxes = 0;
        for (long pos = 0; pos < length;) {
            require(++boxes <= 4096);
            input.seek(pos);
            long size = Integer.toUnsignedLong(input.readInt());
            int kind = input.readInt();
            if (size == 1) size = input.readLong();
            else if (size == 0) size = length - pos;
            long header = input.getFilePointer() - pos;
            require(size >= header && size <= length - pos);
            if (kind == type("mdat")) {
                require(first < 0);
                first = pos + header;
                last = pos + size;
            } else if (kind == type("moov")) {
                require(movie == null && size <= 16 * 1024 * 1024);
                byte[] data = new byte[(int) (size - header)];
                input.readFully(data);
                movie = ByteBuffer.wrap(data);
            }
            pos += size;
        }
        require(movie != null && first >= 0);
        ByteBuffer tracks = movie.duplicate();
        ByteBuffer track;
        while ((track = find(tracks, "trak")) != null) {
            ByteBuffer media = box(track, "mdia", 0);
            if (box(media, "hdlr", 0).getInt(8) != type("soun")) continue;
            ByteBuffer table = box(box(media, "minf", 0), "stbl", 0);
            ByteBuffer sample = box(box(table, "stsd", 0), "mp4a", 8);
            require(sample.getShort(8) == 0);
            configure(box(sample, "esds", 28));
            indexChunks(table, first, last);
            ByteBuffer header = box(media, "mdhd", 0);
            boolean wide = header.get(0) == 1;
            require(header.getInt(wide ? 20 : 12) == rate);
            end = wide ? header.getLong(24) : Integer.toUnsignedLong(header.getInt(16));
            require(end > 0 && end <= sizes.length * 1024L);
            ByteBuffer edits = find(track.duplicate(), "edts");
            if (edits != null) {
                ByteBuffer list = box(edits, "elst", 0);
                ByteBuffer mvhd = box(movie, "mvhd", 0);
                require((mvhd.get(0) == 0 || mvhd.get(0) == 1) && list.getInt(4) == 1);
                long timescale = Integer.toUnsignedLong(mvhd.getInt(mvhd.get(0) == 1 ? 20 : 12));
                require(timescale > 0 && (list.get(0) == 0 || list.get(0) == 1));
                boolean wideEdit = list.get(0) == 1;
                long segment = wideEdit ? list.getLong(8) : Integer.toUnsignedLong(list.getInt(8));
                start = wideEdit ? list.getLong(16) : list.getInt(12);
                require(start >= 0 && start < end && start <= 8192 && segment > 0);
                require(list.getInt(wideEdit ? 24 : 16) == 0x10000); // normal playback speed
                // Segment duration uses movie ticks, unlike media_time which uses samples.
                long frames = Math.round((double) segment * rate / timescale);
                require(frames > 0);
                end = start + Math.min(end - start, frames);
            }
            return;
        }
        throw new IOException("Missing M4A audio track");
    }

    private static ByteBuffer descriptor(ByteBuffer in, int tag) throws IOException {
        require(in.get() == tag);
        int size = 0;
        for (int i = 0; i < 4; i++) {
            int b = in.get() & 255;
            size = (size << 7) | (b & 127);
            if ((b & 128) == 0) {
                require(size <= in.remaining());
                ByteBuffer result = in.slice();
                result.limit(size);
                return result;
            }
        }
        throw new IOException("Invalid MPEG descriptor length");
    }

    private void configure(ByteBuffer esds) throws IOException {
        esds.position(4);
        ByteBuffer es = descriptor(esds, 3);
        require((es.get(2) & 0xe0) == 0);
        es.position(3);
        ByteBuffer config = descriptor(es, 4);
        require(config.get(0) == 0x40);
        config.position(13);
        ByteBuffer info = descriptor(config, 5);
        int bits = info.getShort(0) & 65535;
        int sourceChannels = (bits >> 3) & 15;
        require((bits >> 11) == 2 && (bits & 7) == 0 && (sourceChannels == 1 || sourceChannels == 2));
        int[] rates = {96000,88200,64000,48000,44100,32000,24000,22050,16000,12000,11025,8000,7350};
        int frequency = (bits >> 7) & 15;
        require(frequency < rates.length);
        rate = rates[frequency];
        channels = stereo ? sourceChannels : 1;
        decoder = Decoder.create(new byte[]{info.get(0), info.get(1)});
    }

    private void indexChunks(ByteBuffer table, long first, long last) throws IOException {
        ByteBuffer lengths = box(table, "stsz", 0);
        int fixed = lengths.getInt(4), count = lengths.getInt(8);
        require(count > 0 && count <= 500000 && count <= last - first);
        require(fixed > 0 || (fixed == 0 && lengths.remaining() >= 12 + count * 4));
        ByteBuffer chunks = find(table.duplicate(), "stco");
        boolean wide = chunks == null;
        if (wide) chunks = box(table, "co64", 0);
        ByteBuffer runs = box(table, "stsc", 0);
        int chunkCount = chunks.getInt(4), runCount = runs.getInt(4);
        require(chunkCount > 0 && chunkCount <= count && runCount > 0 && runCount <= chunkCount);
        require(runs.getInt(8) == 1 && runs.remaining() >= 8 + runCount * 12);
        sizes = new int[count];
        offsets = new long[count];
        int run = 0, index = 0;
        long previousEnd = first;
        for (int chunk = 0; chunk < chunkCount; chunk++) {
            if (run + 1 < runCount && runs.getInt(20 + run * 12) == chunk + 1) run++;
            int samples = runs.getInt(12 + run * 12);
            require(samples > 0 && samples <= count - index && runs.getInt(16 + run * 12) == 1);
            long offset = wide ? chunks.getLong(8 + chunk * 8) : Integer.toUnsignedLong(chunks.getInt(8 + chunk * 4));
            require(offset >= previousEnd);
            for (int j = 0; j < samples; j++, index++) {
                int size = fixed == 0 ? lengths.getInt(12 + index * 4) : fixed;
                require(size > 0 && size <= 8192 && offset <= last - size);
                offsets[index] = offset;
                sizes[index] = size;
                offset += size;
            }
            previousEnd = offset;
        }
        require(index == count && run + 1 == runCount);
    }

    private void nextFrame() throws IOException {
        long base = frame * 1024L;
        input.seek(offsets[frame]);
        byte[] encoded = new byte[sizes[frame++]];
        input.readFully(encoded);
        cursor = 0;
        limit = 0;
        try {
            decoder.decodeFrame(encoded, (samples, length, frequency) -> {
                if (length != 1024 || frequency != rate || samples.size() < channels || samples.size() > 2) return;
                for (int i = 0; i < length; i++) {
                    for (int channel = 0; channel < channels; channel++) {
                        float value = samples.get(channel)[i];
                        if (channels == 1 && samples.size() == 2) value = (value + samples.get(1)[i]) / 2;
                        int sample = Math.max(-32768, Math.min(32767, Math.round(value)));
                        pcm[limit++] = (byte) sample;
                        pcm[limit++] = (byte) (sample >> 8);
                    }
                }
            });
        } catch (RuntimeException failure) {
            throw new IOException("Cannot decode AAC frame", failure);
        }
        require(limit > 0);
        cursor = (int) Math.max(0, start - base) * channels * 2;
        limit = (int) Math.min(1024, end - base) * channels * 2;
    }

    @Override public int read(byte[] bytes, int offset, int length) throws IOException {
        if (length == 0) return 0;
        while (cursor >= limit) {
            if (frame * 1024L >= end) return -1;
            nextFrame();
        }
        int count = Math.min(length, limit - cursor);
        System.arraycopy(pcm, cursor, bytes, offset, count);
        cursor += count;
        return count;
    }

    @Override public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
    }

    @Override public void close() throws IOException { input.close(); }
}
