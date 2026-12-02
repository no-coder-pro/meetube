package com.newtube.mobile.downloads;

import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * Writes standard iTunes/MP4 metadata atoms (title, artist, album, cover art) into an M4A file
 * so Android MediaStore, MeeTune, and third-party music players all read them directly.
 */
final class M4aTagWriter {
    private M4aTagWriter() {}

    static void write(File m4aFile, @Nullable String title, @Nullable String artist,
                      @Nullable String album, @Nullable String comment, @Nullable File coverJpg) throws IOException {
        if (m4aFile == null || !m4aFile.exists()) return;
        byte[] fileBytes = readAll(m4aFile);
        byte[] patched = patchBytes(fileBytes, title, artist, album, comment, readSmallFile(coverJpg));
        if (patched == null) return;
        try (RandomAccessFile raf = new RandomAccessFile(m4aFile, "rw")) {
            raf.setLength(0);
            raf.write(patched);
        }
    }

    static void write(android.os.ParcelFileDescriptor pfd, @Nullable String title, @Nullable String artist,
                      @Nullable String album, @Nullable String comment, @Nullable File coverJpg) throws IOException {
        if (pfd == null) return;
        java.io.FileDescriptor fd = pfd.getFileDescriptor();
        FileInputStream fis = new FileInputStream(fd);
        java.nio.channels.FileChannel ch = fis.getChannel();
        ch.position(0);
        long len = ch.size();
        if (len <= 0 || len > Integer.MAX_VALUE) return;
        byte[] fileBytes = new byte[(int) len];
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(fileBytes);
        while (bb.hasRemaining()) {
            if (ch.read(bb) < 0) break;
        }
        byte[] patched = patchBytes(fileBytes, title, artist, album, comment, readSmallFile(coverJpg));
        if (patched == null) return;
        java.io.FileOutputStream fos = new java.io.FileOutputStream(fd);
        java.nio.channels.FileChannel outCh = fos.getChannel();
        outCh.position(0);
        outCh.truncate(0);
        fos.write(patched);
        fos.flush();
    }

    @Nullable
    private static byte[] patchBytes(byte[] fileBytes, @Nullable String title, @Nullable String artist,
                                     @Nullable String album, @Nullable String comment, @Nullable byte[] coverBytes) {
        byte[] udta = buildUdta(title, artist, album, comment, coverBytes);
        if (udta.length <= 8) return null;

        int pos = 0;
        int moovStart = -1;
        int moovSize = -1;
        int mdatStart = -1;
        boolean hasMoof = false;

        while (pos + 8 <= fileBytes.length) {
            long boxSize = readInt(fileBytes, pos) & 0xFFFFFFFFL;
            String type = new String(fileBytes, pos + 4, 4, StandardCharsets.ISO_8859_1);
            if (boxSize == 1) {
                if (pos + 16 > fileBytes.length) break;
                boxSize = readLong(fileBytes, pos + 8);
                if (boxSize < 16 || pos + boxSize > fileBytes.length) break;
            } else if (boxSize == 0) {
                boxSize = fileBytes.length - pos;
            } else if (boxSize < 8 || pos + boxSize > fileBytes.length) {
                break;
            }
            if ("moov".equals(type)) {
                if (boxSize > Integer.MAX_VALUE) break;
                moovStart = pos;
                moovSize = (int) boxSize;
            } else if ("mdat".equals(type)) {
                if (mdatStart < 0) mdatStart = pos;
            } else if ("moof".equals(type)) {
                hasMoof = true;
            }
            pos += (int) boxSize;
        }
        if (moovStart < 0 || moovSize < 8) return null;
        if (hasMoof && moovStart < mdatStart) return null;

        byte[] oldMoov = new byte[moovSize];
        System.arraycopy(fileBytes, moovStart, oldMoov, 0, moovSize);
        byte[] newMoov = appendUdtaToMoov(oldMoov, udta);
        int delta = newMoov.length - moovSize;

        if (mdatStart >= 0 && moovStart < mdatStart) {
            shiftChunkOffsets(newMoov, 8, newMoov.length, delta);
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream(fileBytes.length + delta);
        out.write(fileBytes, 0, moovStart);
        out.write(newMoov, 0, newMoov.length);
        int afterMoov = moovStart + moovSize;
        if (afterMoov < fileBytes.length) {
            out.write(fileBytes, afterMoov, fileBytes.length - afterMoov);
        }
        return out.toByteArray();
    }

    private static byte[] appendUdtaToMoov(byte[] moov, byte[] udta) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(moov.length + udta.length);
        int pos = 8;
        while (pos + 8 <= moov.length) {
            int size = readInt(moov, pos);
            String type = new String(moov, pos + 4, 4, StandardCharsets.ISO_8859_1);
            if (size < 8 || pos + size > moov.length) break;
            if (!"udta".equals(type)) {
                out.write(moov, pos, size);
            }
            pos += size;
        }
        out.write(udta, 0, udta.length);
        byte[] body = out.toByteArray();
        return atom("moov", body);
    }

    private static void shiftChunkOffsets(byte[] buf, int start, int end, int delta) {
        int pos = start;
        while (pos + 8 <= end) {
            int size = readInt(buf, pos);
            if (size < 8 || pos + size > end) break;
            String type = new String(buf, pos + 4, 4, StandardCharsets.ISO_8859_1);
            if ("trak".equals(type) || "mdia".equals(type) || "minf".equals(type) || "stbl".equals(type)) {
                shiftChunkOffsets(buf, pos + 8, pos + size, delta);
            } else if ("stco".equals(type) && pos + 16 <= end) {
                int count = readInt(buf, pos + 12);
                for (int i = 0; i < count && pos + 16 + i * 4 + 4 <= end; i++) {
                    int off = pos + 16 + i * 4;
                    writeInt(buf, off, readInt(buf, off) + delta);
                }
            } else if ("co64".equals(type) && pos + 16 <= end) {
                int count = readInt(buf, pos + 12);
                for (int i = 0; i < count && pos + 16 + i * 8 + 8 <= end; i++) {
                    int off = pos + 16 + i * 8;
                    long v = ((readInt(buf, off) & 0xFFFFFFFFL) << 32) | (readInt(buf, off + 4) & 0xFFFFFFFFL);
                    v += delta;
                    writeInt(buf, off, (int) (v >>> 32));
                    writeInt(buf, off + 4, (int) v);
                }
            }
            pos += size;
        }
    }

    private static byte[] buildUdta(@Nullable String title, @Nullable String artist,
                                    @Nullable String album, @Nullable String comment, @Nullable byte[] coverBytes) {
        ByteArrayOutputStream ilst = new ByteArrayOutputStream();
        if (title != null && !title.isEmpty()) writeAtom(ilst, textTag("\u00A9nam", title));
        if (artist != null && !artist.isEmpty()) writeAtom(ilst, textTag("\u00A9ART", artist));
        if (album != null && !album.isEmpty()) writeAtom(ilst, textTag("\u00A9alb", album));
        if (comment != null && !comment.isEmpty()) writeAtom(ilst, textTag("\u00A9cmt", comment));
        if (coverBytes != null && coverBytes.length > 0) writeAtom(ilst, coverTag(coverBytes));
        if (ilst.size() == 0) return new byte[0];

        byte[] hdlr = atom("hdlr", new byte[] {
                0, 0, 0, 0, 0, 0, 0, 0,
                'm', 'd', 'i', 'r', 'a', 'p', 'p', 'l',
                0, 0, 0, 0, 0, 0, 0, 0, 0
        });
        ByteArrayOutputStream metaBody = new ByteArrayOutputStream();
        metaBody.write(new byte[] {0, 0, 0, 0}, 0, 4); // FullBox version/flags
        writeAtom(metaBody, hdlr);
        writeAtom(metaBody, atom("ilst", ilst.toByteArray()));
        return atom("udta", atom("meta", metaBody.toByteArray()));
    }

    private static byte[] textTag(String name, String value) {
        byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
        byte[] dataBody = new byte[8 + utf8.length];
        writeInt(dataBody, 0, 1); // UTF-8 type
        System.arraycopy(utf8, 0, dataBody, 8, utf8.length);
        return atom(name, atom("data", dataBody));
    }

    private static byte[] coverTag(byte[] jpegBytes) {
        byte[] dataBody = new byte[8 + jpegBytes.length];
        writeInt(dataBody, 0, 13); // JPEG type
        System.arraycopy(jpegBytes, 0, dataBody, 8, jpegBytes.length);
        return atom("covr", atom("data", dataBody));
    }

    private static byte[] atom(String type, byte[] body) {
        byte[] out = new byte[8 + body.length];
        writeInt(out, 0, out.length);
        byte[] t = type.getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(t, 0, out, 4, 4);
        System.arraycopy(body, 0, out, 8, body.length);
        return out;
    }

    private static void writeAtom(ByteArrayOutputStream out, byte[] atom) {
        out.write(atom, 0, atom.length);
    }

    private static int readInt(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24) | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8) | (b[off + 3] & 0xFF);
    }

    private static long readLong(byte[] b, int off) {
        return ((readInt(b, off) & 0xFFFFFFFFL) << 32) | (readInt(b, off + 4) & 0xFFFFFFFFL);
    }

    private static void writeInt(byte[] b, int off, int v) {
        b[off] = (byte) (v >>> 24);
        b[off + 1] = (byte) (v >>> 16);
        b[off + 2] = (byte) (v >>> 8);
        b[off + 3] = (byte) v;
    }

    private static byte[] readAll(File f) throws IOException {
        byte[] data = new byte[(int) f.length()];
        try (FileInputStream fis = new FileInputStream(f)) {
            int read = 0;
            while (read < data.length) {
                int n = fis.read(data, read, data.length - read);
                if (n < 0) break;
                read += n;
            }
        }
        return data;
    }

    @Nullable
    private static byte[] readSmallFile(@Nullable File f) {
        if (f == null || !f.exists() || f.length() <= 0 || f.length() > 4 * 1024 * 1024) return null;
        try {
            return readAll(f);
        } catch (IOException ignored) {
            return null;
        }
    }
}
