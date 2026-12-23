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
package org.apache.camel.component.dropbox;

import com.dropbox.core.DbxRequestConfig;
import com.dropbox.core.oauth.DbxCredential;
import com.dropbox.core.v2.DbxClientV2;
import org.apache.camel.component.dropbox.util.DropboxOperation;
import org.apache.camel.component.dropbox.util.DropboxUploadMode;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class DropboxConfiguration {

    //specific dropbox operation for the component
    @UriPath(description = "The operation to perform: put uploads, get downloads, del deletes, move moves and search searches"
                           + " files and folders on Dropbox. The consumer supports only get and search, and runs it at"
                           + " each poll.")
    @Metadata(required = true)
    private DropboxOperation operation;

    //dropbox auth options
    @UriParam(description = "The OAuth 2 access token of the Dropbox user, which the Dropbox SDK sends with each API"
                            + " request. Dropbox access tokens are short-lived: the SDK gets a new one with refreshToken,"
                            + " apiKey and apiSecret when it expires (see expireIn).")
    @Metadata(label = "security", required = true, security = "secret")
    private String accessToken;
    @UriParam(description = "The time at which accessToken expires, in milliseconds since the epoch (1970-01-01 UTC), not"
                            + " a duration: it is the expiresAt of the Dropbox SDK DbxCredential. Before a request the SDK"
                            + " refreshes the access token when it expires in less than 5 minutes, so a time in the past"
                            + " (such as 1000) makes it refresh the token before the first request. Must be greater than 0.")
    @Metadata(label = "security", required = true, security = "secret")
    private Long expireIn;
    @UriParam(description = "The OAuth 2 refresh token of the Dropbox user, which the Dropbox SDK uses with apiKey and"
                            + " apiSecret to get a new access token when accessToken expires.")
    @Metadata(label = "security", required = true, security = "secret")
    private String refreshToken;
    @UriParam(description = "The app key of the Dropbox app (from the Dropbox App Console), which the Dropbox SDK uses with"
                            + " apiSecret and refreshToken to refresh the access token.")
    @Metadata(label = "security", required = true, security = "secret")
    private String apiKey;
    @UriParam(description = "The app secret of the Dropbox app (from the Dropbox App Console), which the Dropbox SDK uses"
                            + " with apiKey and refreshToken to refresh the access token.")
    @Metadata(label = "security", required = true, security = "secret")
    private String apiSecret;

    //local path to put files
    @UriParam(label = "producer",
              description = "A file or folder on the local file system that the put operation uploads to Dropbox; it must"
                            + " exist. A folder is uploaded with all the files in it and in its subfolders. When neither"
                            + " this option nor the CamelDropboxLocalPath header (see allowLocalPathFromHeader) is set, put"
                            + " uploads the message body"
                            + " instead. When remotePath is not set, this path is the Dropbox path as well, so it must then"
                            + " be an absolute path with / as separator. The component only reads local files, it never"
                            + " writes them.")
    private String localPath;
    @UriParam(label = "producer,security", defaultValue = "false", security = "insecure:dev", insecureValue = "true",
              description = "Whether the put operation may take the local file or folder to upload from the"
                            + " CamelDropboxLocalPath header, instead of the localPath option. Disabled by default, and"
                            + " then a put with this header fails. Enable it only when the source of the header is"
                            + " trusted, since it lets a message choose the local file or folder that is uploaded.")
    private boolean allowLocalPathFromHeader;
    //where to put files on dropbox
    @UriParam(label = "common",
              description = "The path on Dropbox, starting with /. put: where to upload to, by default the localPath;"
                            + " when the path does not exist yet and ends with /, the name of the local file is appended"
                            + " (for the message body the CamelDropboxPutFileName or CamelFileName header, else the message"
                            + " id). get: the file to download, or the folder whose files are downloaded (only the"
                            + " files directly in it, unless recursive is enabled). del: the file or folder to delete, a"
                            + " folder with all its content. move: the file or folder to move. search: the folder to"
                            + " search in, with its subfolders (required by the search producer; when not set, a search"
                            + " consumer searches the whole Dropbox). The CamelDropboxRemotePath header overrides it for"
                            + " the producer.")
    private String remotePath;
    @UriParam(label = "common", defaultValue = "false",
              description = "Whether the get operation, when remotePath is a folder, downloads the files in all its"
                            + " subfolders as well (the recursive listing of the Dropbox list_folder API). When false, only"
                            + " the files directly in the folder are downloaded and its subfolders are skipped. The"
                            + " downloaded files are keyed by their full path on Dropbox, so files with the same name in"
                            + " different subfolders are told apart.")
    private boolean recursive;
    //new path on dropbox when moving files
    @UriParam(label = "producer",
              description = "The path on Dropbox, starting with /, that the move operation moves the file or folder of"
                            + " remotePath to. Dropbox does not overwrite an existing file or folder at this path. The"
                            + " CamelDropboxNewRemotePath header overrides it.")
    private String newRemotePath;
    //search query on dropbox
    @UriParam(label = "common",
              description = "The text to search for with the search operation, the query of the Dropbox search"
                            + " (files/search_v2), at most 1000 characters. Required by search: without a query a"
                            + " search consumer fails to start, and a search producer fails the exchange. The"
                            + " CamelDropboxQuery header overrides it for the producer.")
    private String query;
    //in case of uploading if force or add existing file
    @UriParam(label = "producer",
              description = "How the put operation treats a file that already exists on Dropbox: force overwrites it"
                            + " (WriteMode.OVERWRITE); add (WriteMode.ADD, without autorename) never overwrites it: an"
                            + " upload from localPath fails when the remote path exists, and for the message body Dropbox"
                            + " rejects the upload and the result is KO. Required by put; the CamelDropboxUploadMode header"
                            + " overrides it.")
    private DropboxUploadMode uploadMode;
    //id of the app
    @UriParam(label = "common",
              description = "The client identifier that the Dropbox SDK sends as the HTTP User-Agent header of each"
                            + " request (DbxRequestConfig), typically the name and version of the app such as"
                            + " MyApp/1.0. When not set, the value of the clientIdentifier key of the dropbox.properties"
                            + " file on the classpath is used.")
    private String clientIdentifier;
    //reference to dropbox client
    @UriParam(label = "advanced",
              description = "An existing Dropbox client (DbxClientV2) to use. The endpoint then does not create its own"
                            + " client from the token, app and clientIdentifier options, although these options must still"
                            + " be set.")
    private DbxClientV2 client;

    /**
     * An existing Dropbox client (DbxClientV2) to use. The endpoint then does not create its own client from the token,
     * app and clientIdentifier options, although these options must still be set.
     */
    public void setClient(DbxClientV2 client) {
        this.client = client;
    }

    public DbxClientV2 getClient() {
        return client;
    }

    /**
     * Obtain a new instance of DbxClient and store it in configuration.
     */
    public void createClient() {
        DbxRequestConfig config = DbxRequestConfig.newBuilder(clientIdentifier).build();
        DbxCredential credential = new DbxCredential(accessToken, expireIn, refreshToken, apiKey, apiSecret);
        this.client = new DbxClientV2(config, credential);
    }

    public String getAccessToken() {
        return accessToken;
    }

    /**
     * The OAuth 2 access token of the Dropbox user, which the Dropbox SDK sends with each API request. Dropbox access
     * tokens are short-lived: the SDK gets a new one with refreshToken, apiKey and apiSecret when it expires (see
     * expireIn).
     */
    public void setAccessToken(String accessToken) {
        this.accessToken = accessToken;
    }

    public String getLocalPath() {
        return localPath;
    }

    public String getRefreshToken() {
        return refreshToken;
    }

    /**
     * The OAuth 2 refresh token of the Dropbox user, which the Dropbox SDK uses with apiKey and apiSecret to get a new
     * access token when accessToken expires.
     */
    public void setRefreshToken(String refreshToken) {
        this.refreshToken = refreshToken;
    }

    public String getApiKey() {
        return apiKey;
    }

    /**
     * The app key of the Dropbox app (from the Dropbox App Console), which the Dropbox SDK uses with apiSecret and
     * refreshToken to refresh the access token.
     */
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getApiSecret() {
        return apiSecret;
    }

    /**
     * The app secret of the Dropbox app (from the Dropbox App Console), which the Dropbox SDK uses with apiKey and
     * refreshToken to refresh the access token.
     */
    public void setApiSecret(String apiSecret) {
        this.apiSecret = apiSecret;
    }

    public Long getExpireIn() {
        return expireIn;
    }

    /**
     * The time at which accessToken expires, in milliseconds since the epoch (1970-01-01 UTC), not a duration: it is
     * the expiresAt of the Dropbox SDK DbxCredential. Before a request the SDK refreshes the access token when it
     * expires in less than 5 minutes, so a time in the past (such as 1000) makes it refresh the token before the first
     * request. Must be greater than 0.
     */
    public void setExpireIn(Long expireIn) {
        this.expireIn = expireIn;
    }

    /**
     * A file or folder on the local file system that the put operation uploads to Dropbox; it must exist. A folder is
     * uploaded with all the files in it and in its subfolders. When neither this option nor the CamelDropboxLocalPath
     * header (see allowLocalPathFromHeader) is set, put uploads the message body instead. When remotePath is not set,
     * this path is the Dropbox path as well, so it must then be an absolute path with / as separator. The component
     * only reads local files, it never writes them.
     */
    public void setLocalPath(String localPath) {
        this.localPath = localPath;
    }

    public boolean isAllowLocalPathFromHeader() {
        return allowLocalPathFromHeader;
    }

    /**
     * Whether the put operation may take the local file or folder to upload from the CamelDropboxLocalPath header,
     * instead of the localPath option. Disabled by default, and then a put with this header fails. Enable it only when
     * the source of the header is trusted, since it lets a message choose the local file or folder that is uploaded.
     */
    public void setAllowLocalPathFromHeader(boolean allowLocalPathFromHeader) {
        this.allowLocalPathFromHeader = allowLocalPathFromHeader;
    }

    public String getRemotePath() {
        return remotePath;
    }

    /**
     * The path on Dropbox, starting with /. put: where to upload to, by default the localPath; when the path does not
     * exist yet and ends with /, the name of the local file is appended (for the message body the
     * CamelDropboxPutFileName or CamelFileName header, else the message id). get: the file to download, or the folder
     * whose files are downloaded (only the files directly in it, unless recursive is enabled). del: the file or folder
     * to delete, a folder with all its content. move: the file or folder to move. search: the folder to search in, with
     * its subfolders (required by the search producer; when not set, a search consumer searches the whole Dropbox). The
     * CamelDropboxRemotePath header overrides it for the producer.
     */
    public void setRemotePath(String remotePath) {
        this.remotePath = remotePath;
    }

    public boolean isRecursive() {
        return recursive;
    }

    /**
     * Whether the get operation, when remotePath is a folder, downloads the files in all its subfolders as well (the
     * recursive listing of the Dropbox list_folder API). When false, only the files directly in the folder are
     * downloaded and its subfolders are skipped. The downloaded files are keyed by their full path on Dropbox, so files
     * with the same name in different subfolders are told apart.
     */
    public void setRecursive(boolean recursive) {
        this.recursive = recursive;
    }

    public String getNewRemotePath() {
        return newRemotePath;
    }

    /**
     * The path on Dropbox, starting with /, that the move operation moves the file or folder of remotePath to. Dropbox
     * does not overwrite an existing file or folder at this path. The CamelDropboxNewRemotePath header overrides it.
     */
    public void setNewRemotePath(String newRemotePath) {
        this.newRemotePath = newRemotePath;
    }

    public String getQuery() {
        return query;
    }

    /**
     * The text to search for with the search operation, the query of the Dropbox search (files/search_v2), at most 1000
     * characters. Required by search: without a query a search consumer fails to start, and a search producer fails the
     * exchange. The CamelDropboxQuery header overrides it for the producer.
     */
    public void setQuery(String query) {
        this.query = query;
    }

    public String getClientIdentifier() {
        return clientIdentifier;
    }

    /**
     * The client identifier that the Dropbox SDK sends as the HTTP User-Agent header of each request
     * (DbxRequestConfig), typically the name and version of the app such as MyApp/1.0. When not set, the value of the
     * clientIdentifier key of the dropbox.properties file on the classpath is used.
     */
    public void setClientIdentifier(String clientIdentifier) {
        this.clientIdentifier = clientIdentifier;
    }

    public DropboxOperation getOperation() {
        return operation;
    }

    /**
     * The operation to perform: put uploads, get downloads, del deletes, move moves and search searches files and
     * folders on Dropbox. The consumer supports only get and search, and runs it at each poll.
     */
    public void setOperation(DropboxOperation operation) {
        this.operation = operation;
    }

    public DropboxUploadMode getUploadMode() {
        return uploadMode;
    }

    /**
     * How the put operation treats a file that already exists on Dropbox: force overwrites it (WriteMode.OVERWRITE);
     * add (WriteMode.ADD, without autorename) never overwrites it: an upload from localPath fails when the remote path
     * exists, and for the message body Dropbox rejects the upload and the result is KO. Required by put; the
     * CamelDropboxUploadMode header overrides it.
     */
    public void setUploadMode(DropboxUploadMode uploadMode) {
        this.uploadMode = uploadMode;
    }

}
