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
import java.util.List;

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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies that recursive consumption with {@code fileDir} preserves subdirectories so files with the same name in
 * different directories do not overwrite one another.
 */
class DataLakeConsumerRecursiveFileDirTest extends CamelTestSupport {

    @TempDir
    Path dir;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.getRegistry().bind("client", serviceClient());
        return context;
    }

    @Test
    void recursiveConsumerWithFileDirDoesNotMixUpFilesWithSameName() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(2);

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("azure-storage-datalake:account/fs?serviceClient=#client&fileDir=" + dir
                     + "&recursive=true&initialDelay=0&delay=10")
                        .to("mock:result");
            }
        });

        mock.assertIsSatisfied();

        List<Exchange> exchanges = mock.getExchanges();
        assertEquals(2, exchanges.size());
        for (Exchange exchange : exchanges) {
            String remotePath = exchange.getIn().getHeader(DataLakeConstants.FILE_NAME, String.class);
            File body = exchange.getIn().getBody(File.class);
            Path expectedPath = dir.resolve(remotePath);
            assertEquals(expectedPath.toFile(), body);
            assertTrue(Files.exists(expectedPath), "Expected file at " + expectedPath);
            assertEquals("content-of-" + remotePath, Files.readString(body.toPath(), StandardCharsets.UTF_8));
        }
    }

    @SuppressWarnings("unchecked")
    private DataLakeServiceClient serviceClient() {
        DataLakeServiceClient serviceClient = mock(DataLakeServiceClient.class);
        DataLakeFileSystemClient fileSystemClient = mock(DataLakeFileSystemClient.class);
        when(serviceClient.getFileSystemClient(anyString())).thenReturn(fileSystemClient);

        List<PathItem> items = List.of(
                new PathItem(null, null, 0L, null, false, "a/x.csv", null, null),
                new PathItem(null, null, 0L, null, false, "b/x.csv", null, null));
        PagedIterable<PathItem> listing = mock(PagedIterable.class);
        when(listing.stream()).thenAnswer(i -> items.stream());
        when(fileSystemClient.listPaths(any(), any())).thenReturn(listing);

        when(fileSystemClient.getFileClient(anyString())).thenAnswer(i -> fileClient(i.getArgument(0)));
        return serviceClient;
    }

    private DataLakeFileClient fileClient(String path) {
        DataLakeFileClient fileClient = mock(DataLakeFileClient.class);
        String lastSegment = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        lenient().when(fileClient.getFilePath()).thenReturn(path);
        lenient().when(fileClient.getFileName()).thenReturn(lastSegment);
        when(fileClient.readToFileWithResponse(anyString(), any(), any(), any(), any(), anyBoolean(), any(), any(), any()))
                .thenAnswer(i -> {
                    String target = i.getArgument(0);
                    Files.writeString(Path.of(target), "content-of-" + path, StandardCharsets.UTF_8);
                    return new ResponseBase<>(null, 200, new HttpHeaders(), mock(PathProperties.class), null);
                });
        return fileClient;
    }
}
