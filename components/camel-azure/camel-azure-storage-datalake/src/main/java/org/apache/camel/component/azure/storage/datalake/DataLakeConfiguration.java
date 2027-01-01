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

import java.nio.file.OpenOption;
import java.time.Duration;
import java.util.Set;

import com.azure.core.credential.AzureSasCredential;
import com.azure.identity.ClientSecretCredential;
import com.azure.storage.common.StorageSharedKeyCredential;
import com.azure.storage.file.datalake.DataLakeServiceClient;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.azure.common.CredentialType;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class DataLakeConfiguration implements Cloneable {

    @UriPath(description = "The name of the Azure Storage account, which gives the address"
                           + " https://accountName.dfs.core.windows.net of its Data Lake Storage service. With"
                           + " SHARED_KEY_CREDENTIAL and accountKey, it is also the account name of the shared key. If"
                           + " the sharedKeyCredential option is set, the account name of that credential gives the"
                           + " address instead. Not used when serviceClient is set.")
    private String accountName;
    @UriPath(description = "The name of the file system. Required for the consumer and for each producer operation"
                           + " except listFileSystem and the file operations that get the"
                           + " CamelAzureStorageDataLakeFileClient header. The CamelAzureStorageDataLakeFileSystemName"
                           + " header replaces this option for the producer.")
    private String fileSystemName;
    @UriParam(description = "To use a com.azure.storage.common.StorageSharedKeyCredential, which holds the account name"
                            + " and an account key of the storage account, when credentialType is SHARED_KEY_CREDENTIAL."
                            + " When it is set and credentialType is not, credentialType becomes SHARED_KEY_CREDENTIAL."
                            + " Its account name gives the address of the service, and accountKey is not used. Not used"
                            + " when serviceClient is set.")
    @Metadata(autowired = true)
    private StorageSharedKeyCredential sharedKeyCredential;
    @UriParam(description = "The path of a directory in the file system, which createFile creates the file in and"
                            + " deleteDirectory deletes. The CamelAzureStorageDataLakeDirectoryName header replaces this"
                            + " option. The other operations and the consumer do not use it: for them, fileName is the"
                            + " whole path of the file.")
    private String directoryName;
    @UriParam(description = "The path of the file in the file system, such as dir/file.txt. With it, the consumer reads"
                            + " only this file, at each poll, and without it the consumer reads the files that the path"
                            + " option lists. The producer requires it for the operations on a file unless the"
                            + " CamelAzureStorageDataLakeFileClient header is set, and for createFile it is the name of"
                            + " the file to create in directoryName. The CamelAzureStorageDataLakeFileName header"
                            + " replaces this option for the producer.")
    private String fileName;
    @UriParam(label = "security", security = "secret",
              description = "To use a com.azure.identity.ClientSecretCredential, which authenticates with a client secret"
                            + " of a Microsoft Entra ID application, when credentialType is CLIENT_SECRET. When it is set,"
                            + " the clientId, clientSecret and tenantId options are not used. Not used when serviceClient"
                            + " is set.")
    @Metadata(autowired = true)
    private ClientSecretCredential clientSecretCredential;
    @UriParam(description = "To use a custom com.azure.storage.file.datalake.DataLakeServiceClient for the requests to"
                            + " the Data Lake Storage service. When this option is set or autowired, the client brings the"
                            + " address and the authentication, and credentialType and the other credential options are"
                            + " not used.")
    @Metadata(autowired = true)
    private DataLakeServiceClient serviceClient;
    @UriParam(label = "security", security = "secret",
              description = "The account key of the storage account, which authenticates the client together with"
                            + " accountName when credentialType is SHARED_KEY_CREDENTIAL. Setting it does not change"
                            + " credentialType, which must be set. Not used when sharedKeyCredential or serviceClient is"
                            + " set.")
    private String accountKey;
    @UriParam(description = "The client ID of the Microsoft Entra ID application, which authenticates the client"
                            + " together with clientSecret and tenantId when credentialType is CLIENT_SECRET. Not used"
                            + " when clientSecretCredential or serviceClient is set.")
    private String clientId;
    @UriParam(label = "security", security = "secret",
              description = "The client secret of the Microsoft Entra ID application, which authenticates the client"
                            + " together with clientId and tenantId when credentialType is CLIENT_SECRET. Not used when"
                            + " clientSecretCredential or serviceClient is set.")
    private String clientSecret;
    @UriParam(description = "The ID of the Microsoft Entra ID tenant: of the application of clientId and clientSecret"
                            + " when credentialType is CLIENT_SECRET, and the tenant that the default Azure credential"
                            + " authenticates in when credentialType is AZURE_IDENTITY. For CLIENT_SECRET, not used when"
                            + " clientSecretCredential is set. Not used when serviceClient is set.")
    private String tenantId;
    @UriParam(description = "The time, for example PT30S or 30s, within which each call to the service must complete, or"
                            + " it fails with an exception. If not set, only the timeouts of the HTTP client apply. For"
                            + " listPaths, listFileSystem and the listing of the consumer, it applies to each page of the"
                            + " listing. It does not apply to reading a file as a stream (getFile without an OutputStream"
                            + " body, and the consumer without fileDir), to openQueryInputStream and to the delete of"
                            + " deleteAfterRead. The CamelAzureStorageDataLakeTimeout header replaces this option for the"
                            + " producer.")
    private Duration timeout;
    @UriParam(description = "The path of the directory whose paths the consumer and listPaths list, relative to the root"
                            + " of the file system. The listing fails if the path does not exist. For uploadFromFile, it is"
                            + " instead the path of the local file to upload. The CamelAzureStorageDataLakePath header"
                            + " replaces this option for the producer.")
    private String path = "/";
    @UriParam(defaultValue = "false",
              description = "Whether the consumer and listPaths also list the paths in the subdirectories of path, at"
                            + " all levels. If false, they list only the direct children of path. For deleteDirectory,"
                            + " whether to delete the directory with all its content: if false, the directory must be"
                            + " empty. The CamelAzureStorageDataLakeRecursive header replaces this option for the"
                            + " producer.")
    private Boolean recursive = false;
    @UriParam(description = "The number of paths per page, at most 5000, that the service returns when the consumer or"
                            + " listPaths list paths. The consumer and listPaths still get the paths of all pages. If not"
                            + " set, the value is 1000. The CamelAzureStorageDataLakeMaxResults header replaces this"
                            + " option for the producer.")
    private Integer maxResults = 1000;
    @UriParam(defaultValue = "false",
              description = "Whether listPaths returns the owner and group of each path as user principal names instead"
                            + " of Microsoft Entra ID object IDs. Only for an account with a hierarchical namespace. The"
                            + " CamelAzureStorageDataLakeUserPrincipalNameReturned header replaces this option.")
    private Boolean userPrincipalNameReturned = false;
    @UriParam(description = "A Java regular expression that the whole path of a listed file or directory must match,"
                            + " for example .*\\.csv, for the consumer to read it or for listPaths to return it. The"
                            + " paths are filtered after they are listed. The CamelAzureStorageDataLakeRegex header"
                            + " replaces this option for the producer.")
    private String regex;
    @UriParam(description = "The local directory to download files into. When it is set, the consumer downloads each file"
                            + " into this directory, and the body is that java.io.File instead of a stream, with the"
                            + " properties of the file in headers. downloadToFile requires it, and the"
                            + " CamelAzureStorageDataLakeFileDir header replaces it. The local file is named after the"
                            + " last segment of the path of the file, and a local file that already exists is replaced."
                            + " When the consumer lists files with recursive=true, the local file keeps the subdirectories"
                            + " of the file below the path option instead.")
    private String fileDir;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Delete a file from the file system once its exchange has completed. When the exchange fails,"
                            + " the file is not deleted, so it is consumed again at the next poll.")
    private boolean deleteAfterRead;
    @UriParam(description = "A position in bytes in the file. For appendToFile, the position at which the appended data"
                            + " starts; if not set, the current committed length of the file, and the"
                            + " CamelAzureStorageDataLakeFileOffset header replaces it. Together with dataCount, the"
                            + " position of the first byte to read, for the consumer, getFile and downloadToFile.")
    private Long fileOffset;
    @UriParam(description = "The number of bytes to read from fileOffset, for the consumer, getFile and downloadToFile. Only"
                            + " used when fileOffset is set too; otherwise the whole file is read. The"
                            + " CamelAzureStorageDataLakeFileRange header replaces both options for the producer.")
    private Long dataCount;
    @UriParam(description = "How many more times the Azure SDK requests the rest of the file, from where it stopped, when"
                            + " reading the content of a download fails: for getFile with an OutputStream body,"
                            + " downloadToFile and the consumer with fileDir. The default 0 turns these retries off, rather"
                            + " than the 5 retries of the SDK. Must be 0 or more.")
    private int maxRetryRequests;
    @UriParam(defaultValue = "true",
              description = "Whether getFile closes the OutputStream body that it writes the file into, once the download"
                            + " is done. If false, the route must close it.")
    private Boolean closeStreamAfterRead = true;
    @UriParam(description = "How long, in milliseconds, the link that downloadLink generates stays valid. It is rounded down"
                            + " to whole seconds. If not set, the link is valid for 1 hour. The link holds a service SAS"
                            + " with read permission, which the client can only sign with a shared key"
                            + " (SHARED_KEY_CREDENTIAL). The CamelAzureStorageDataLakeDownloadLinkExpiration header"
                            + " replaces this option.")
    private Long downloadLinkExpiration;
    @UriParam(defaultValue = "false",
              description = "Whether flushToFile keeps the appended data beyond position that it does not commit. If false,"
                            + " the service deletes that uncommitted data. The"
                            + " CamelAzureStorageDataLakeRetainCommitedData header replaces this option.")
    private Boolean retainUncommitedData = false;
    @UriParam(defaultValue = "false",
              description = "Whether the file changed event that flushToFile raises, when Azure Storage events are"
                            + " enabled, tells that the file is complete (true) or that it was modified (false). The"
                            + " CamelAzureStorageDataLakeClose header replaces this option.")
    private Boolean close = false;
    @UriParam(description = "The length in bytes of the file once flushToFile has committed the appended data, including"
                            + " the data committed before. If not set, the current committed length of the file, which"
                            + " commits no newly appended data. The CamelAzureStorageDataLakePosition header replaces"
                            + " this option.")
    private Long position;
    @UriParam(description = "The query expression of openQueryInputStream, in the SQL-like syntax of query acceleration,"
                            + " for example SELECT * from BlobStorage. Required for openQueryInputStream unless the"
                            + " CamelAzureStorageDataLakeQueryOptions header is set. The"
                            + " CamelAzureStorageDataLakeExpression header replaces this option.")
    private String expression;
    @UriParam(description = "The POSIX access permissions of the file that createFile and upload create, for the owner,"
                            + " the owning group and others, in symbolic (rwxr-x---) or 4-digit octal (0750) notation."
                            + " Only for an account with a hierarchical namespace. The"
                            + " CamelAzureStorageDataLakePermission header replaces this option.")
    private String permission;
    @UriParam(description = "The umask, in 4-digit octal notation such as 0027, that restricts the permissions of the file"
                            + " that createFile and upload create. Only for an account with a hierarchical namespace. The"
                            + " CamelAzureStorageDataLakeUmask header replaces this option.")
    private String umask;
    @UriParam(description = "The java.nio.file.OpenOption set that opens or creates the local file that downloadToFile and"
                            + " the consumer with fileDir write into. If not set, CREATE_NEW, READ and WRITE. The"
                            + " CamelAzureStorageDataLakeOpenOptions header replaces this option for the producer.")
    private Set<OpenOption> openOptions;
    @UriParam(label = "security", security = "secret",
              description = "The shared access signature (SAS) token that authenticates the client when credentialType is"
                            + " AZURE_SAS. Setting it does not change credentialType, which must be set. Not used when"
                            + " sasCredential or serviceClient is set.")
    private String sasSignature;
    @UriParam(label = "security", security = "secret",
              description = "To use a com.azure.core.credential.AzureSasCredential, which holds a shared access signature"
                            + " (SAS) token, when credentialType is AZURE_SAS. When it is set and credentialType is not,"
                            + " credentialType becomes AZURE_SAS, unless sharedKeyCredential is set. When it is set,"
                            + " sasSignature is not used. Not used when serviceClient is set.")
    @Metadata(autowired = true)
    private AzureSasCredential sasCredential;

    @UriParam(label = "producer", defaultValue = "listFileSystem",
              description = "The operation that the producer performs. The CamelAzureStorageDataLakeOperation header"
                            + " replaces this option.")
    private DataLakeOperationsDefinition operation = DataLakeOperationsDefinition.listFileSystem;

    @UriParam(label = "common", enums = "CLIENT_SECRET,SHARED_KEY_CREDENTIAL,AZURE_IDENTITY,AZURE_SAS,SERVICE_CLIENT_INSTANCE",
              defaultValue = "CLIENT_SECRET",
              description = "How the client authenticates. CLIENT_SECRET uses clientSecretCredential, or clientId,"
                            + " clientSecret and tenantId. SHARED_KEY_CREDENTIAL uses sharedKeyCredential, or accountName"
                            + " and accountKey. AZURE_IDENTITY uses the default Azure credential, which tries environment"
                            + " variables, workload identity, managed identity, the Azure CLI and other sources, in the"
                            + " tenant of tenantId if set. AZURE_SAS uses sasCredential or sasSignature."
                            + " SERVICE_CLIENT_INSTANCE uses serviceClient. If not set, it follows the credential object"
                            + " that is set: sharedKeyCredential, sasCredential or clientSecretCredential, in this order,"
                            + " and otherwise CLIENT_SECRET. Not used when serviceClient is set.")
    private CredentialType credentialType;

    public DataLakeOperationsDefinition getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelAzureStorageDataLakeOperation header replaces this option.
     */
    public void setOperation(DataLakeOperationsDefinition operation) {
        this.operation = operation;
    }

    public String getUmask() {
        return umask;
    }

    /**
     * The umask, in 4-digit octal notation such as 0027, that restricts the permissions of the file that createFile and
     * upload create. Only for an account with a hierarchical namespace. The CamelAzureStorageDataLakeUmask header
     * replaces this option.
     */
    public void setUmask(String umask) {
        this.umask = umask;
    }

    public String getPermission() {
        return permission;
    }

    /**
     * The POSIX access permissions of the file that createFile and upload create, for the owner, the owning group and
     * others, in symbolic (rwxr-x---) or 4-digit octal (0750) notation. Only for an account with a hierarchical
     * namespace. The CamelAzureStorageDataLakePermission header replaces this option.
     */
    public void setPermission(String permission) {
        this.permission = permission;
    }

    public String getExpression() {
        return expression;
    }

    /**
     * The query expression of openQueryInputStream, in the SQL-like syntax of query acceleration, for example SELECT *
     * from BlobStorage. Required for openQueryInputStream unless the CamelAzureStorageDataLakeQueryOptions header is
     * set. The CamelAzureStorageDataLakeExpression header replaces this option.
     */
    public void setExpression(String expression) {
        this.expression = expression;
    }

    public Long getPosition() {
        return position;
    }

    /**
     * The length in bytes of the file once flushToFile has committed the appended data, including the data committed
     * before. If not set, the current committed length of the file, which commits no newly appended data. The
     * CamelAzureStorageDataLakePosition header replaces this option.
     */
    public void setPosition(Long position) {
        this.position = position;
    }

    public Boolean getClose() {
        return close;
    }

    /**
     * Whether the file changed event that flushToFile raises, when Azure Storage events are enabled, tells that the
     * file is complete (true) or that it was modified (false). The CamelAzureStorageDataLakeClose header replaces this
     * option.
     */
    public void setClose(Boolean close) {
        this.close = close;
    }

    public Boolean getRetainUncommitedData() {
        return retainUncommitedData;
    }

    /**
     * Whether flushToFile keeps the appended data beyond position that it does not commit. If false, the service
     * deletes that uncommitted data. The CamelAzureStorageDataLakeRetainCommitedData header replaces this option.
     */
    public void setRetainUncommitedData(Boolean retainUncommitedData) {
        this.retainUncommitedData = retainUncommitedData;
    }

    public Long getDownloadLinkExpiration() {
        return downloadLinkExpiration;
    }

    /**
     * How long, in milliseconds, the link that downloadLink generates stays valid. It is rounded down to whole seconds.
     * If not set, the link is valid for 1 hour. The link holds a service SAS with read permission, which the client can
     * only sign with a shared key (SHARED_KEY_CREDENTIAL). The CamelAzureStorageDataLakeDownloadLinkExpiration header
     * replaces this option.
     */
    public void setDownloadLinkExpiration(Long downloadLinkExpiration) {
        this.downloadLinkExpiration = downloadLinkExpiration;
    }

    public Boolean getCloseStreamAfterRead() {
        return closeStreamAfterRead;
    }

    /**
     * Whether getFile closes the OutputStream body that it writes the file into, once the download is done. If false,
     * the route must close it.
     */
    public void setCloseStreamAfterRead(Boolean closeStreamAfterRead) {
        this.closeStreamAfterRead = closeStreamAfterRead;
    }

    public int getMaxRetryRequests() {
        return maxRetryRequests;
    }

    /**
     * How many more times the Azure SDK requests the rest of the file, from where it stopped, when reading the content
     * of a download fails: for getFile with an OutputStream body, downloadToFile and the consumer with fileDir. The
     * default 0 turns these retries off, rather than the 5 retries of the SDK. Must be 0 or more.
     */
    public void setMaxRetryRequests(int maxRetryRequests) {
        this.maxRetryRequests = maxRetryRequests;
    }

    public Long getFileOffset() {
        return fileOffset;
    }

    /**
     * A position in bytes in the file. For appendToFile, the position at which the appended data starts; if not set,
     * the current committed length of the file, and the CamelAzureStorageDataLakeFileOffset header replaces it.
     * Together with dataCount, the position of the first byte to read, for the consumer, getFile and downloadToFile.
     */
    public void setFileOffset(Long fileOffset) {
        this.fileOffset = fileOffset;
    }

    public Long getDataCount() {
        return dataCount;
    }

    /**
     * The number of bytes to read from fileOffset, for the consumer, getFile and downloadToFile. Only used when
     * fileOffset is set too; otherwise the whole file is read. The CamelAzureStorageDataLakeFileRange header replaces
     * both options for the producer.
     */
    public void setDataCount(Long dataCount) {
        this.dataCount = dataCount;
    }

    public String getFileDir() {
        return fileDir;
    }

    /**
     * The local directory to download files into. When it is set, the consumer downloads each file into this directory,
     * and the body is that java.io.File instead of a stream, with the properties of the file in headers. downloadToFile
     * requires it, and the CamelAzureStorageDataLakeFileDir header replaces it. The local file is named after the last
     * segment of the path of the file, and a local file that already exists is replaced. When the consumer lists files
     * with recursive=true, the local file keeps the subdirectories of the file below the path option instead.
     */
    public void setFileDir(String fileDir) {
        this.fileDir = fileDir;
    }

    public String getRegex() {
        return regex;
    }

    /**
     * A Java regular expression that the whole path of a listed file or directory must match, for example .*\.csv, for
     * the consumer to read it or for listPaths to return it. The paths are filtered after they are listed. The
     * CamelAzureStorageDataLakeRegex header replaces this option for the producer.
     */
    public void setRegex(String regex) {
        this.regex = regex;
    }

    public Boolean getUserPrincipalNameReturned() {
        return userPrincipalNameReturned;
    }

    /**
     * Whether listPaths returns the owner and group of each path as user principal names instead of Microsoft Entra ID
     * object IDs. Only for an account with a hierarchical namespace. The
     * CamelAzureStorageDataLakeUserPrincipalNameReturned header replaces this option.
     */
    public void setUserPrincipalNameReturned(Boolean userPrincipalNameReturned) {
        this.userPrincipalNameReturned = userPrincipalNameReturned;
    }

    public Integer getMaxResults() {
        return maxResults;
    }

    /**
     * The number of paths per page, at most 5000, that the service returns when the consumer or listPaths list paths.
     * The consumer and listPaths still get the paths of all pages. If not set, the value is 1000. The
     * CamelAzureStorageDataLakeMaxResults header replaces this option for the producer.
     */
    public void setMaxResults(Integer maxResults) {
        this.maxResults = maxResults;
    }

    public boolean isDeleteAfterRead() {
        return deleteAfterRead;
    }

    /**
     * Delete a file from the file system once its exchange has completed. When the exchange fails, the file is not
     * deleted, so it is consumed again at the next poll.
     */
    public void setDeleteAfterRead(boolean deleteAfterRead) {
        this.deleteAfterRead = deleteAfterRead;
    }

    public Boolean getRecursive() {
        return recursive;
    }

    /**
     * Whether the consumer and listPaths also list the paths in the subdirectories of path, at all levels. If false,
     * they list only the direct children of path. For deleteDirectory, whether to delete the directory with all its
     * content: if false, the directory must be empty. The CamelAzureStorageDataLakeRecursive header replaces this
     * option for the producer.
     */
    public void setRecursive(Boolean recursive) {
        this.recursive = recursive;
    }

    public String getPath() {
        return path;
    }

    /**
     * The path of the directory whose paths the consumer and listPaths list, relative to the root of the file system.
     * The listing fails if the path does not exist. For uploadFromFile, it is instead the path of the local file to
     * upload. The CamelAzureStorageDataLakePath header replaces this option for the producer.
     */
    public void setPath(String path) {
        this.path = path;
    }

    public Duration getTimeout() {
        return timeout;
    }

    /**
     * The time, for example PT30S or 30s, within which each call to the service must complete, or it fails with an
     * exception. If not set, only the timeouts of the HTTP client apply. For listPaths, listFileSystem and the listing
     * of the consumer, it applies to each page of the listing. It does not apply to reading a file as a stream (getFile
     * without an OutputStream body, and the consumer without fileDir), to openQueryInputStream and to the delete of
     * deleteAfterRead. The CamelAzureStorageDataLakeTimeout header replaces this option for the producer.
     */
    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public String getAccountName() {
        return accountName;
    }

    /**
     * The name of the Azure Storage account, which gives the address https://accountName.dfs.core.windows.net of its
     * Data Lake Storage service. With SHARED_KEY_CREDENTIAL and accountKey, it is also the account name of the shared
     * key. If the sharedKeyCredential option is set, the account name of that credential gives the address instead. Not
     * used when serviceClient is set.
     */
    public void setAccountName(String accountName) {
        this.accountName = accountName;
    }

    public String getFileSystemName() {
        return fileSystemName;
    }

    /**
     * The name of the file system. Required for the consumer and for each producer operation except listFileSystem and
     * the file operations that get the CamelAzureStorageDataLakeFileClient header. The
     * CamelAzureStorageDataLakeFileSystemName header replaces this option for the producer.
     */
    public void setFileSystemName(String fileSystemName) {
        this.fileSystemName = fileSystemName;
    }

    public StorageSharedKeyCredential getSharedKeyCredential() {
        return sharedKeyCredential;
    }

    /**
     * To use a com.azure.storage.common.StorageSharedKeyCredential, which holds the account name and an account key of
     * the storage account, when credentialType is SHARED_KEY_CREDENTIAL. When it is set and credentialType is not,
     * credentialType becomes SHARED_KEY_CREDENTIAL. Its account name gives the address of the service, and accountKey
     * is not used. Not used when serviceClient is set.
     */
    public void setSharedKeyCredential(StorageSharedKeyCredential sharedKeyCredential) {
        this.sharedKeyCredential = sharedKeyCredential;
    }

    public String getDirectoryName() {
        return directoryName;
    }

    /**
     * The path of a directory in the file system, which createFile creates the file in and deleteDirectory deletes. The
     * CamelAzureStorageDataLakeDirectoryName header replaces this option. The other operations and the consumer do not
     * use it: for them, fileName is the whole path of the file.
     */
    public void setDirectoryName(String directoryName) {
        this.directoryName = directoryName;
    }

    public String getFileName() {
        return fileName;
    }

    /**
     * The path of the file in the file system, such as dir/file.txt. With it, the consumer reads only this file, at
     * each poll, and without it the consumer reads the files that the path option lists. The producer requires it for
     * the operations on a file unless the CamelAzureStorageDataLakeFileClient header is set, and for createFile it is
     * the name of the file to create in directoryName. The CamelAzureStorageDataLakeFileName header replaces this
     * option for the producer.
     */
    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public ClientSecretCredential getClientSecretCredential() {
        return clientSecretCredential;
    }

    /**
     * To use a com.azure.identity.ClientSecretCredential, which authenticates with a client secret of a Microsoft Entra
     * ID application, when credentialType is CLIENT_SECRET. When it is set, the clientId, clientSecret and tenantId
     * options are not used. Not used when serviceClient is set.
     */
    public void setClientSecretCredential(ClientSecretCredential clientSecretCredential) {
        this.clientSecretCredential = clientSecretCredential;
    }

    public DataLakeServiceClient getServiceClient() {
        return serviceClient;
    }

    /**
     * To use a custom com.azure.storage.file.datalake.DataLakeServiceClient for the requests to the Data Lake Storage
     * service. When this option is set or autowired, the client brings the address and the authentication, and
     * credentialType and the other credential options are not used.
     */
    public void setServiceClient(DataLakeServiceClient serviceClient) {
        this.serviceClient = serviceClient;
    }

    public String getAccountKey() {
        return accountKey;
    }

    /**
     * The account key of the storage account, which authenticates the client together with accountName when
     * credentialType is SHARED_KEY_CREDENTIAL. Setting it does not change credentialType, which must be set. Not used
     * when sharedKeyCredential or serviceClient is set.
     */
    public void setAccountKey(String accountKey) {
        this.accountKey = accountKey;
    }

    public String getClientId() {
        return clientId;
    }

    /**
     * The client ID of the Microsoft Entra ID application, which authenticates the client together with clientSecret
     * and tenantId when credentialType is CLIENT_SECRET. Not used when clientSecretCredential or serviceClient is set.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getClientSecret() {
        return clientSecret;
    }

    /**
     * The client secret of the Microsoft Entra ID application, which authenticates the client together with clientId
     * and tenantId when credentialType is CLIENT_SECRET. Not used when clientSecretCredential or serviceClient is set.
     */
    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getTenantId() {
        return tenantId;
    }

    /**
     * The ID of the Microsoft Entra ID tenant: of the application of clientId and clientSecret when credentialType is
     * CLIENT_SECRET, and the tenant that the default Azure credential authenticates in when credentialType is
     * AZURE_IDENTITY. For CLIENT_SECRET, not used when clientSecretCredential is set. Not used when serviceClient is
     * set.
     */
    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public Set<OpenOption> getOpenOptions() {
        return openOptions;
    }

    /**
     * The java.nio.file.OpenOption set that opens or creates the local file that downloadToFile and the consumer with
     * fileDir write into. If not set, CREATE_NEW, READ and WRITE. The CamelAzureStorageDataLakeOpenOptions header
     * replaces this option for the producer.
     */
    public void setOpenOptions(Set<OpenOption> openOptions) {
        this.openOptions = openOptions;
    }

    public String getSasSignature() {
        return sasSignature;
    }

    /**
     * The shared access signature (SAS) token that authenticates the client when credentialType is AZURE_SAS. Setting
     * it does not change credentialType, which must be set. Not used when sasCredential or serviceClient is set.
     */
    public void setSasSignature(String sasSignature) {
        this.sasSignature = sasSignature;
    }

    public AzureSasCredential getSasCredential() {
        return sasCredential;
    }

    /**
     * To use a com.azure.core.credential.AzureSasCredential, which holds a shared access signature (SAS) token, when
     * credentialType is AZURE_SAS. When it is set and credentialType is not, credentialType becomes AZURE_SAS, unless
     * sharedKeyCredential is set. When it is set, sasSignature is not used. Not used when serviceClient is set.
     */
    public void setSasCredential(AzureSasCredential sasCredential) {
        this.sasCredential = sasCredential;
    }

    public CredentialType getCredentialType() {
        return credentialType;
    }

    /**
     * How the client authenticates. CLIENT_SECRET uses clientSecretCredential, or clientId, clientSecret and tenantId.
     * SHARED_KEY_CREDENTIAL uses sharedKeyCredential, or accountName and accountKey. AZURE_IDENTITY uses the default
     * Azure credential, which tries environment variables, workload identity, managed identity, the Azure CLI and other
     * sources, in the tenant of tenantId if set. AZURE_SAS uses sasCredential or sasSignature. SERVICE_CLIENT_INSTANCE
     * uses serviceClient. If not set, it follows the credential object that is set: sharedKeyCredential, sasCredential
     * or clientSecretCredential, in this order, and otherwise CLIENT_SECRET. Not used when serviceClient is set.
     */
    public void setCredentialType(CredentialType credentialType) {
        this.credentialType = credentialType;
    }

    public DataLakeConfiguration copy() {
        try {
            return (DataLakeConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
