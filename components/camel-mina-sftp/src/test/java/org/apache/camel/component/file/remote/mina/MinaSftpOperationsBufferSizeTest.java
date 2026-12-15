/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.component.file.remote.mina;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests that verify CAMEL-27915: readBufferSize, writeBufferSize, and bulkRequests are propagated to the
 * SftpClient.read()/write() calls rather than being silently dropped.
 * <p>
 * Before the fix, {@code configureBufferSizes} only called {@code SftpModuleProperties.set(session, ...)} which is
 * consulted only by {@code SftpFileSystemProvider}, not by {@code SftpClient.read()/write()}. The transfer calls always
 * used zero-bufferSize overloads, ignoring the configured sizes. The effective buffer sizes were never stored anywhere
 * accessible to the read/write call sites.
 * <p>
 * After the fix, the effective buffer sizes are stored in {@code effectiveReadBufferSize} and
 * {@code effectiveWriteBufferSize} fields and passed directly to {@code read(name, bufferSize)} and
 * {@code write(name, bufferSize, modes)}.
 */
class MinaSftpOperationsBufferSizeTest {

    /**
     * Verifies that an explicit readBufferSize is captured in effectiveReadBufferSize.
     */
    @Test
    void testExplicitReadBufferSizePropagated() throws Exception {
        MinaSftpConfiguration config = new MinaSftpConfiguration();
        config.setReadBufferSize(65536);

        MinaSftpOperations ops = new MinaSftpOperations();
        invokeConfigureBufferSizes(ops, config);

        assertEquals(65536, getIntField(ops, "effectiveReadBufferSize"),
                "effectiveReadBufferSize must hold the configured readBufferSize (CAMEL-27915)");
    }

    /**
     * Verifies that an explicit writeBufferSize is captured in effectiveWriteBufferSize.
     */
    @Test
    void testExplicitWriteBufferSizePropagated() throws Exception {
        MinaSftpConfiguration config = new MinaSftpConfiguration();
        config.setWriteBufferSize(98304);

        MinaSftpOperations ops = new MinaSftpOperations();
        invokeConfigureBufferSizes(ops, config);

        assertEquals(98304, getIntField(ops, "effectiveWriteBufferSize"),
                "effectiveWriteBufferSize must hold the configured writeBufferSize (CAMEL-27915)");
    }

    /**
     * Verifies that when neither size is configured, the effective sizes are 0 (meaning MINA SSHD picks its own default
     * for read/write).
     */
    @Test
    void testDefaultBufferSizesAreZero() throws Exception {
        MinaSftpConfiguration config = new MinaSftpConfiguration();

        MinaSftpOperations ops = new MinaSftpOperations();
        invokeConfigureBufferSizes(ops, config);

        assertEquals(0, getIntField(ops, "effectiveReadBufferSize"),
                "effectiveReadBufferSize must be 0 when not configured (MINA SSHD uses its own default)");
        assertEquals(0, getIntField(ops, "effectiveWriteBufferSize"),
                "effectiveWriteBufferSize must be 0 when not configured (MINA SSHD uses its own default)");
    }

    /**
     * Verifies backward compatibility: bulkRequests sets both effective buffer sizes when neither explicit size is set.
     * Each bulk request corresponds to 32 KB, capped at the internal MAX_BUFFER_SIZE (126 * 1024 + 512 = 129536).
     */
    @ParameterizedTest
    @CsvSource({
            "1, 32768",   // 1 * 32KB = 32KB
            "2, 65536",   // 2 * 32KB = 64KB
            "4, 129536",  // 4 * 32KB = 131072 → capped at MAX_BUFFER_SIZE (126*1024+512)
            "10, 129536"  // well above cap → capped at MAX_BUFFER_SIZE
    })
    @SuppressWarnings("deprecation")
    void testBulkRequestsConvertedToBufferSizes(int bulkRequests, int expectedBuffer) throws Exception {
        MinaSftpConfiguration config = new MinaSftpConfiguration();
        config.setBulkRequests(bulkRequests);

        MinaSftpOperations ops = new MinaSftpOperations();
        invokeConfigureBufferSizes(ops, config);

        assertEquals(expectedBuffer, getIntField(ops, "effectiveReadBufferSize"),
                "effectiveReadBufferSize should equal " + expectedBuffer + " for bulkRequests=" + bulkRequests);
        assertEquals(expectedBuffer, getIntField(ops, "effectiveWriteBufferSize"),
                "effectiveWriteBufferSize should equal " + expectedBuffer + " for bulkRequests=" + bulkRequests);
    }

    /**
     * Verifies that an explicit readBufferSize takes precedence over bulkRequests for the read path, while the write
     * path falls back to the bulkRequests calculation when writeBufferSize is not set.
     */
    @Test
    @SuppressWarnings("deprecation")
    void testExplicitReadBufferOverridesBulkRequests() throws Exception {
        MinaSftpConfiguration config = new MinaSftpConfiguration();
        config.setBulkRequests(4);       // would compute to 129536 bytes
        config.setReadBufferSize(65536); // explicit value should win for read

        MinaSftpOperations ops = new MinaSftpOperations();
        invokeConfigureBufferSizes(ops, config);

        assertEquals(65536, getIntField(ops, "effectiveReadBufferSize"),
                "explicit readBufferSize must override bulkRequests for reads");
        assertEquals(129536, getIntField(ops, "effectiveWriteBufferSize"),
                "effectiveWriteBufferSize should use bulkRequests when writeBufferSize is not set");
    }

    /**
     * Verifies that an explicit writeBufferSize takes precedence over bulkRequests for the write path, while the read
     * path falls back to the bulkRequests calculation when readBufferSize is not set.
     */
    @Test
    @SuppressWarnings("deprecation")
    void testExplicitWriteBufferOverridesBulkRequests() throws Exception {
        MinaSftpConfiguration config = new MinaSftpConfiguration();
        config.setBulkRequests(4);        // would compute to 129536 bytes
        config.setWriteBufferSize(32768); // explicit value should win for write

        MinaSftpOperations ops = new MinaSftpOperations();
        invokeConfigureBufferSizes(ops, config);

        assertEquals(129536, getIntField(ops, "effectiveReadBufferSize"),
                "effectiveReadBufferSize should use bulkRequests when readBufferSize is not set");
        assertEquals(32768, getIntField(ops, "effectiveWriteBufferSize"),
                "explicit writeBufferSize must override bulkRequests for writes");
    }

    // ---------------------------------------------------------------------------
    // Validation and capping tests
    // ---------------------------------------------------------------------------

    /**
     * Values in the range 1-255 are rejected with GenericFileOperationFailedException.
     */
    @Test
    public void testReadBufferSizeBelowMinimumThrows() {
        MinaSftpConfiguration config = new MinaSftpConfiguration();
        config.setReadBufferSize(100);

        MinaSftpOperations ops = new MinaSftpOperations();
        Exception ex = assertThrows(Exception.class,
                () -> invokeConfigureBufferSizes(ops, config),
                "readBufferSize in range 1-255 must throw");
        Throwable cause = ex instanceof InvocationTargetException ? ex.getCause() : ex;
        assertTrue(cause instanceof GenericFileOperationFailedException,
                "expected GenericFileOperationFailedException but got " + cause.getClass());
    }

    /**
     * Values in the range 1-255 are rejected for writeBufferSize too.
     */
    @Test
    public void testWriteBufferSizeBelowMinimumThrows() {
        MinaSftpConfiguration config = new MinaSftpConfiguration();
        config.setWriteBufferSize(255);

        MinaSftpOperations ops = new MinaSftpOperations();
        Exception ex = assertThrows(Exception.class,
                () -> invokeConfigureBufferSizes(ops, config),
                "writeBufferSize in range 1-255 must throw");
        Throwable cause = ex instanceof InvocationTargetException ? ex.getCause() : ex;
        assertTrue(cause instanceof GenericFileOperationFailedException,
                "expected GenericFileOperationFailedException but got " + cause.getClass());
    }

    /**
     * Values above MAX_BUFFER_SIZE (129536) are silently capped to 129536.
     */
    @Test
    public void testReadBufferSizeCappedAtMax() throws Exception {
        MinaSftpConfiguration config = new MinaSftpConfiguration();
        config.setReadBufferSize(500_000);

        MinaSftpOperations ops = new MinaSftpOperations();
        invokeConfigureBufferSizes(ops, config);

        assertEquals(129536, getIntField(ops, "effectiveReadBufferSize"),
                "readBufferSize above MAX_BUFFER_SIZE must be capped at 129536");
    }

    /**
     * Values above MAX_BUFFER_SIZE (129536) are silently capped to 129536 for write too.
     */
    @Test
    public void testWriteBufferSizeCappedAtMax() throws Exception {
        MinaSftpConfiguration config = new MinaSftpConfiguration();
        config.setWriteBufferSize(500_000);

        MinaSftpOperations ops = new MinaSftpOperations();
        invokeConfigureBufferSizes(ops, config);

        assertEquals(129536, getIntField(ops, "effectiveWriteBufferSize"),
                "writeBufferSize above MAX_BUFFER_SIZE must be capped at 129536");
    }

    // ---------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------

    /** Calls the private configureBufferSizes(MinaSftpConfiguration) via reflection. */
    private static void invokeConfigureBufferSizes(MinaSftpOperations ops, MinaSftpConfiguration config)
            throws Exception {
        Method m = MinaSftpOperations.class.getDeclaredMethod("configureBufferSizes", MinaSftpConfiguration.class);
        m.setAccessible(true);
        m.invoke(ops, config);
    }

    private static int getIntField(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.getInt(target);
    }
}
