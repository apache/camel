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
package org.apache.camel.component.file;

import java.nio.file.Path;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.FileUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A file endpoint without a directory writes a relative file name in the working directory of the JVM. With
 * jailStartingDirectory (the default) its producer refuses a name that is not within that directory: a name that goes
 * above it, or an absolute name. Only the name of the file to write is computed, no file is written.
 */
class FileProducerWithoutDirectoryTest extends ContextTestSupport {

    private static final String NO_DIRECTORY = "file://?autoCreate=false";

    private String createFileName(String uri, String name) throws Exception {
        FileEndpoint endpoint = context.getEndpoint(uri, FileEndpoint.class);
        Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(Exchange.FILE_NAME, name);
        return endpoint.createProducer().createFileName(exchange);
    }

    private void assertRefused(String uri, String name) {
        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> createFileName(uri, name), uri + " " + name);
        assertTrue(e.getMessage().contains("as the filename is jailed to the starting directory"), e.getMessage());
    }

    @Test
    void endpointHasNoDirectory() {
        FileEndpoint endpoint = context.getEndpoint(NO_DIRECTORY, FileEndpoint.class);

        assertEquals("", endpoint.getConfiguration().getDirectory());
        assertTrue(endpoint.isJailStartingDirectory());
    }

    @Test
    void absoluteNameIsRefused() {
        assertRefused(NO_DIRECTORY, "/data/out/report.txt");
        assertRefused(NO_DIRECTORY, "\\data\\out\\report.txt");
        assertRefused(NO_DIRECTORY, "C:/data/out/report.txt");
        assertRefused(NO_DIRECTORY, "c:\\data\\out\\report.txt");
        assertRefused(NO_DIRECTORY, "C:");
    }

    @Test
    void absoluteFileNameOptionIsRefused() {
        assertRefused(NO_DIRECTORY + "&fileName=/data/out/report.txt", "report.txt");
    }

    @Test
    void relativeNameStaysRelative() throws Exception {
        assertEquals("report.txt", createFileName(NO_DIRECTORY, "report.txt"));
        assertEquals(FileUtil.normalizePath("out/report.txt"), createFileName(NO_DIRECTORY, "out/report.txt"));
        assertEquals(FileUtil.normalizePath("out/../report.txt"), createFileName(NO_DIRECTORY, "out/../report.txt"));
        assertEquals("report 10:30.txt", createFileName(NO_DIRECTORY, "report 10:30.txt"));
    }

    @Test
    void nameAboveWorkingDirectoryIsRefused() {
        assertRefused(NO_DIRECTORY, "../report.txt");
        assertRefused(NO_DIRECTORY, "out/../../report.txt");
    }

    @Test
    void absoluteNameIsBelowConfiguredDirectory() throws Exception {
        String name = createFileName(fileUri(), "/data/out/report.txt");

        assertEquals(testDirectory().resolve("data/out/report.txt"), Path.of(name));
    }

    @Test
    void absoluteNameIsKeptWithoutJail() throws Exception {
        assertEquals(FileUtil.normalizePath("/data/out/report.txt"),
                createFileName(NO_DIRECTORY + "&jailStartingDirectory=false", "/data/out/report.txt"));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void colonInNameIsNotDrive() throws Exception {
        assertEquals("a:b.txt", createFileName(NO_DIRECTORY, "a:b.txt"));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void nameWithDriveIsRefusedOnWindows() {
        assertRefused(NO_DIRECTORY, "C:report.txt");
        assertRefused(NO_DIRECTORY, "a:b.txt");
    }
}
