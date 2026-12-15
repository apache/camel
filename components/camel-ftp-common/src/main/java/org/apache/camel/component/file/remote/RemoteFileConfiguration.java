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
package org.apache.camel.component.file.remote;

import java.net.URI;

import org.apache.camel.component.file.GenericFileConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;

/**
 * Configuration of the FTP server
 */
public abstract class RemoteFileConfiguration extends GenericFileConfiguration {

    /**
     * Path separator as either unix or windows style.
     * <p/>
     * UNIX = Path separator / is used Windows = Path separator \ is used Auto = Use existing path separator in file
     * name
     */
    public enum PathSeparator {
        UNIX,
        Windows,
        Auto
    }

    // component name is implied as the protocol, eg ftp/ftps etc
    private String protocol;
    @UriPath(description = "The host name or IP address of the remote server.")
    @Metadata(required = true)
    private String host;
    @UriPath(description = "The port of the remote server. When not set, the default port of the protocol is used.")
    private int port;
    @UriPath(name = "directoryName", description = "The starting directory")
    private String directoryName;
    @UriParam(label = "security", security = "secret",
              description = "The user name to log in with. For ftp and ftps, the login is anonymous when it is not set.")
    private String username;
    @UriParam(label = "security", security = "secret", description = "Password to use for login")
    private String password;
    @UriParam(description = "Whether to transfer files in binary mode (true) or in ASCII mode (false). Only ftp and ftps"
                            + " use it: sftp and mina-sftp transfer the bytes of the file as they are.")
    private boolean binary;
    @UriParam(description = "Whether to use passive mode for the data connections, in which the client connects to the"
                            + " server, instead of active mode (the default), in which the server connects to the client."
                            + " Only ftp and ftps use it.")
    private boolean passiveMode;
    @UriParam(defaultValue = "10000", label = "advanced",
              description = "The timeout in milliseconds for establishing the connection to the server. For sftp,"
                            + " mina-sftp and scp, it also applies to the SSH handshake and the login. 0 means no timeout.",
              javaType = "java.time.Duration")
    private int connectTimeout = 10000;
    @UriParam(defaultValue = "30000", label = "advanced",
              description = "The data timeout in milliseconds. For ftp and ftps, it is the read timeout of the data"
                            + " connection (the data timeout of the Apache Commons Net FTPClient), and 0 means no timeout."
                            + " For scp, it is the timeout of the JSch session. The sftp and mina-sftp components do not"
                            + " use it.",
              javaType = "java.time.Duration")
    private int timeout = 30000;
    @UriParam(defaultValue = "300000", label = "advanced",
              description = "The socket timeout (SO_TIMEOUT) in milliseconds, so that a connection whose server no longer"
                            + " answers does not hang. For ftp and ftps, it is the read timeout of the control connection:"
                            + " a command whose reply does not come within this time fails. For sftp, it is the timeout of"
                            + " the JSch session: when the server sends nothing for this time, JSch sends a keep-alive"
                            + " message, and closes the connection after serverAliveCountMax such messages; it is not used"
                            + " when serverAliveInterval is set. The mina-sftp and scp components do not use it. 0 means"
                            + " no timeout.",
              javaType = "java.time.Duration")
    private int soTimeout = 300000;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer throws an exception when it cannot connect or log in to the server,"
                            + " or cannot create the starting directory. By default, the consumer logs a WARN and skips"
                            + " the poll. When enabled, the exception goes to the rollback method of the poll strategy"
                            + " (the pollStrategy option), which can handle it.")
    private boolean throwExceptionOnConnectFailed;
    @UriParam(label = "advanced",
              description = "The SITE commands to send to the FTP server after login. Separate several commands with a"
                            + " new line character. If the server does not accept a command, the connection fails.")
    private String siteCommand;
    @UriParam(defaultValue = "true", label = "advanced",
              description = "Whether to change directory one level at a time when traversing directories to download"
                            + " files, and when uploading a file to a directory. When disabled, the file operations use the"
                            + " full path instead, for example when the server does not allow changing directory. For ftp"
                            + " and ftps, stepwise cannot be used together with streamDownload.")
    private boolean stepwise = true;
    @UriParam(defaultValue = "UNIX",
              description = "The path separator to use in the paths that Camel sends to the server: UNIX replaces each"
                            + " backslash with a slash, Windows replaces each slash with a backslash, and Auto leaves the"
                            + " separators of the path as they are.")
    private PathSeparator separator = PathSeparator.UNIX;
    @UriParam(label = "consumer",
              description = "How the consumer downloads a file when no localWorkDirectory is set. When true, the message"
                            + " body is the stream of the remote file, which the route reads as the file is downloaded."
                            + " When false, the whole file is loaded into memory before it is sent to the route. For ftp"
                            + " and ftps, stepwise must then be set to false, as both cannot be enabled at the same time.")
    private boolean streamDownload;
    @UriParam(defaultValue = "true", label = "consumer,advanced",
              description = "Whether the consumer lists the directory on the server to find the files to download (the"
                            + " LIST command for ftp and ftps). Set it to false when the server does not allow listing:"
                            + " the consumer then only downloads the file named by the fileName option, which must be set,"
                            + " and the file has no meta-data such as size, timestamp and permissions, as only a listing"
                            + " gives them.")
    private boolean useList = true;
    @UriParam(label = "consumer,advanced",
              description = "Whether the consumer ignores a directory or file that does not exist, or that it has no"
                            + " permission for, when it lists a directory or downloads a file. By default, an exception is"
                            + " thrown.")
    private boolean ignoreFileNotFoundOrPermissionError;
    @UriParam(label = "common,advanced", defaultValue = "true",
              description = "Whether to send a noop command to check that the connection is still valid, as a "
                            + "pre-write check before uploading files (producer) and before each poll (consumer), and "
                            + "for ftp and ftps also before renaming or deleting a file on the server, such as when "
                            + "the consumer moves or deletes a processed file. <p/> This is enabled by default, which "
                            + "allows to silently re-connect if the connection was lost. However if this causes "
                            + "problems, you can turn this option off, and the consumer then only checks whether the "
                            + "client still regards itself as connected, before each poll and before each rename or "
                            + "delete. For ftp and ftps the client does not notice a connection that the server has "
                            + "closed, so it is found only when the next operation fails. After a failure caused by "
                            + "an I/O error, the consumer sends a noop before the next poll, and connects again if "
                            + "the noop fails. If the server closes idle connections and the delay between polls is "
                            + "longer than its idle timeout, every other poll then fails, so keep this option on for "
                            + "such a consumer. Likewise, when the server closes the idle connection while a "
                            + "long-running route processes a file, the rename or delete of that file fails, so the "
                            + "file stays and is polled again, unless an idempotent repository prevents that. For "
                            + "sftp and mina-sftp the client notices a closed connection, but not one that dropped "
                            + "silently. For sftp the noop is a keep-alive message that does not wait for a reply, so "
                            + "it does not find such a connection either. For mina-sftp such a connection is then "
                            + "found by the next poll, which fails before the consumer connects again. Set "
                            + "serverAliveInterval to let the client close such a connection itself.")
    private boolean sendNoop = true;

    protected RemoteFileConfiguration() {
    }

    protected RemoteFileConfiguration(URI uri) {
        configure(uri);
    }

    @Override
    public boolean needToNormalize() {
        return false;
    }

    @Override
    public void configure(URI uri) {
        super.configure(uri);
        // after configure the directory has been resolved, so we can use it for
        // directoryName
        // (directoryName is the name we use in the other file components, to
        // use consistent name)
        setDirectoryName(getDirectory());
        setProtocol(uri.getScheme());
        setDefaultPort();

        // UserInfo can contain both username and password as:
        // user:pwd@ftpserver
        // see: http://en.wikipedia.org/wiki/URI_scheme
        String username = uri.getUserInfo();
        String pw = null;
        if (username != null && username.contains(":")) {
            pw = StringHelper.after(username, ":");
            username = StringHelper.before(username, ":");
        }
        if (username != null) {
            setUsername(username);
        }
        if (pw != null) {
            setPassword(pw);
        }

        setHost(uri.getHost());
        setPort(uri.getPort());
    }

    /**
     * Returns human readable server information for logging purpose
     */
    public String remoteServerInformation() {
        return protocol + "://" + (username != null ? username : "anonymous") + "@" + host + ":" + getPort();
    }

    protected abstract void setDefaultPort();

    public String getHost() {
        return host;
    }

    /**
     * The host name or IP address of the remote server.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    /**
     * The port of the remote server. When not set, the default port of the protocol is used.
     */
    public void setPort(int port) {
        // only set port if provided with a positive number
        if (port > 0) {
            this.port = port;
        }
    }

    public String getPassword() {
        return password;
    }

    /**
     * Password to use for login
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getProtocol() {
        return protocol;
    }

    /**
     * The ftp protocol to use
     */
    public void setProtocol(String protocol) {
        this.protocol = protocol;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The user name to log in with. For ftp and ftps, the login is anonymous when it is not set.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getDirectoryName() {
        return directoryName;
    }

    /**
     * The starting directory
     */
    public void setDirectoryName(String directoryName) {
        this.directoryName = directoryName;
    }

    public boolean isBinary() {
        return binary;
    }

    /**
     * Whether to transfer files in binary mode (true) or in ASCII mode (false). Only ftp and ftps use it: sftp and
     * mina-sftp transfer the bytes of the file as they are.
     */
    public void setBinary(boolean binary) {
        this.binary = binary;
    }

    public boolean isPassiveMode() {
        return passiveMode;
    }

    /**
     * Whether to use passive mode for the data connections, in which the client connects to the server, instead of
     * active mode (the default), in which the server connects to the client. Only ftp and ftps use it.
     */
    public void setPassiveMode(boolean passiveMode) {
        this.passiveMode = passiveMode;
    }

    public int getConnectTimeout() {
        return connectTimeout;
    }

    /**
     * The timeout in milliseconds for establishing the connection to the server. For sftp, mina-sftp and scp, it also
     * applies to the SSH handshake and the login. 0 means no timeout.
     */
    public void setConnectTimeout(int connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public int getTimeout() {
        return timeout;
    }

    /**
     * The data timeout in milliseconds. For ftp and ftps, it is the read timeout of the data connection (the data
     * timeout of the Apache Commons Net FTPClient), and 0 means no timeout. For scp, it is the timeout of the JSch
     * session. The sftp and mina-sftp components do not use it.
     */
    public void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    public int getSoTimeout() {
        return soTimeout;
    }

    /**
     * The socket timeout (SO_TIMEOUT) in milliseconds, so that a connection whose server no longer answers does not
     * hang. For ftp and ftps, it is the read timeout of the control connection: a command whose reply does not come
     * within this time fails. For sftp, it is the timeout of the JSch session: when the server sends nothing for this
     * time, JSch sends a keep-alive message, and closes the connection after serverAliveCountMax such messages; it is
     * not used when serverAliveInterval is set. The mina-sftp and scp components do not use it. 0 means no timeout.
     */
    public void setSoTimeout(int soTimeout) {
        this.soTimeout = soTimeout;
    }

    public boolean isThrowExceptionOnConnectFailed() {
        return throwExceptionOnConnectFailed;
    }

    /**
     * Whether the consumer throws an exception when it cannot connect or log in to the server, or cannot create the
     * starting directory. By default, the consumer logs a WARN and skips the poll. When enabled, the exception goes to
     * the rollback method of the poll strategy (the pollStrategy option), which can handle it.
     */
    public void setThrowExceptionOnConnectFailed(boolean throwExceptionOnConnectFailed) {
        this.throwExceptionOnConnectFailed = throwExceptionOnConnectFailed;
    }

    public String getSiteCommand() {
        return siteCommand;
    }

    /**
     * The SITE commands to send to the FTP server after login. Separate several commands with a new line character. If
     * the server does not accept a command, the connection fails.
     */
    public void setSiteCommand(String siteCommand) {
        this.siteCommand = siteCommand;
    }

    public boolean isStepwise() {
        return stepwise;
    }

    /**
     * Whether to change directory one level at a time when traversing directories to download files, and when uploading
     * a file to a directory. When disabled, the file operations use the full path instead, for example when the server
     * does not allow changing directory. For ftp and ftps, stepwise cannot be used together with streamDownload.
     */
    public void setStepwise(boolean stepwise) {
        this.stepwise = stepwise;
    }

    public PathSeparator getSeparator() {
        return separator;
    }

    /**
     * The path separator to use in the paths that Camel sends to the server: UNIX replaces each backslash with a slash,
     * Windows replaces each slash with a backslash, and Auto leaves the separators of the path as they are.
     */
    public void setSeparator(PathSeparator separator) {
        this.separator = separator;
    }

    public boolean isStreamDownload() {
        return streamDownload;
    }

    /**
     * How the consumer downloads a file when no localWorkDirectory is set. When true, the message body is the stream of
     * the remote file, which the route reads as the file is downloaded. When false, the whole file is loaded into
     * memory before it is sent to the route. For ftp and ftps, stepwise must then be set to false, as both cannot be
     * enabled at the same time.
     */
    public void setStreamDownload(boolean streamDownload) {
        this.streamDownload = streamDownload;
    }

    public boolean isUseList() {
        return useList;
    }

    /**
     * Whether the consumer lists the directory on the server to find the files to download (the LIST command for ftp
     * and ftps). Set it to false when the server does not allow listing: the consumer then only downloads the file
     * named by the fileName option, which must be set, and the file has no meta-data such as size, timestamp and
     * permissions, as only a listing gives them.
     */
    public void setUseList(boolean useList) {
        this.useList = useList;
    }

    public boolean isIgnoreFileNotFoundOrPermissionError() {
        return ignoreFileNotFoundOrPermissionError;
    }

    /**
     * Whether the consumer ignores a directory or file that does not exist, or that it has no permission for, when it
     * lists a directory or downloads a file. By default, an exception is thrown.
     */
    public void setIgnoreFileNotFoundOrPermissionError(boolean ignoreFileNotFoundOrPermissionError) {
        this.ignoreFileNotFoundOrPermissionError = ignoreFileNotFoundOrPermissionError;
    }

    public boolean isSendNoop() {
        return sendNoop;
    }

    /**
     * Whether to send a noop command to check that the connection is still valid, as a pre-write check before uploading
     * files (producer) and before each poll (consumer), and for ftp and ftps also before renaming or deleting a file on
     * the server, such as when the consumer moves or deletes a processed file. &lt;p/&gt; This is enabled by default,
     * which allows to silently re-connect if the connection was lost. However if this causes problems, you can turn
     * this option off, and the consumer then only checks whether the client still regards itself as connected, before
     * each poll and before each rename or delete. For ftp and ftps the client does not notice a connection that the
     * server has closed, so it is found only when the next operation fails. After a failure caused by an I/O error, the
     * consumer sends a noop before the next poll, and connects again if the noop fails. If the server closes idle
     * connections and the delay between polls is longer than its idle timeout, every other poll then fails, so keep
     * this option on for such a consumer. Likewise, when the server closes the idle connection while a long-running
     * route processes a file, the rename or delete of that file fails, so the file stays and is polled again, unless an
     * idempotent repository prevents that. For sftp and mina-sftp the client notices a closed connection, but not one
     * that dropped silently. For sftp the noop is a keep-alive message that does not wait for a reply, so it does not
     * find such a connection either. For mina-sftp such a connection is then found by the next poll, which fails before
     * the consumer connects again. Set serverAliveInterval to let the client close such a connection itself.
     */
    public void setSendNoop(boolean sendNoop) {
        this.sendNoop = sendNoop;
    }

    /**
     * Normalizes the given path according to the configured path separator.
     *
     * @param  path the given path
     * @return      the normalized path
     */
    public String normalizePath(String path) {
        if (ObjectHelper.isEmpty(path) || separator == PathSeparator.Auto) {
            return path;
        }

        if (separator == PathSeparator.UNIX) {
            // unix style
            return path.replace('\\', '/');
        } else {
            // windows style
            return path.replace('/', '\\');
        }
    }
}
