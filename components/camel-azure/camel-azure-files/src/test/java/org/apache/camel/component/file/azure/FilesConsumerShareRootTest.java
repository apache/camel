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
package org.apache.camel.component.file.azure;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import com.azure.storage.file.share.models.ShareFileItem;
import com.azure.storage.file.share.models.ShareFileItemProperties;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A consumer without a directory in the endpoint URI polls the share root: the files listed there, and in its
 * subdirectories, get absolute paths from the share root and relative paths from the endpoint directory (CAMEL-27726).
 */
class FilesConsumerShareRootTest extends CamelTestSupport {

    @Test
    void testPollShareRoot() {
        FilesEndpoint endpoint = context.getEndpoint("azure-files://account/share?recursive=true", FilesEndpoint.class);
        FilesOperations operations = mock(FilesOperations.class);
        ShareFileItem[] top = { file("order.xml"), dir("2026") };
        ShareFileItem[] sub = { file("invoice.xml") };
        when(operations.listFiles("/")).thenReturn(top);
        when(operations.listFiles("/2026")).thenReturn(sub);

        List<GenericFile<ShareFileItem>> files = new ArrayList<>();
        assertTrue(new TestConsumer(endpoint, operations).poll("/", files));

        assertEquals(2, files.size());
        assertFile(files.get(0), "order.xml", "/order.xml");
        assertFile(files.get(1), "2026/invoice.xml", "/2026/invoice.xml");
    }

    @Test
    void testPollStartingDirectory() {
        FilesEndpoint endpoint
                = context.getEndpoint("azure-files://account/share/inbox?recursive=true", FilesEndpoint.class);
        FilesOperations operations = mock(FilesOperations.class);
        ShareFileItem[] top = { file("order.xml"), dir("2026") };
        ShareFileItem[] sub = { file("invoice.xml") };
        when(operations.listFiles("/inbox")).thenReturn(top);
        when(operations.listFiles("/inbox/2026")).thenReturn(sub);

        List<GenericFile<ShareFileItem>> files = new ArrayList<>();
        assertTrue(new TestConsumer(endpoint, operations).poll("/inbox", files));

        assertEquals(2, files.size());
        assertFile(files.get(0), "order.xml", "/inbox/order.xml");
        assertFile(files.get(1), "2026/invoice.xml", "/inbox/2026/invoice.xml");
    }

    private static void assertFile(GenericFile<ShareFileItem> file, String relative, String absolute) {
        assertEquals(relative, file.getRelativeFilePath());
        assertEquals(relative, file.getFileName());
        assertEquals(absolute, file.getAbsoluteFilePath());
        assertTrue(file.isAbsolute());
    }

    private static ShareFileItem file(String name) {
        ShareFileItemProperties properties = mock(ShareFileItemProperties.class);
        when(properties.getLastModified()).thenReturn(OffsetDateTime.now());
        return new ShareFileItem(name, false, null, properties, null, null, 5L);
    }

    private static ShareFileItem dir(String name) {
        return new ShareFileItem(name, true, null);
    }

    /**
     * Gives the test access to the poll of a directory.
     */
    private static final class TestConsumer extends FilesConsumer {

        TestConsumer(FilesEndpoint endpoint, FilesOperations operations) {
            super(endpoint, exchange -> {
            }, operations, null);
        }

        boolean poll(String directory, List<GenericFile<ShareFileItem>> files) {
            return pollDirectory(null, directory, files, 0);
        }
    }
}
