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
package org.apache.camel.dataformat.zipfile;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

import org.apache.camel.util.IOHelper;

/**
 * Keeps the last bytes of a zip file read with zip4j, to check the end of the file once zip4j finds no more entries.
 * <p>
 * zip4j stops at the first record that is not a local file header, without telling whether that record starts the
 * central directory or is garbage. So a file that is not a zip file reads as a zip file without entries, and a damaged
 * entry header silently ends the entries, where commons-compress (used without a password) fails. A zip file ends with
 * an end of central directory record that holds the number of entries: {@link #verify(int)} reads the rest of the file
 * and compares that number with the number of entries read.
 */
final class ZipEndOfArchiveCheck extends FilterInputStream {

    private static final int END_RECORD_SIGNATURE = 0x06054b50;
    // the end of central directory record is 22 bytes, followed by a comment of up to 65535 bytes
    private static final int END_RECORD_SIZE = 22;
    private static final int MAX_COMMENT_SIZE = 0xFFFF;
    // a ZIP64 file stores the real number of entries in the ZIP64 end record, which is not checked; so a zip file of
    // exactly 65535 entries is not checked either
    private static final int ZIP64_ENTRY_COUNT = 0xFFFF;

    private final byte[] tail = new byte[END_RECORD_SIZE + MAX_COMMENT_SIZE];
    private long total;

    ZipEndOfArchiveCheck(InputStream in) {
        super(in);
    }

    @Override
    public int read() throws IOException {
        int answer = in.read();
        if (answer >= 0) {
            tail[(int) (total % tail.length)] = (byte) answer;
            total++;
        }
        return answer;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        int answer = in.read(b, off, len);
        if (answer > 0) {
            keep(b, off, answer);
        }
        return answer;
    }

    /**
     * Copies the bytes read to the tail, a ring buffer: only the last tail.length bytes can matter.
     */
    private void keep(byte[] b, int off, int len) {
        int count = Math.min(len, tail.length);
        int from = off + len - count;
        long start = total + len - count;
        int position = (int) (start % tail.length);
        int first = Math.min(count, tail.length - position);
        System.arraycopy(b, from, tail, position, first);
        System.arraycopy(b, from + first, tail, 0, count - first);
        total += len;
    }

    @Override
    public long skip(long n) throws IOException {
        // read the skipped bytes, as they can be the end of the file
        byte[] buffer = new byte[IOHelper.DEFAULT_BUFFER_SIZE];
        long skipped = 0;
        while (skipped < n) {
            int count = read(buffer, 0, (int) Math.min(buffer.length, n - skipped));
            if (count < 0) {
                break;
            }
            skipped += count;
        }
        return skipped;
    }

    @Override
    public boolean markSupported() {
        return false;
    }

    /**
     * Reads the rest of the zip file (its central directory), and checks that it ends with an end of central directory
     * record that lists as many entries as were read.
     *
     * @param  entriesRead           the number of entries zip4j returned, folders included
     * @throws IllegalStateException if the file has no end record, or lists another number of entries
     */
    void verify(int entriesRead) throws IOException {
        byte[] buffer = new byte[IOHelper.DEFAULT_BUFFER_SIZE];
        while (read(buffer, 0, buffer.length) >= 0) {
            // the rest of the file is only kept in the tail
        }

        int length = (int) Math.min(total, tail.length);
        byte[] end = new byte[length];
        for (int i = 0; i < length; i++) {
            end[i] = tail[(int) ((total - length + i) % tail.length)];
        }
        // the record is the last one of the file: its signature can also occur in the comment, so check the length
        for (int i = length - END_RECORD_SIZE; i >= 0; i--) {
            if (readInt(end, i) == END_RECORD_SIGNATURE && i + END_RECORD_SIZE + readShort(end, i + 20) == length) {
                int entries = readShort(end, i + 10);
                if (entries != ZIP64_ENTRY_COUNT && entries != entriesRead) {
                    throw new IllegalStateException(
                            "Unable to unzip the file, it may be corrupted: its central directory lists " + entries
                                                    + " entries, but " + entriesRead + " could be read.");
                }
                return;
            }
        }
        throw new IllegalStateException(
                "Unable to unzip the file, it may be corrupted: it does not end with a zip end of central directory record.");
    }

    private static int readShort(byte[] b, int i) {
        return (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8;
    }

    private static int readInt(byte[] b, int i) {
        return readShort(b, i) | readShort(b, i + 2) << 16;
    }
}
