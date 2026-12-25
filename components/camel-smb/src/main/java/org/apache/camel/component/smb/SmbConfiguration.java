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
package org.apache.camel.component.smb;

import java.net.URI;
import java.util.concurrent.TimeUnit;

import com.hierynomus.protocol.commons.socket.ProxySocketFactory;
import com.hierynomus.smbj.SmbConfig;
import org.apache.camel.component.file.GenericFileConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import org.apache.camel.util.FileUtil;
import org.apache.camel.util.StringHelper;

@UriParams
public class SmbConfiguration extends GenericFileConfiguration {

    // the defaults of smbj (ProxySocketFactory and SmbConfig)
    private static final int DEFAULT_CONNECT_TIMEOUT = 5000;
    private static final int DEFAULT_TIMEOUT = 60000;

    // component name is implied as the protocol
    private String protocol;

    @UriPath(description = "The hostname or IP address of the SMB server.")
    @Metadata(required = true)
    private String hostname;
    @UriPath(defaultValue = "445", description = "The TCP port of the SMB server.")
    private int port = 445;
    @UriPath(description = "The name of the share on the SMB server.")
    @Metadata(required = true)
    private String shareName;
    @UriPath(description = "The directory within the share: the consumer polls it, and the producer writes the files in it."
                           + " When not set, the root directory of the share is used.")
    private String path;
    @UriParam(label = "security", description = "The user name to log in to the SMB server with (NTLM authentication)."
                                                + " Required: for a guest login, set it to Guest and set no password.",
              security = "secret")
    private String username;
    @UriParam(label = "security",
              description = "The password of the user. When not set, the login uses an empty password.",
              security = "secret")
    private String password;
    @UriParam(label = "security", description = "The domain of the user, for the NTLM login.")
    private String domain;
    @UriParam(label = "consumer",
              description = "A wildcard pattern, such as *.txt, that the SMB server matches the names in each directory"
                            + " listing against: * matches any number of characters and ? a single character. The server"
                            + " does the matching (the exact rules depend on the server), so the files that do not match are"
                            + " not sent to Camel, unlike with the include option, a regular expression that Camel applies."
                            + " With recursive, the pattern also applies to the subdirectories: only the subdirectories whose"
                            + " names match are polled. When not set, all the files are listed.")
    private String searchPattern;
    @UriParam(label = "consumer",
              description = "Whether the consumer streams the file content into the route: the content is an InputStream"
                            + " that reads the file from the share as the route reads it, and the file stays open on the"
                            + " share until the exchange completes. When false, the whole file is read into memory, as a"
                            + " byte array, before the exchange is routed. Not used with localWorkDirectory, where the file"
                            + " is first written to a local file.")
    @Metadata
    private boolean streamDownload;
    @UriParam(label = "consumer,advanced", defaultValue = "true",
              description = "Whether the SMB consumer should download the file. If this "
                            + "option is set to false, then the message body will be null, but the consumer will still trigger a Camel "
                            + "Exchange that has details about the file such as file name, file size, etc. It's just that the file will "
                            + "not be downloaded.")
    private boolean download = true;
    @UriParam(label = "common",
              description = "Whether to disconnect from the SMB server (close the share, the session and the connection)"
                            + " after use: the producer after each file it writes, the consumer after each poll, once the"
                            + " last exchange of the poll is done. The next use connects and logs in again. It does not"
                            + " stop the consumer: stop the route for that.")
    private boolean disconnect;
    @UriParam(label = "producer,advanced",
              description = "Whether the producer disconnects from the SMB server after writing the file of the last"
                            + " exchange of a batch, the exchange with the CamelBatchComplete property set to true, such as"
                            + " the last file of a poll of a file consumer.")
    private boolean disconnectOnBatchComplete;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer throws the exception when, before a poll, it cannot connect and log in"
                            + " to the SMB server, or cannot create the starting directory. By default, the poll is skipped"
                            + " and a WARN is logged. When enabled, the exception goes to the rollback method of the"
                            + " PollingConsumerPollStrategy, and then to the exception handler of the consumer (the routing"
                            + " error handler with bridgeErrorHandler).")
    private boolean throwExceptionOnConnectFailed;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer checks, when it starts, that the starting directory exists on the share,"
                            + " and fails to start when it does not. Only used when autoCreate is false: autoCreate, enabled"
                            + " by default, creates the directory instead.")
    private boolean startingDirectoryMustExist;
    @Metadata(autowired = true)
    @UriParam(label = "advanced",
              description = "The smbj SmbConfig to create the SMBClient with, for the settings that have no option here,"
                            + " such as the SMB dialects, message signing, DFS, the authenticators and the buffer sizes. A"
                            + " single SmbConfig bean in the registry is used automatically. It is used as is, so it cannot"
                            + " be combined with the encryptData, connectTimeout, readTimeout, writeTimeout and"
                            + " transactTimeout options (the consumer or producer fails to be created): set them on the"
                            + " SmbConfig instead. When not set, Camel builds one with the smbj defaults: the dialects SMB"
                            + " 2.0.2 to 3.1.1, message signing enabled but required only when the server requires it, and"
                            + " no DFS.")
    private SmbConfig smbConfig;
    @UriParam(label = "security",
              description = "Whether to use SMB 3 encryption: the client offers it to the server, and when the server"
                            + " supports it, the messages after the login, including the file content, are encrypted"
                            + " (AES-128-GCM or AES-128-CCM). When the server negotiates SMB 2 or does not support"
                            + " encryption, or the login is a guest login, the session cannot be encrypted and the"
                            + " connection fails, instead of continuing unencrypted. A share that requires encryption"
                            + " (for Samba, smb encrypt = required) refuses the connection with STATUS_ACCESS_DENIED"
                            + " unless this option is enabled. By default, the messages are not encrypted.")
    private boolean encryptData;
    @UriParam(label = "advanced", defaultValue = "5000", javaType = "java.time.Duration",
              description = "The timeout, in milliseconds, for opening the TCP connection to the SMB server. 0 waits"
                            + " without a limit.")
    private int connectTimeout = DEFAULT_CONNECT_TIMEOUT;
    @UriParam(label = "advanced", defaultValue = "60000", javaType = "java.time.Duration",
              description = "The timeout, in milliseconds, for the SMB server to answer a read of file content. 0 waits"
                            + " without a limit.")
    private int readTimeout = DEFAULT_TIMEOUT;
    @UriParam(label = "advanced", defaultValue = "60000", javaType = "java.time.Duration",
              description = "The timeout, in milliseconds, for the SMB server to answer a write of file content. 0 waits"
                            + " without a limit.")
    private int writeTimeout = DEFAULT_TIMEOUT;
    @UriParam(label = "advanced", defaultValue = "60000", javaType = "java.time.Duration",
              description = "The timeout, in milliseconds, for the SMB server to answer the other requests, such as the"
                            + " login, connecting to the share, listing a directory, opening, closing, renaming, copying and"
                            + " deleting a file, and logging off. 0 waits without a limit.")
    private int transactTimeout = DEFAULT_TIMEOUT;

    @UriParam(label = "producer,advanced",
              description = "Whether to rename files by copying them on the server (SMB server-side copy) and deleting"
                            + " the original, instead of the SMB rename. It applies to every rename: the move, preMove and"
                            + " moveFailed options and the rename read lock of the consumer, and the tempFileName option and"
                            + " fileExist=Move of the producer. It takes precedence over copyAndDeleteOnRenameFail."
                            + " With readLock=rename, each read lock attempt copies the whole file twice (to the lock"
                            + " name and back), so use another read lock for large files.",
              defaultValue = "false")
    private boolean renameUsingCopy = false;

    @UriParam(label = "advanced", defaultValue = "false",
              description = "Whether to fall back to copying the file on the server (SMB server-side copy) and deleting"
                            + " the original when the SMB rename of a file fails. The fallback is immediate and logged at"
                            + " WARN.")
    private boolean copyAndDeleteOnRenameFail = false;

    public SmbConfiguration() {
        setProtocol("smb");
    }

    public SmbConfiguration(URI uri) {
        super.setDirectory("");
        setProtocol(uri.getScheme());
        setHostname(uri.getHost());
        if (uri.getPort() > 0) {
            setPort(uri.getPort());
        }
        String path = FileUtil.stripLeadingSeparator(uri.getPath());
        String share = StringHelper.before(path, "/", path);
        setShareName(share);
        String dir = StringHelper.after(path, "/");
        if (dir != null) {
            setPath(dir);
        }
    }

    public String getProtocol() {
        return protocol;
    }

    /**
     * The smb protocol to use
     */
    public void setProtocol(String protocol) {
        this.protocol = protocol;
    }

    public String getPath() {
        return path;
    }

    /**
     * The directory within the share: the consumer polls it, and the producer writes the files in it. When not set, the
     * root directory of the share is used.
     */
    public void setPath(String path) {
        this.path = path;
        super.setDirectory(path);
    }

    @Override
    public String getDirectory() {
        return super.getDirectory() == null ? "" : super.getDirectory();
    }

    public String getHostname() {
        return hostname;
    }

    /**
     * The hostname or IP address of the SMB server.
     */
    public void setHostname(String hostname) {
        this.hostname = hostname;
    }

    public int getPort() {
        return port;
    }

    /**
     * The TCP port of the SMB server.
     */
    public void setPort(int port) {
        this.port = port;
    }

    public String getShareName() {
        return shareName;
    }

    /**
     * The name of the share on the SMB server.
     */
    public void setShareName(String shareName) {
        this.shareName = shareName;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The user name to log in to the SMB server with (NTLM authentication). Required: for a guest login, set it to
     * Guest and set no password.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password of the user. When not set, the login uses an empty password.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getDomain() {
        return domain;
    }

    /**
     * The domain of the user, for the NTLM login.
     */
    public void setDomain(String domain) {
        this.domain = domain;
    }

    public String getSearchPattern() {
        return searchPattern;
    }

    /**
     * A wildcard pattern, such as *.txt, that the SMB server matches the names in each directory listing against: *
     * matches any number of characters and ? a single character. The server does the matching (the exact rules depend
     * on the server), so the files that do not match are not sent to Camel, unlike with the include option, a regular
     * expression that Camel applies. With recursive, the pattern also applies to the subdirectories: only the
     * subdirectories whose names match are polled. When not set, all the files are listed.
     */
    public void setSearchPattern(String searchPattern) {
        this.searchPattern = searchPattern;
    }

    public boolean isStreamDownload() {
        return streamDownload;
    }

    /**
     * Whether the consumer streams the file content into the route: the content is an InputStream that reads the file
     * from the share as the route reads it, and the file stays open on the share until the exchange completes. When
     * false, the whole file is read into memory, as a byte array, before the exchange is routed. Not used with
     * localWorkDirectory, where the file is first written to a local file.
     */
    public void setStreamDownload(boolean streamDownload) {
        this.streamDownload = streamDownload;
    }

    public boolean isDownload() {
        return download;
    }

    /**
     * Whether the SMB consumer should download the file. If this option is set to false, then the message body will be
     * null, but the consumer will still trigger a Camel Exchange that has details about the file such as file name,
     * file size, etc. It's just that the file will not be downloaded.
     */
    public void setDownload(boolean download) {
        this.download = download;
    }

    public boolean isDisconnect() {
        return disconnect;
    }

    /**
     * Whether to disconnect from the SMB server (close the share, the session and the connection) after use: the
     * producer after each file it writes, the consumer after each poll, once the last exchange of the poll is done. The
     * next use connects and logs in again. It does not stop the consumer: stop the route for that.
     */
    public void setDisconnect(boolean disconnect) {
        this.disconnect = disconnect;
    }

    public boolean isDisconnectOnBatchComplete() {
        return disconnectOnBatchComplete;
    }

    /**
     * Whether the producer disconnects from the SMB server after writing the file of the last exchange of a batch, the
     * exchange with the CamelBatchComplete property set to true, such as the last file of a poll of a file consumer.
     */
    public void setDisconnectOnBatchComplete(boolean disconnectOnBatchComplete) {
        this.disconnectOnBatchComplete = disconnectOnBatchComplete;
    }

    public boolean isThrowExceptionOnConnectFailed() {
        return throwExceptionOnConnectFailed;
    }

    /**
     * Whether the consumer throws the exception when, before a poll, it cannot connect and log in to the SMB server, or
     * cannot create the starting directory. By default, the poll is skipped and a WARN is logged. When enabled, the
     * exception goes to the rollback method of the PollingConsumerPollStrategy, and then to the exception handler of
     * the consumer (the routing error handler with bridgeErrorHandler).
     */
    public void setThrowExceptionOnConnectFailed(boolean throwExceptionOnConnectFailed) {
        this.throwExceptionOnConnectFailed = throwExceptionOnConnectFailed;
    }

    public boolean isStartingDirectoryMustExist() {
        return startingDirectoryMustExist;
    }

    /**
     * Whether the consumer checks, when it starts, that the starting directory exists on the share, and fails to start
     * when it does not. Only used when autoCreate is false: autoCreate, enabled by default, creates the directory
     * instead.
     */
    public void setStartingDirectoryMustExist(boolean startingDirectoryMustExist) {
        this.startingDirectoryMustExist = startingDirectoryMustExist;
    }

    public SmbConfig getSmbConfig() {
        return smbConfig;
    }

    /**
     * The smbj SmbConfig to create the SMBClient with, for the settings that have no option here, such as the SMB
     * dialects, message signing, DFS, the authenticators and the buffer sizes. A single SmbConfig bean in the registry
     * is used automatically. It is used as is, so it cannot be combined with the encryptData, connectTimeout,
     * readTimeout, writeTimeout and transactTimeout options (the consumer or producer fails to be created): set them on
     * the SmbConfig instead. When not set, Camel builds one with the smbj defaults: the dialects SMB 2.0.2 to 3.1.1,
     * message signing enabled but required only when the server requires it, and no DFS.
     */
    public void setSmbConfig(SmbConfig smbConfig) {
        this.smbConfig = smbConfig;
    }

    public boolean isEncryptData() {
        return encryptData;
    }

    /**
     * Whether to use SMB 3 encryption: the client offers it to the server, and when the server supports it, the
     * messages after the login, including the file content, are encrypted (AES-128-GCM or AES-128-CCM). When the server
     * negotiates SMB 2 or does not support encryption, or the login is a guest login, the session cannot be encrypted
     * and the connection fails, instead of continuing unencrypted. A share that requires encryption (for Samba, smb
     * encrypt = required) refuses the connection with STATUS_ACCESS_DENIED unless this option is enabled. By default,
     * the messages are not encrypted.
     */
    public void setEncryptData(boolean encryptData) {
        this.encryptData = encryptData;
    }

    public int getConnectTimeout() {
        return connectTimeout;
    }

    /**
     * The timeout, in milliseconds, for opening the TCP connection to the SMB server. 0 waits without a limit.
     */
    public void setConnectTimeout(int connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public int getReadTimeout() {
        return readTimeout;
    }

    /**
     * The timeout, in milliseconds, for the SMB server to answer a read of file content. 0 waits without a limit.
     */
    public void setReadTimeout(int readTimeout) {
        this.readTimeout = readTimeout;
    }

    public int getWriteTimeout() {
        return writeTimeout;
    }

    /**
     * The timeout, in milliseconds, for the SMB server to answer a write of file content. 0 waits without a limit.
     */
    public void setWriteTimeout(int writeTimeout) {
        this.writeTimeout = writeTimeout;
    }

    public int getTransactTimeout() {
        return transactTimeout;
    }

    /**
     * The timeout, in milliseconds, for the SMB server to answer the other requests, such as the login, connecting to
     * the share, listing a directory, opening, closing, renaming, copying and deleting a file, and logging off. 0 waits
     * without a limit.
     */
    public void setTransactTimeout(int transactTimeout) {
        this.transactTimeout = transactTimeout;
    }

    /**
     * The configuration of the SMB client: the smbConfig option, or else one built from the encryptData and timeout
     * options.
     *
     * @throws IllegalArgumentException when smbConfig is set together with one of these options, which it would ignore
     */
    public SmbConfig createSmbConfig() {
        if (smbConfig != null) {
            if (encryptData || connectTimeout != DEFAULT_CONNECT_TIMEOUT || readTimeout != DEFAULT_TIMEOUT
                    || writeTimeout != DEFAULT_TIMEOUT || transactTimeout != DEFAULT_TIMEOUT) {
                throw new IllegalArgumentException(
                        "The smbConfig option cannot be combined with the encryptData, connectTimeout, readTimeout,"
                                                   + " writeTimeout and transactTimeout options, as the SmbConfig is used as is:"
                                                   + " set them on the SmbConfig instead (an SmbConfig bean in the registry is used"
                                                   + " as smbConfig when it is the only one)");
            }
            return smbConfig;
        }
        return SmbConfig.builder()
                .withEncryptData(encryptData)
                .withSocketFactory(new ProxySocketFactory(connectTimeout))
                .withReadTimeout(readTimeout, TimeUnit.MILLISECONDS)
                .withWriteTimeout(writeTimeout, TimeUnit.MILLISECONDS)
                .withTransactTimeout(transactTimeout, TimeUnit.MILLISECONDS)
                .build();
    }

    /**
     * Returns human-readable server information for logging purpose
     */
    public String remoteServerInformation() {
        return protocol + "://" + (username != null ? username : "anonymous") + "@" + hostname + ":" + getPort();
    }

    public boolean isRenameUsingCopy() {
        return renameUsingCopy;
    }

    /**
     * Whether to rename files by copying them on the server (SMB server-side copy) and deleting the original, instead
     * of the SMB rename. It applies to every rename: the move, preMove and moveFailed options and the rename read lock
     * of the consumer, and the tempFileName option and fileExist=Move of the producer. It takes precedence over
     * copyAndDeleteOnRenameFail. With readLock=rename, each read lock attempt copies the whole file twice (to the lock
     * name and back), so use another read lock for large files.
     */
    public void setRenameUsingCopy(boolean renameUsingCopy) {
        this.renameUsingCopy = renameUsingCopy;
    }

    public boolean isCopyAndDeleteOnRenameFail() {
        return copyAndDeleteOnRenameFail;
    }

    /**
     * Whether to fall back to copying the file on the server (SMB server-side copy) and deleting the original when the
     * SMB rename of a file fails. The fallback is immediate and logged at WARN.
     */
    public void setCopyAndDeleteOnRenameFail(boolean copyAndDeleteOnRenameFail) {
        this.copyAndDeleteOnRenameFail = copyAndDeleteOnRenameFail;
    }
}
