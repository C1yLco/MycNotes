package com.philkes.notallyx.utils.security;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Version 1: magic, wrapping IV (12 bytes), wrapped AES key (32 + 16 bytes), then
 * length-prefixed GCM records. Each record authenticates its index and length. A
 * mandatory authenticated zero-length record ends the stream.
 */
public final class AttachmentCipher {
    private static final byte[] MAGIC = "MycNotesAttachment\u0001".getBytes(StandardCharsets.US_ASCII);
    private static final int CHUNK_SIZE = 64 * 1024;
    private static final int TAG_SIZE = 16;
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final SecureRandom RANDOM = new SecureRandom();

    private AttachmentCipher() {}

    /** Tests for the header without consuming input. The caller supplies a markable stream. */
    public static boolean hasHeader(InputStream source) throws IOException {
        source.mark(MAGIC.length);
        try {
            for (byte expected : MAGIC) {
                if (source.read() != (expected & 0xff)) return false;
            }
            return true;
        } finally {
            source.reset();
        }
    }

    public static void encrypt(InputStream source, OutputStream destination, SecretKey master)
            throws IOException {
        byte[] keyBytes = new byte[32];
        RANDOM.nextBytes(keyBytes);
        try {
            SecretKey key = new SecretKeySpec(keyBytes, "AES");
            Cipher wrapper = Cipher.getInstance(TRANSFORMATION);
            wrapper.init(Cipher.ENCRYPT_MODE, master);
            wrapper.updateAAD(MAGIC);
            byte[] iv = wrapper.getIV();
            if (iv.length != 12) throw new IOException("Unexpected wrapping IV size");

            DataOutputStream out = new DataOutputStream(destination);
            out.write(MAGIC);
            out.write(iv);
            out.write(wrapper.doFinal(keyBytes));

            byte[] buffer = new byte[CHUNK_SIZE];
            long index = 0;
            int length;
            do {
                length = 0;
                while (length < buffer.length) {
                    int count = source.read(buffer, length, buffer.length - length);
                    if (count == -1) break;
                    length += count;
                }
                Cipher cipher = recordCipher(Cipher.ENCRYPT_MODE, key, index++, length);
                out.writeInt(length);
                out.write(cipher.doFinal(buffer, 0, length));
            } while (length != 0);
        } catch (GeneralSecurityException e) {
            throw new IOException("Could not encrypt attachment", e);
        } finally {
            Arrays.fill(keyBytes, (byte) 0);
        }
    }

    /** The caller must read to EOF to validate the final record and close the returned stream. */
    public static InputStream decrypt(InputStream source, SecretKey master) throws IOException {
        DataInputStream in = new DataInputStream(source);
        byte[] magic = new byte[MAGIC.length];
        in.readFully(magic);
        if (!Arrays.equals(magic, MAGIC)) throw new IOException("Invalid attachment header");
        byte[] iv = new byte[12];
        byte[] wrappedKey = new byte[32 + TAG_SIZE];
        in.readFully(iv);
        in.readFully(wrappedKey);
        try {
            Cipher wrapper = Cipher.getInstance(TRANSFORMATION);
            wrapper.init(Cipher.DECRYPT_MODE, master, new GCMParameterSpec(128, iv));
            wrapper.updateAAD(MAGIC);
            byte[] keyBytes = wrapper.doFinal(wrappedKey);
            try {
                return new DecryptingStream(in, new SecretKeySpec(keyBytes, "AES"));
            } finally {
                Arrays.fill(keyBytes, (byte) 0);
            }
        } catch (GeneralSecurityException e) {
            throw new IOException("Could not unwrap attachment key", e);
        }
    }

    private static Cipher recordCipher(int mode, SecretKey key, long index, int length)
            throws GeneralSecurityException {
        byte[] nonce = ByteBuffer.allocate(12).putInt(0).putLong(index).array();
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(mode, key, new GCMParameterSpec(128, nonce));
        cipher.updateAAD(ByteBuffer.allocate(12).putLong(index).putInt(length).array());
        return cipher;
    }

    private static final class DecryptingStream extends InputStream {
        private final DataInputStream in;
        private final SecretKey key;
        private byte[] buffer = new byte[0];
        private int position;
        private long index;
        private boolean ended;
        private IOException failure;

        DecryptingStream(DataInputStream in, SecretKey key) {
            this.in = in;
            this.key = key;
        }

        private boolean hasRecord() throws IOException {
            if (failure != null) throw new IOException("Attachment stream failed", failure);
            if (position < buffer.length) return true;
            if (ended) return false;
            try {
                int length = in.readInt();
                if (length < 0 || length > CHUNK_SIZE) throw new IOException("Invalid record size");
                byte[] record = new byte[length + TAG_SIZE];
                in.readFully(record);
                buffer = recordCipher(Cipher.DECRYPT_MODE, key, index++, length).doFinal(record);
                position = 0;
                if (length == 0) {
                    if (in.read() != -1) throw new IOException("Trailing attachment data");
                    ended = true;
                }
                return !ended;
            } catch (GeneralSecurityException e) {
                failure = new IOException("Attachment authentication failed", e);
                throw failure;
            } catch (IOException e) {
                failure = e;
                throw e;
            }
        }

        @Override
        public int read() throws IOException {
            return hasRecord() ? buffer[position++] & 0xff : -1;
        }

        @Override
        public int read(byte[] output, int offset, int length) throws IOException {
            Objects.requireNonNull(output);
            if (offset < 0 || length < 0 || offset > output.length - length) {
                throw new IndexOutOfBoundsException();
            }
            if (length == 0) return 0;
            if (!hasRecord()) return -1;
            int count = Math.min(length, buffer.length - position);
            System.arraycopy(buffer, position, output, offset, count);
            position += count;
            return count;
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }
}
