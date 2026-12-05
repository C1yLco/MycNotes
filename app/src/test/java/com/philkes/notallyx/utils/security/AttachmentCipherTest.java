package com.philkes.notallyx.utils.security;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Random;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.junit.Test;

public class AttachmentCipherTest {
    private static final int CHUNK_SIZE = 64 * 1024;
    private static final int HEADER_SIZE = "MycNotesAttachment".length() + 1 + 12 + 32 + 16;
    private static final int RECORD_OVERHEAD = 4 + 16;
    private final SecretKey master = new SecretKeySpec(new byte[32], "AES");

    @Test
    public void roundTripsEmptyAndMultiChunkInputs() throws IOException {
        for (int size : new int[] {0, 1, CHUNK_SIZE, CHUNK_SIZE + 1, 3 * CHUNK_SIZE + 47}) {
            byte[] original = sample(size);
            byte[] encrypted = encrypt(original);
            ByteArrayInputStream input = new ByteArrayInputStream(encrypted);
            assertTrue(AttachmentCipher.hasHeader(input));
            assertArrayEquals(original, decrypt(encrypted, master));
        }
        assertFalse(AttachmentCipher.hasHeader(new ByteArrayInputStream(sample(100))));
    }

    @Test
    public void encryptingTheSameAttachmentTwiceProducesDifferentFiles() throws IOException {
        byte[] original = sample(1024);
        assertFalse(Arrays.equals(encrypt(original), encrypt(original)));
    }

    @Test
    public void rejectsModifiedHeaderWrappedKeyPayloadAndTerminator() throws IOException {
        byte[] encrypted = encrypt(sample(CHUNK_SIZE + 17));
        for (int offset : new int[] {0, HEADER_SIZE - 1, HEADER_SIZE + 4, encrypted.length - 1}) {
            byte[] modified = encrypted.clone();
            modified[offset] ^= 1;
            assertThrows(IOException.class, () -> decrypt(modified, master));
        }
    }

    @Test
    public void rejectsReorderedChunks() throws IOException {
        byte[] encrypted = encrypt(sample(2 * CHUNK_SIZE));
        int recordSize = CHUNK_SIZE + RECORD_OVERHEAD;
        byte[] reordered = encrypted.clone();
        System.arraycopy(encrypted, HEADER_SIZE, reordered, HEADER_SIZE + recordSize, recordSize);
        System.arraycopy(encrypted, HEADER_SIZE + recordSize, reordered, HEADER_SIZE, recordSize);
        assertThrows(IOException.class, () -> decrypt(reordered, master));
    }

    @Test
    public void rejectsPartialRecordsAndMissingAuthenticatedEnd() throws IOException {
        byte[] encrypted = encrypt(sample(2 * CHUNK_SIZE + 9));
        for (int size : new int[] {
                HEADER_SIZE - 1, HEADER_SIZE + 100,
                encrypted.length - RECORD_OVERHEAD, encrypted.length - 1
        }) {
            assertThrows(IOException.class, () -> decrypt(Arrays.copyOf(encrypted, size), master));
        }
    }

    @Test
    public void rejectsTrailingDataAndWrongMasterKey() throws IOException {
        byte[] encrypted = encrypt(sample(150));
        assertThrows(
                IOException.class,
                () -> decrypt(Arrays.copyOf(encrypted, encrypted.length + 1), master));
        SecretKey otherMaster = new SecretKeySpec(sample(32), "AES");
        assertThrows(IOException.class, () -> decrypt(encrypted, otherMaster));
    }

    private byte[] encrypt(byte[] original) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AttachmentCipher.encrypt(new ByteArrayInputStream(original), output, master);
        return output.toByteArray();
    }

    private static byte[] decrypt(byte[] encrypted, SecretKey key) throws IOException {
        try (InputStream input =
                AttachmentCipher.decrypt(new ByteArrayInputStream(encrypted), key)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[721];
            int length;
            while ((length = input.read(buffer)) != -1) {
                output.write(buffer, 0, length);
            }
            return output.toByteArray();
        }
    }

    private static byte[] sample(int size) {
        byte[] data = new byte[size];
        new Random(347).nextBytes(data);
        return data;
    }
}
