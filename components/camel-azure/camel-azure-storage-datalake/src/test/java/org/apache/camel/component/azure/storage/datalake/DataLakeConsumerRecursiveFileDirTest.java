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
package org.apache.camel.component.azure.storage.datalake;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.azure.core.http.HttpHeaders;
import com.azure.core.http.rest.PagedIterable;
import com.azure.core.http.rest.ResponseBase;
import com.azure.storage.file.datalake.DataLakeFileClient;
import com.azure.storage.file.datalake.DataLakeFileSystemClient;
import com.azure.storage.file.datalake.DataLakeServiceClient;
import com.azure.storage.file.datalake.models.PathItem;
import com.azure.storage.file.datalake.models.PathProperties;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies where the consumer with {@code fileDir} writes the local files: a recursive listing keeps the subdirectories
 * below {@code path}, so files with the same name in different directories do not overwrite one another, and otherwise
 * the file is written directly into {@code fileDir}.
 */
class DataLakeConsumerRecursiveFileDirTest extends CamelTestSupport {

    @TempDir
    Path dir;

    private final DataLakeServiceClient serviceClient = mock(DataLakeServiceClient.class);

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("client", serviceClient);
        return context;
    }

    @Test
    void recursiveConsumerKeepsSubdirectories() throws Exception {
        assertLocalFiles("recursive=true", Map.of("a/x.csv", "a/x.csv", "b/x.csv", "b/x.csv"));
    }

    @Test
    void recursiveConsumerKeepsSubdirectoriesBelowPath() throws Exception {
        assertLocalFiles("recursive=true&path=abc/test",
                Map.of("abc/test/x.csv", "x.csv", "abc/test/a/x.csv", "a/x.csv", "abc/test/b/x.csv", "b/x.csv"));
    }

    @Test
    void recursiveConsumerIgnoresSlashesAroundPath() throws Exception {
        assertLocalFiles("recursive=true&path=/abc/", Map.of("abc/a/x.csv", "a/x.csv", "abc/b/x.csv", "b/x.csv"));
    }

    @Test
    void nonRecursiveConsumerWritesIntoFileDir() throws Exception {
        assertLocalFiles("path=abc/test", Map.of("abc/test/x.csv", "x.csv", "abc/test/y.csv", "y.csv"));
    }

    @Test
    void singleFileConsumerWritesIntoFileDir() throws Exception {
        assertLocalFiles("recursive=true&fileName=dir/f.txt", Map.of("dir/f.txt", "f.txt"));
    }

    /**
     * @param localFiles the expected local file, relative to fileDir, of each remote file
     */
    private void assertLocalFiles(String options, Map<String, String> localFiles) throws Exception {
        remoteFiles(localFiles.keySet());
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(localFiles.size());

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                // a single poll, as the next one would download the files again
                from("azure-storage-datalake:account/fs?serviceClient=#client&fileDir=" + dir
                     + "&initialDelay=0&repeatCount=1&" + options)
                        .to("mock:result");
            }
        });

        mock.assertIsSatisfied();

        Map<String, String> actual = new HashMap<>();
        for (Exchange exchange : mock.getExchanges()) {
            String remotePath = exchange.getIn().getHeader(DataLakeConstants.FILE_NAME, String.class);
            Path body = exchange.getIn().getBody(File.class).toPath();
            actual.put(remotePath, dir.relativize(body).toString().replace(File.separatorChar, '/'));
            assertEquals("content-of-" + remotePath, Files.readString(body, StandardCharsets.UTF_8));
        }
        assertEquals(localFiles, actual);
    }

    @SuppressWarnings("unchecked")
    private void remoteFiles(Set<String> paths) {
        DataLakeFileSystemClient fileSystemClient = mock(DataLakeFileSystemClient.class);
        when(serviceClient.getFileSystemClient(anyString())).thenReturn(fileSystemClient);

        List<PathItem> items = paths.stream()
                .map(path -> new PathItem(null, null, 0L, null, false, path, null, null)).toList();
        PagedIterable<PathItem> listing = mock(PagedIterable.class);
        when(listing.stream()).thenAnswer(i -> items.stream());
        when(fileSystemClient.listPaths(any(), any())).thenReturn(listing);

        when(fileSystemClient.getFileClient(anyString())).thenAnswer(i -> fileClient(i.getArgument(0)));
    }

    private DataLakeFileClient fileClient(String path) {
        DataLakeFileClient fileClient = mock(DataLakeFileClient.class);
        String lastSegment = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        when(fileClient.getFileName()).thenReturn(lastSegment);
        when(fileClient.readToFileWithResponse(anyString(), any(), any(), any(), any(), anyBoolean(), any(), any(), any()))
                .thenAnswer(i -> {
                    String target = i.getArgument(0);
                    Files.writeString(Path.of(target), "content-of-" + path, StandardCharsets.UTF_8);
                    return new ResponseBase<>(null, 200, new HttpHeaders(), mock(PathProperties.class), null);
                });
        return fileClient;
    }
}
