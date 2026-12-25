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
package org.apache.camel.component.dropbox.core;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.dropbox.core.DbxDownloader;
import com.dropbox.core.v2.DbxClientV2;
import com.dropbox.core.v2.files.DbxUserFilesRequests;
import com.dropbox.core.v2.files.DbxUserListFolderBuilder;
import com.dropbox.core.v2.files.DownloadError;
import com.dropbox.core.v2.files.DownloadErrorException;
import com.dropbox.core.v2.files.FileMetadata;
import com.dropbox.core.v2.files.FolderMetadata;
import com.dropbox.core.v2.files.ListFolderError;
import com.dropbox.core.v2.files.ListFolderErrorException;
import com.dropbox.core.v2.files.ListFolderResult;
import com.dropbox.core.v2.files.LookupError;
import com.dropbox.core.v2.files.Metadata;
import com.dropbox.core.v2.files.UploadBuilder;
import com.dropbox.core.v2.files.WriteMode;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.component.dropbox.DropboxEndpoint;
import org.apache.camel.component.dropbox.dto.DropboxFileDownloadResult;
import org.apache.camel.component.dropbox.dto.DropboxFileUploadResult;
import org.apache.camel.component.dropbox.util.DropboxConstants;
import org.apache.camel.component.dropbox.util.DropboxException;
import org.apache.camel.component.dropbox.util.DropboxResultCode;
import org.apache.camel.component.dropbox.util.DropboxUploadMode;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The get and put of the facade against a mock Dropbox client.
 */
class DropboxAPIFacadeTest {

    private CamelContext context;
    private DbxUserFilesRequests files;
    private DbxClientV2 client;
    private final List<String> uploaded = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        context = new DefaultCamelContext();
        client = mock(DbxClientV2.class);
        files = mock(DbxUserFilesRequests.class);
        when(client.files()).thenReturn(files);
        when(files.download(anyString())).thenAnswer(invocation -> {
            String path = invocation.getArgument(0);
            if (path.endsWith("/sub")) {
                // the service refuses to download a folder
                throw new DownloadErrorException("2/files/download", "id", null, DownloadError.path(LookupError.NOT_FILE));
            }
            return new DbxDownloader<>(file(path), new ByteArrayInputStream(path.getBytes(StandardCharsets.UTF_8)));
        });
        when(files.uploadBuilder(anyString())).thenAnswer(invocation -> {
            String path = invocation.getArgument(0);
            UploadBuilder builder = mock(UploadBuilder.class);
            when(builder.withMode(any(WriteMode.class))).thenReturn(builder);
            when(builder.uploadAndFinish(any(InputStream.class), anyLong())).thenAnswer(upload -> {
                uploaded.add(path);
                return file(path);
            });
            return builder;
        });
    }

    @AfterEach
    void tearDown() throws Exception {
        context.close();
    }

    private static FileMetadata file(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        return FileMetadata.newBuilder(name, "id:" + name, new Date(0), new Date(0), "0123456789abcdef", 1)
                .withPathDisplay(path).withPathLower(path).build();
    }

    private static FolderMetadata folder(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        return FolderMetadata.newBuilder(name, "id:" + name).withPathDisplay(path).withPathLower(path).build();
    }

    @Test
    void getOfFolderSkipsSubfolders() throws Exception {
        List<Metadata> entries = List.of(file("/docs/a.txt"), folder("/docs/sub"), file("/docs/b.txt"));
        when(files.listFolder("/docs")).thenReturn(new ListFolderResult(entries, "cursor-1", false));

        DropboxFileDownloadResult result = new DropboxAPIFacade(client, new DefaultExchange(context)).get("/docs");

        assertEquals(List.of("/docs/a.txt", "/docs/b.txt"), new ArrayList<>(result.getEntries().keySet()),
                "the files of the folder, without its subfolder");
    }

    @Test
    void getOfFolderWithoutRecursiveSkipsTheFilesOfSubfolders() throws Exception {
        when(files.listFolder("/docs")).thenReturn(
                new ListFolderResult(List.of(file("/docs/a.txt"), folder("/docs/sub")), "cursor-1", false));

        DropboxFileDownloadResult result = new DropboxAPIFacade(client, new DefaultExchange(context)).get("/docs", false);

        assertEquals(List.of("/docs/a.txt"), new ArrayList<>(result.getEntries().keySet()));
        verify(files, never()).listFolderBuilder(anyString());
        verify(files, never()).download("/docs/sub/a.txt");
    }

    @Test
    void getOfFolderWithRecursiveIncludesTheFilesOfSubfolders() throws Exception {
        DbxUserListFolderBuilder builder = recursiveListing("/docs");

        DropboxFileDownloadResult result = new DropboxAPIFacade(client, new DefaultExchange(context)).get("/docs", true);

        // keyed by the full path, so the two a.txt files are told apart
        assertEquals(List.of("/docs/a.txt", "/docs/sub/a.txt", "/docs/sub/deeper/c.txt"),
                new ArrayList<>(result.getEntries().keySet()));
        verify(builder).withRecursive(true);
        verify(files, never()).listFolder(anyString());
    }

    @Test
    void getProducerUsesTheRecursiveOption() throws Exception {
        recursiveListing("/docs");
        context.getRegistry().bind("dbx", client);
        DropboxEndpoint endpoint = context.getEndpoint("dropbox://get?accessToken=accessToken&expireIn=1000"
                                                       + "&refreshToken=refreshToken&apiKey=apiKey&apiSecret=apiSecret"
                                                       + "&client=#dbx&remotePath=/docs&recursive=true",
                DropboxEndpoint.class);
        Producer producer = endpoint.createProducer();
        producer.start();
        try {
            Exchange exchange = new DefaultExchange(context);
            producer.process(exchange);

            assertEquals("/docs/a.txt\n/docs/sub/a.txt\n/docs/sub/deeper/c.txt\n",
                    exchange.getIn().getHeader(DropboxConstants.DOWNLOADED_FILES));
            assertEquals(Set.of("/docs/a.txt", "/docs/sub/a.txt", "/docs/sub/deeper/c.txt"),
                    exchange.getIn().getBody(Map.class).keySet());
        } finally {
            producer.stop();
        }
    }

    /**
     * A recursive listing of the folder in two pages, as the service answers it: the folders are entries of their own
     * and the files of the subfolders follow.
     */
    private DbxUserListFolderBuilder recursiveListing(String folder) throws Exception {
        DbxUserListFolderBuilder builder = mock(DbxUserListFolderBuilder.class);
        when(files.listFolderBuilder(folder)).thenReturn(builder);
        when(builder.withRecursive(true)).thenReturn(builder);
        when(builder.start()).thenReturn(new ListFolderResult(
                List.of(folder(folder), file(folder + "/a.txt"), folder(folder + "/sub")), "cursor-1", true));
        when(files.listFolderContinue("cursor-1")).thenReturn(new ListFolderResult(
                List.of(file(folder + "/sub/a.txt"), folder(folder + "/sub/deeper"), file(folder + "/sub/deeper/c.txt")),
                "cursor-2", false));
        return builder;
    }

    @Test
    void getOfFileDownloadsItOnce() throws Exception {
        when(files.listFolder("/docs/a.txt")).thenThrow(new ListFolderErrorException(
                "2/files/list_folder", "id", null, ListFolderError.path(LookupError.NOT_FOLDER)));

        DropboxFileDownloadResult result = new DropboxAPIFacade(client, new DefaultExchange(context)).get("/docs/a.txt");

        assertEquals(Set.of("/docs/a.txt"), result.getEntries().keySet());
        verify(files, times(1)).download("/docs/a.txt");
    }

    @Test
    void putOfRelativeFolderKeepsTheRemotePaths() throws Exception {
        // a relative local folder below target, unique to this test
        String localPath = "target/dropbox-put-" + UUID.randomUUID();
        File local = new File(localPath);
        try {
            Files.createDirectories(Path.of(localPath, "sub"));
            Files.writeString(Path.of(localPath, "a.txt"), "a");
            Files.writeString(Path.of(localPath, "sub", "b.txt"), "b");

            DropboxFileUploadResult result = new DropboxAPIFacade(client, new DefaultExchange(context))
                    .put(localPath, "/remote", DropboxUploadMode.force);

            assertEquals(Set.of("/remote/a.txt", "/remote/sub/b.txt"), result.getResults().keySet());
            assertEquals(Set.of("/remote/a.txt", "/remote/sub/b.txt"), Set.copyOf(uploaded));
            assertTrue(result.getResults().values().stream().allMatch(DropboxResultCode.OK::equals));
        } finally {
            FileUtils.deleteQuietly(local);
        }
    }

    @Test
    @EnabledOnOs({ OS.LINUX, OS.MAC })
    void putOfSpecialFileFails() {
        DropboxAPIFacade facade = new DropboxAPIFacade(client, new DefaultExchange(context));

        DropboxException e = assertThrows(DropboxException.class,
                () -> facade.put("/dev/null", "/remote/null", DropboxUploadMode.force));

        assertTrue(e.getMessage().contains("/dev/null"), e.getMessage());
        assertFalse(uploaded.contains("/remote/null"));
    }
}
