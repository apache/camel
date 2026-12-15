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
package org.apache.camel.component.box;

import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import com.box.sdk.BoxAPIConnection;
import com.box.sdk.BoxAPIRequest;
import com.box.sdk.BoxAPIResponse;
import com.box.sdk.BoxFile;
import com.box.sdk.BoxJSONRequest;
import com.box.sdk.BoxJSONResponse;
import com.box.sdk.BoxSharedLink;
import com.box.sdk.BoxUser;
import com.eclipsesource.json.JsonArray;
import com.eclipsesource.json.JsonObject;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.apache.camel.component.box.api.BoxFilesManager;
import org.apache.camel.component.box.api.BoxFoldersManager;
import org.apache.camel.component.box.api.BoxUsersManager;
import org.apache.camel.component.box.internal.BoxApiCollection;
import org.apache.camel.component.box.internal.BoxApiName;
import org.apache.camel.component.box.internal.BoxFilesManagerApiMethod;
import org.apache.camel.component.box.internal.BoxFoldersManagerApiMethod;
import org.apache.camel.component.box.internal.BoxTestTlsHelper;
import org.apache.camel.support.component.ApiMethod;
import org.apache.camel.support.component.ApiMethodHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoxManagersFixTest {

    @TempDir
    Path tempDir;

    @Test
    void createFileSharedLinkAllowsNullUnshareDateAndPermissions() {
        AtomicReference<JsonObject> capturedBody = new AtomicReference<>();
        BoxAPIConnection connection = new BoxAPIConnection("test-token");
        connection.setRequestInterceptor(request -> {
            capturedBody.set(((BoxJSONRequest) request).getBodyAsJsonObject());
            return sharedLinkResponse(request, "file", "123", "https://app.box.com/s/file123");
        });

        BoxFilesManager manager = new BoxFilesManager(connection);
        BoxSharedLink link = manager.createFileSharedLink("123", BoxSharedLink.Access.OPEN, null, null);

        assertNotNull(link);
        assertEquals("https://app.box.com/s/file123", link.getURL());
        JsonObject sharedLinkJson = capturedBody.get().get("shared_link").asObject();
        assertEquals("open", sharedLinkJson.getString("access", null));
        assertFalse(sharedLinkJson.names().contains("unshared_at"));
        assertFalse(sharedLinkJson.names().contains("permissions"));
    }

    @Test
    void createFileSharedLinkIncludesOptionalUnshareDateAndPermissionsWhenSet() {
        AtomicReference<JsonObject> capturedBody = new AtomicReference<>();
        BoxAPIConnection connection = new BoxAPIConnection("test-token");
        connection.setRequestInterceptor(request -> {
            capturedBody.set(((BoxJSONRequest) request).getBodyAsJsonObject());
            return sharedLinkResponse(request, "file", "123", "https://app.box.com/s/file123");
        });

        BoxFilesManager manager = new BoxFilesManager(connection);
        BoxSharedLink.Permissions permissions = new BoxSharedLink.Permissions();
        permissions.setCanDownload(true);
        permissions.setCanPreview(true);
        permissions.setCanEdit(false);

        manager.createFileSharedLink("123", BoxSharedLink.Access.DEFAULT, new Date(1_700_000_000_000L), permissions);

        JsonObject sharedLinkJson = capturedBody.get().get("shared_link").asObject();
        assertTrue(sharedLinkJson.names().contains("unshared_at"));
        assertTrue(sharedLinkJson.names().contains("permissions"));
    }

    @Test
    void createFolderSharedLinkAllowsNullUnshareDateAndPermissions() {
        AtomicReference<JsonObject> capturedBody = new AtomicReference<>();
        BoxAPIConnection connection = new BoxAPIConnection("test-token");
        connection.setRequestInterceptor(request -> {
            capturedBody.set(((BoxJSONRequest) request).getBodyAsJsonObject());
            return sharedLinkResponse(request, "folder", "456", "https://app.box.com/s/folder456");
        });

        BoxFoldersManager manager = new BoxFoldersManager(connection);
        BoxSharedLink link = manager.createFolderSharedLink("456", BoxSharedLink.Access.COLLABORATORS, null, null);

        assertNotNull(link);
        assertEquals("https://app.box.com/s/folder456", link.getURL());
        JsonObject sharedLinkJson = capturedBody.get().get("shared_link").asObject();
        assertEquals("collaborators", sharedLinkJson.getString("access", null));
        assertFalse(sharedLinkJson.names().contains("unshared_at"));
        assertFalse(sharedLinkJson.names().contains("permissions"));
    }

    @Test
    void uploadNewFileVersionUsesFileSizeAndListenerWhenModifiedIsNull() throws Exception {
        byte[] payload = "hello-camel-box-version".getBytes(StandardCharsets.UTF_8);
        AtomicReference<String> requestBody = new AtomicReference<>();
        BoxTestTlsHelper.TlsFixture tls = BoxTestTlsHelper.createTlsFixture(tempDir);

        HttpsServer server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(tls.serverContext()));
        server.createContext("/", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = new JsonObject()
                    .add("total_count", 1)
                    .add("entries", new JsonArray().add(new JsonObject()
                            .add("type", "file")
                            .add("id", "999")
                            .add("name", "test.txt")))
                    .toString()
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(response);
            }
        });
        server.start();

        try {
            BoxAPIConnection connection = new BoxAPIConnection("test-token");
            connection.configureSslCertificatesValidation(tls.trustManager(), null);
            connection.setBaseUploadURL("https://localhost:" + server.getAddress().getPort() + "/");
            BoxFilesManager manager = new BoxFilesManager(connection);

            AtomicBoolean listenerInvoked = new AtomicBoolean();
            AtomicLong reportedTotalBytes = new AtomicLong(-1);
            BoxFile file = manager.uploadNewFileVersion(
                    "999",
                    new ByteArrayInputStream(payload),
                    null,
                    (long) payload.length,
                    (numBytes, totalBytes) -> {
                        listenerInvoked.set(true);
                        reportedTotalBytes.set(totalBytes);
                    });

            assertNotNull(file);
            assertTrue(listenerInvoked.get(), "ProgressListener should be invoked even when modified is null");
            assertEquals(payload.length, reportedTotalBytes.get(),
                    "fileSize should be passed to Box SDK when modified is null");
            assertFalse(requestBody.get().contains("content_modified_at"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void copyFileMoveFileAndRenameFileReportActualNullParameterName() {
        BoxFilesManager manager = new BoxFilesManager(new BoxAPIConnection("test-token"));

        IllegalArgumentException copyEx = assertThrows(IllegalArgumentException.class,
                () -> manager.copyFile("1", null, null));
        assertTrue(copyEx.getMessage().contains("destinationFolderId"), copyEx.getMessage());

        IllegalArgumentException moveEx = assertThrows(IllegalArgumentException.class,
                () -> manager.moveFile("1", null, null));
        assertTrue(moveEx.getMessage().contains("destinationFolderId"), moveEx.getMessage());

        IllegalArgumentException renameEx = assertThrows(IllegalArgumentException.class,
                () -> manager.renameFile("1", null));
        assertTrue(renameEx.getMessage().contains("newFileName"), renameEx.getMessage());
    }

    @Test
    void getAllEnterpriseOrExternalUsersPassesFieldsWhenFilterTermIsNullAndHandlesNullFields() {
        List<String> queries = new ArrayList<>();
        BoxAPIConnection connection = new BoxAPIConnection("test-token");
        connection.setRequestInterceptor(request -> {
            String rawQuery = request.getUrl().getQuery();
            queries.add(rawQuery == null ? "" : URLDecoder.decode(rawQuery, StandardCharsets.UTF_8));
            JsonObject body = new JsonObject()
                    .add("total_count", 1)
                    .add("limit", 100)
                    .add("offset", 0)
                    .add("entries", new JsonArray().add(new JsonObject()
                            .add("type", "user")
                            .add("id", "1")
                            .add("name", "Alice")));
            return new BoxJSONResponse(200, request.getMethod(), request.getUrl().toString(), Map.of(), body);
        });

        BoxUsersManager manager = new BoxUsersManager(connection);
        List<BoxUser.Info> usersWithFields = manager.getAllEnterpriseOrExternalUsers(null, "name", "login");
        assertEquals(1, usersWithFields.size());
        assertTrue(queries.get(0).contains("fields=name,login"), "Expected fields query param, got: " + queries.get(0));

        List<BoxUser.Info> usersWithNullFields = manager.getAllEnterpriseOrExternalUsers("alice", (String[]) null);
        assertEquals(1, usersWithNullFields.size());
        assertTrue(queries.get(1).contains("filter_term=alice"), "Expected filter_term query param, got: " + queries.get(1));
    }

    @Test
    void filesUrlAndPreviewAliasesMatchMethodsAndFoldersLinkAllowsNullableOptions() {
        ApiMethodHelper<? extends ApiMethod> filesHelper = BoxApiCollection.getCollection().getHelper(BoxApiName.FILES);
        List<ApiMethod> urlMethods = filesHelper.getCandidateMethods("url", List.of("fileId"));
        assertTrue(urlMethods.contains(BoxFilesManagerApiMethod.GET_DOWNLOAD_URL),
                "Alias 'url' should resolve to getDownloadURL: " + urlMethods);

        List<ApiMethod> previewMethods = filesHelper.getCandidateMethods("preview", List.of("fileId"));
        assertTrue(previewMethods.contains(BoxFilesManagerApiMethod.GET_FILE_PREVIEW_LINK),
                "Alias 'preview' should resolve to getFilePreviewLink: " + previewMethods);

        List<ApiMethod> fileLinkMethods = filesHelper.filterMethods(
                filesHelper.getCandidateMethods("createFileSharedLink"),
                ApiMethodHelper.MatchType.SUPER_SET,
                List.of("fileId", "access"));
        assertTrue(fileLinkMethods.contains(BoxFilesManagerApiMethod.CREATE_FILE_SHARED_LINK),
                "createFileSharedLink should allow omitting nullable unshareDate and permissions: " + fileLinkMethods);

        ApiMethodHelper<? extends ApiMethod> foldersHelper = BoxApiCollection.getCollection().getHelper(BoxApiName.FOLDERS);
        List<ApiMethod> linkMethods = foldersHelper.filterMethods(
                foldersHelper.getCandidateMethods("createFolderSharedLink"),
                ApiMethodHelper.MatchType.SUPER_SET,
                List.of("folderId", "access"));
        assertTrue(linkMethods.contains(BoxFoldersManagerApiMethod.CREATE_FOLDER_SHARED_LINK),
                "createFolderSharedLink should allow omitting nullable unshareDate and permissions: " + linkMethods);
    }

    private static BoxAPIResponse sharedLinkResponse(BoxAPIRequest request, String type, String id, String url) {
        JsonObject body = new JsonObject()
                .add("type", type)
                .add("id", id)
                .add("shared_link", new JsonObject()
                        .add("url", url)
                        .add("access", "open"));
        return new BoxJSONResponse(200, request.getMethod(), request.getUrl().toString(), Map.of(), body);
    }
}
