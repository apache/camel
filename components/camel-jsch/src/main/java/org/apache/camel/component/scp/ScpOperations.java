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
package org.apache.camel.component.scp;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.UIKeyboardInteractive;
import com.jcraft.jsch.UserInfo;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.WrappedFile;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.component.file.GenericFileEndpoint;
import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.apache.camel.component.file.remote.RemoteFile;
import org.apache.camel.component.file.remote.RemoteFileConfiguration;
import org.apache.camel.component.file.remote.RemoteFileOperations;
import org.apache.camel.support.PayloadHelper;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.HomeHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * SCP remote file operations
 */
public class ScpOperations implements RemoteFileOperations<ScpFile> {
    private static final Logger LOG = LoggerFactory.getLogger(ScpOperations.class);
    private static final byte[] EMPTY = {};

    private ScpEndpoint endpoint;
    private Session session;
    private ChannelExec channel;
    private String userKnownHostFile;

    @Override
    public GenericFile<ScpFile> newGenericFile() {
        return new RemoteFile<>();
    }

    @Override
    public void setEndpoint(GenericFileEndpoint<ScpFile> endpoint) {
        this.endpoint = (ScpEndpoint) endpoint;
    }

    @Override
    public boolean deleteFile(String name) throws GenericFileOperationFailedException {
        throw new GenericFileOperationFailedException("Operation 'delete' not supported by the scp: protocol");
    }

    @Override
    public boolean existsFile(String name) throws GenericFileOperationFailedException {
        // maybe... cannot determine using the scp: protocol
        return false;
    }

    @Override
    public boolean renameFile(String from, String to) throws GenericFileOperationFailedException {
        throw new GenericFileOperationFailedException("Operation 'rename' not supported by the scp: protocol");
    }

    @Override
    public boolean buildDirectory(String directory, boolean absolute) throws GenericFileOperationFailedException {
        // done by the server
        return true;
    }

    @Override
    public boolean retrieveFile(String name, Exchange exchange, long isze) throws GenericFileOperationFailedException {
        return false;
    }

    @Override
    public void releaseRetrievedFileResources(Exchange exchange) throws GenericFileOperationFailedException {
        // noop
    }

    @Override
    public boolean storeFile(String name, Exchange exchange, long size) throws GenericFileOperationFailedException {
        ObjectHelper.notNull(session, "session");
        // before the channel is opened, so nothing is sent for a name that is refused
        checkFileName(name);
        ScpConfiguration cfg = endpoint.getConfiguration();

        String file = getRemoteFile(name, cfg);

        InputStream is = null;
        long length = -1;
        if (exchange.getIn().getBody() == null) {
            // Do an explicit test for a null body and decide what to do
            if (endpoint.isAllowNullBody()) {
                LOG.trace("Writing empty file.");
                is = new ByteArrayInputStream(EMPTY);
                length = 0;
            } else {
                throw new GenericFileOperationFailedException("Cannot write null body to file: " + name);
            }
        }

        try {
            if (is == null) {
                // the scp protocol sends the size of the file before its content, so the length must be known before
                // anything is sent: it is known without reading the body for a file, a byte array or a stream cache,
                // otherwise the stream is copied with stream caching (spooled to disk when spooling is enabled)
                length = PayloadHelper.getLength(contentAsIs(exchange.getIn().getBody()));
                is = exchange.getIn().getMandatoryBody(InputStream.class);
                if (length < 0) {
                    length = PayloadHelper.getLength(is);
                }
                if (length < 0) {
                    LOG.debug("The length of the body is not known. It needs to be determined by copying the data");
                    is = PayloadHelper.cacheStream(exchange, is);
                    length = PayloadHelper.getLength(is);
                }
            }
            executeScpTransfer(file, is, length, cfg);
        } catch (InvalidPayloadException | IOException e) {
            throw new GenericFileOperationFailedException("Cannot store file: " + name, e);
        } finally {
            // must close stream after usage
            IOHelper.close(is);
        }
        return true;
    }

    @Override
    public boolean storeFileDirectly(String name, String payload) throws GenericFileOperationFailedException {
        checkFileName(name);
        ObjectHelper.notNull(session, "session");
        ScpConfiguration cfg = endpoint.getConfiguration();

        String file = getRemoteFile(name, cfg);

        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        ByteArrayInputStream bis = new ByteArrayInputStream(bytes);
        try {
            executeScpTransfer(file, bis, bytes.length, cfg);
        } finally {
            IOHelper.close(bis);
        }
        return true;
    }

    /**
     * The body whose length is the length of its input stream: a file read by a file consumer is sent as it is, unless
     * it is read with a charset or from an offset, and the local work copy of a remote file is sent as it is. The
     * length of any other wrapped file (such as the size listed for a remote file, which an ASCII transfer changes) is
     * not that of the bytes sent, so null is returned for it.
     */
    private static Object contentAsIs(Object body) {
        if (body instanceof GenericFile<?> gf) {
            if (gf.getFile() instanceof File file) {
                Long offset = gf.getLastOffsetValue();
                return gf.getCharset() == null && (offset == null || offset == 0) ? file : null;
            }
            return loadedBody(gf) instanceof File file ? file : null;
        }
        return body instanceof WrappedFile ? null : body;
    }

    /**
     * The body of a remote file that the consumer has already loaded, without loading it: GenericFile.getBody() can
     * load it (an SmbFile opens the remote file), and the stream it would return here would not be used.
     */
    private static <T> Object loadedBody(GenericFile<T> file) {
        return file.getBinding().getBody(file);
    }

    /**
     * Opens an exec channel, sets the scp command, writes the stream, and disconnects. Both {@link #storeFile} and
     * {@link #storeFileDirectly} delegate here so the two paths stay in sync.
     */
    private void executeScpTransfer(String file, InputStream data, long length, ScpConfiguration cfg)
            throws GenericFileOperationFailedException {
        int timeout = cfg.getConnectTimeout();
        if (LOG.isTraceEnabled()) {
            LOG.trace("Opening channel to {} with {} timeout...", cfg.remoteServerInformation(),
                    timeout > 0 ? (Integer.toString(timeout) + " ms") : "no");
        }
        try {
            channel = (ChannelExec) session.openChannel("exec");
            channel.setCommand(getScpCommand(cfg, file));
            try {
                connectAndWrite(channel, file, data, length, cfg, timeout);
            } catch (IOException e) {
                throw new GenericFileOperationFailedException("Failed to write file " + file, e);
            }
        } catch (JSchException e) {
            throw new GenericFileOperationFailedException("Failed to write file " + file, e);
        } finally {
            if (channel != null) {
                LOG.trace("Disconnecting 'exec' scp channel");
                channel.disconnect();
                channel = null;
                if (LOG.isTraceEnabled()) {
                    LOG.trace("Channel disconnected from {}", cfg.remoteServerInformation());
                }
            }
        }
    }

    @Override
    public String getCurrentDirectory() throws GenericFileOperationFailedException {
        return endpoint.getConfiguration().getDirectory();
    }

    @Override
    public void changeCurrentDirectory(String path) throws GenericFileOperationFailedException {
        throw new GenericFileOperationFailedException("Operation 'cd " + path + "' not supported by the scp: protocol");
    }

    @Override
    public void changeToParentDirectory() throws GenericFileOperationFailedException {
        throw new GenericFileOperationFailedException("Operation 'cd ..' not supported by the scp: protocol");
    }

    @Override
    public ScpFile[] listFiles() throws GenericFileOperationFailedException {
        throw new GenericFileOperationFailedException("Operation 'ls' not supported by the scp: protocol");
    }

    @Override
    public ScpFile[] listFiles(String path) throws GenericFileOperationFailedException {
        throw new GenericFileOperationFailedException("Operation 'ls " + path + "' not supported by the scp: protocol");
    }

    @Override
    public boolean connect(RemoteFileConfiguration configuration, Exchange exchange)
            throws GenericFileOperationFailedException {
        if (!isConnected()) {
            session = createSession(configuration instanceof ScpConfiguration ? (ScpConfiguration) configuration : null);
            // TODO: deal with reconnection attempts
            if (!isConnected()) {
                session = null;
                throw new GenericFileOperationFailedException(
                        "Failed to connect to " + configuration.remoteServerInformation());
            }
        }
        return true;
    }

    @Override
    public boolean isConnected() throws GenericFileOperationFailedException {
        return session != null && session.isConnected();
    }

    @Override
    public void disconnect() throws GenericFileOperationFailedException {
        try {
            if (isConnected()) {
                session.disconnect();
            }
        } finally {
            session = null;
        }
    }

    @Override
    public void forceDisconnect() throws GenericFileOperationFailedException {
        try {
            session.disconnect();
        } finally {
            session = null;
        }
    }

    @Override
    public boolean sendNoop() throws GenericFileOperationFailedException {
        // not supported by scp:
        return true;
    }

    @Override
    public boolean sendSiteCommand(String command) throws GenericFileOperationFailedException {
        return true;
    }

    /**
     * Resolves certificate bytes from the configuration's certFile, certUri, or certBytes. Returns null if no
     * certificate is configured.
     */
    private byte[] resolveCertificateBytes(ScpConfiguration config) throws JSchException {
        if (ObjectHelper.isNotEmpty(config.getCertFile())) {
            String name = config.getCertFile();
            if (!name.startsWith("classpath:")) {
                name = "file:" + name;
            }
            try (InputStream is = ResourceHelper.resolveMandatoryResourceAsInputStream(endpoint.getCamelContext(), name)) {
                return endpoint.getCamelContext().getTypeConverter().mandatoryConvertTo(byte[].class, is);
            } catch (Exception e) {
                throw new JSchException("Cannot read certificate file: " + config.getCertFile(), e);
            }
        }
        if (ObjectHelper.isNotEmpty(config.getCertUri())) {
            String name = config.getCertUri();
            if (!name.startsWith("classpath:")) {
                name = "file:" + name;
            }
            try (InputStream is = ResourceHelper.resolveMandatoryResourceAsInputStream(endpoint.getCamelContext(), name)) {
                return endpoint.getCamelContext().getTypeConverter().mandatoryConvertTo(byte[].class, is);
            } catch (Exception e) {
                throw new JSchException("Cannot read certificate resource: " + config.getCertUri(), e);
            }
        }
        if (config.getCertBytes() != null) {
            return config.getCertBytes();
        }
        return null;
    }

    /**
     * Detects the OpenSSH certificate key type from the given certificate data. OpenSSH certificate files use text
     * format: "key-type base64-data [comment]".
     *
     * @return the certificate key type (e.g., "ssh-rsa-cert-v01@openssh.com" or "ssh-rsa-cert") or null
     */
    private static String detectCertKeyType(byte[] certData) {
        if (certData == null) {
            return null;
        }
        String certLine = new String(certData, StandardCharsets.UTF_8).trim();
        int space = certLine.indexOf(' ');
        if (space > 0) {
            String keyType = certLine.substring(0, space);
            if (
            // ssh key type format for rfc until draft 03
            // https://datatracker.ietf.org/doc/html/draft-miller-ssh-cert-03.html
            keyType.endsWith("-cert-v01@openssh.com") ||
            // ssh key type format for rfc from draft 04
            // https://datatracker.ietf.org/doc/html/draft-miller-ssh-cert-04.html
                    keyType.endsWith("-cert")) {

                return keyType;
            }
        }
        return null;
    }

    private Session createSession(ScpConfiguration config) {
        ObjectHelper.notNull(config, "ScpConfiguration");
        try {
            final JSch jsch = new JSch();
            if (endpoint.getComponent() instanceof ScpComponent scp && scp.getJschLogger() != null) {
                jsch.setInstanceLogger(scp.getJschLogger());
            }
            // Resolve certificate bytes once — used for both identity loading and key type detection
            byte[] certData = resolveCertificateBytes(config);

            if (ObjectHelper.isNotEmpty(config.getPrivateKeyFile())) {
                LOG.trace("Using private keyfile: {}", config.getPrivateKeyFile());
                String pkfp = config.getPrivateKeyFilePassphrase();

                String name = config.getPrivateKeyFile();
                // load from file system by default
                if (!name.startsWith("classpath:")) {
                    name = "file:" + name;
                }
                try (InputStream is = ResourceHelper.resolveMandatoryResourceAsInputStream(endpoint.getCamelContext(), name)) {
                    byte[] data = endpoint.getCamelContext().getTypeConverter().mandatoryConvertTo(byte[].class, is);
                    jsch.addIdentity("camel-jsch", data, certData, pkfp != null ? pkfp.getBytes() : null);
                } catch (Exception e) {
                    throw new GenericFileOperationFailedException(
                            "Cannot load private keyfile: " + config.getPrivateKeyFile(), e);
                }
            } else if (ObjectHelper.isNotEmpty(config.getPrivateKeyBytes())) {
                LOG.trace("Using private key bytes");

                String pkfp = config.getPrivateKeyFilePassphrase();

                byte[] data = config.getPrivateKeyBytes();

                try {
                    jsch.addIdentity("camel-jsch", data, certData, pkfp != null ? pkfp.getBytes() : null);
                } catch (Exception e) {
                    throw new GenericFileOperationFailedException(
                            "Cannot load private key bytes", e);
                }
            }

            String knownHostsFile = config.getKnownHostsFile();
            if (knownHostsFile == null && config.isUseUserKnownHostsFile()) {
                if (userKnownHostFile == null) {
                    userKnownHostFile = HomeHelper.resolveHomeDir() + "/.ssh/known_hosts";
                    LOG.info("Known host file not configured, using user known host file: {}", userKnownHostFile);
                }
                if (new File(userKnownHostFile).exists()) {
                    knownHostsFile = userKnownHostFile;
                } else {
                    // as JSch does for a known hosts file that does not exist: no host is known
                    LOG.debug("The user known host file {} does not exist, so no host is known", userKnownHostFile);
                }
            }
            // load file as input stream which can then load from classpath etc
            if (ObjectHelper.isNotEmpty(knownHostsFile)) {
                // load from file system by default
                if (!knownHostsFile.startsWith("classpath:")) {
                    knownHostsFile = "file:" + knownHostsFile;
                }
                try {
                    InputStream is
                            = ResourceHelper.resolveMandatoryResourceAsInputStream(endpoint.getCamelContext(), knownHostsFile);
                    jsch.setKnownHosts(is);
                } catch (Exception e) {
                    throw new GenericFileOperationFailedException("Cannot load known host file: " + knownHostsFile, e);
                }
            }
            // without a known hosts file no host is known, and strictHostKeyChecking decides whether to connect
            session = jsch.getSession(config.getUsername(), config.getHost(), config.getPort());
            session.setTimeout(config.getTimeout());
            session.setUserInfo(new SessionUserInfo(config));
            if (ObjectHelper.isNotEmpty(config.getCiphers())) {
                // on the session: JSch.setConfig would change the ciphers of every JSch session in the JVM
                LOG.trace("Using ciphers: {}", config.getCiphers());
                session.setConfig("cipher.s2c", config.getCiphers());
                session.setConfig("cipher.c2s", config.getCiphers());
            }
            if (config.getPassword() != null) {
                // JSch answers a keyboard-interactive password prompt only with the password of the session:
                // a request of one question that is not echoed and contains "password:" is answered with it, without
                // calling SessionUserInfo.promptKeyboardInteractive(). Any other request goes to that method, which
                // returns null to cancel it, so the password is never sent as the answer to another question.
                session.setPassword(config.getPassword());
            }

            if (ObjectHelper.isNotEmpty(config.getStrictHostKeyChecking())) {
                LOG.trace("Using StrickHostKeyChecking: {}", config.getStrictHostKeyChecking());
                session.setConfig("StrictHostKeyChecking", config.getStrictHostKeyChecking());
            }

            if (ObjectHelper.isNotEmpty(config.getPreferredAuthentications())) {
                LOG.trace("Using preferredAuthentications: {}", config.getPreferredAuthentications());
                session.setConfig("PreferredAuthentications", config.getPreferredAuthentications());
            }

            // set the CASignatureAlgorithms
            if (ObjectHelper.isNotEmpty(config.getCaSignatureAlgorithms())) {
                LOG.trace("Using CASignatureAlgorithms: {}", config.getCaSignatureAlgorithms());
                session.setConfig("ca_signature_algorithms", config.getCaSignatureAlgorithms());
            }

            // Auto-configure PubkeyAcceptedAlgorithms for certificate authentication.
            // JSch's defaults exclude SHA-1 based algorithms (matching OpenSSH 8.2+ policy),
            // which includes ssh-rsa-cert-v01@openssh.com (or ssh-rsa-cert per newer RFC
            // drafts). If the loaded certificate uses a key type not in the accepted list,
            // JSch silently skips the certificate identity and auth fails.
            // Detect the cert type and add it if missing.
            String certKeyType = detectCertKeyType(certData);
            if (certKeyType != null) {
                String defaults = JSch.getConfig("PubkeyAcceptedAlgorithms");
                if (defaults != null && !defaults.contains(certKeyType)) {
                    session.setConfig("PubkeyAcceptedAlgorithms", certKeyType + "," + defaults);
                    LOG.debug("Added certificate key type {} to PubkeyAcceptedAlgorithms", certKeyType);
                }
            }

            int timeout = config.getConnectTimeout();

            if (LOG.isDebugEnabled()) {
                LOG.debug("Connecting to {} with {} timeout...", config.remoteServerInformation(),
                        timeout > 0 ? (timeout + " ms") : "no");
            }
            if (timeout > 0) {
                session.connect(timeout);
            } else {
                session.connect();
            }
        } catch (JSchException e) {
            session = null;
            LOG.warn("Could not create ssh session for {}", config.remoteServerInformation(), e);
        }
        return session;
    }

    /**
     * Connects the channel and writes the file. The remote scp sends a first acknowledgement as soon as it starts,
     * before it reads the first protocol line, and JSch drops what the channel receives before its input stream is
     * taken. So the streams are taken before the channel is connected, and that first acknowledgement is read before
     * the first protocol line is sent. Then each acknowledgement read is the answer to the line or data just sent, and
     * the last one is sent by the remote scp once it has written the file.
     */
    private void connectAndWrite(
            ChannelExec c, String name, InputStream data, long length, ScpConfiguration cfg, int timeout)
            throws IOException, JSchException {
        OutputStream os = c.getOutputStream();
        InputStream is = c.getInputStream();
        try {
            c.connect(timeout);
            if (LOG.isTraceEnabled()) {
                LOG.trace("Channel connected to {}", cfg.remoteServerInformation());
            }
            readAck(is);
            writeFile(name, data, length, os, is, cfg);
        } finally {
            IOHelper.close(is, os);
        }
    }

    private void writeFile(
            String filename, InputStream data, long length, OutputStream os, InputStream is, ScpConfiguration cfg)
            throws IOException {
        final int lineFeed = '\n';
        String bytes;
        int pos = filename.indexOf('/');
        if (pos >= 0) {
            // write to child directory
            String dir = filename.substring(0, pos);
            bytes = "D0775 0 " + dir;
            LOG.trace("[scp:sink] {}", bytes);
            os.write(bytes.getBytes());
            os.write(lineFeed);
            os.flush();
            readAck(is);

            writeFile(filename.substring(pos + 1), data, length, os, is, cfg);

            bytes = "E";
            LOG.trace("[scp:sink] {}", bytes);
            os.write(bytes.getBytes());
            os.write(lineFeed);
            os.flush();
            readAck(is);
        } else {
            // the header gives the size of the file, then its content follows
            bytes = "C0" + cfg.getChmod() + " " + length + " " + filename;
            LOG.trace("[scp:sink] {}", bytes);
            os.write(bytes.getBytes());
            os.write(lineFeed);
            os.flush();
            readAck(is);

            copyContent(data, length, os, endpoint.getBufferSize());
            writeAck(os);
            readAck(is);
        }
    }

    /**
     * Sends exactly the number of bytes given in the header. A body with fewer or more bytes (such as a file that
     * changed after its length was read) fails the transfer, as the remote scp would otherwise wait for the missing
     * bytes, or the file would be written without the extra ones. The remote scp keeps what it has written, so a failed
     * transfer can leave a partial file on the remote host.
     */
    private static void copyContent(InputStream data, long length, OutputStream os, int bufferSize) throws IOException {
        byte[] buffer = new byte[bufferSize];
        long remaining = length;
        while (remaining > 0) {
            int read = data.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (read == -1) {
                throw new IOException(
                        "The body has " + (length - remaining) + " bytes, but its length is " + length + " bytes");
            }
            os.write(buffer, 0, read);
            remaining -= read;
        }
        if (data.read() != -1) {
            throw new IOException("The body has more bytes than its length of " + length + " bytes");
        }
    }

    /**
     * Refuses a file name with a line feed or a NUL character. The scp protocol sends the name of each directory and of
     * the file on a line that ends with a line feed, so a line feed in the name would end the protocol line early, and
     * the remote scp would read the rest of the name as the next line. The remote scp refuses a NUL character in a
     * name, or cuts the name short there. Any other character, such as a carriage return or a tab, is sent as is. The
     * message gives the character and its index, not the name.
     */
    private static void checkFileName(String name) {
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            if (ch == '\n' || ch == '\0') {
                throw new GenericFileOperationFailedException(
                        String.format("Cannot write file: the file name has the character U+%04X at index %d, and a line feed"
                                      + " or a NUL character cannot be sent in an scp file name",
                                (int) ch, i));
            }
        }
    }

    private void writeAck(OutputStream os) throws IOException {
        os.write(0);
        os.flush();
    }

    private int readAck(InputStream is) throws IOException {
        String message;
        int answer = is.read();
        switch (answer) {
            case 0:
                break;
            default:
                message = "[scp] Return Code [" + answer + "] " + readLine(is);
                throw new IOException(message);
        }
        return answer;
    }

    private String readLine(InputStream is) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            int c;
            do {
                c = is.read();
                if (c == '\n') {
                    return bytes.toString();
                }
                bytes.write(c);
            } while (c != -1);
        } finally {
            IOHelper.close(bytes);
        }

        String message = "[scp] Unexpected end of stream";
        throw new IOException(message);
    }

    private static String getRemoteTarget(ScpConfiguration config) {
        // use current dir (".") if target directory not specified in uri
        return config.getDirectory().isEmpty() ? "." : config.getDirectory();
    }

    private static String getRemoteFile(String name, ScpConfiguration config) {
        String dir = config.getDirectory();
        dir = dir.endsWith("/") ? dir : dir + "/";
        return name.startsWith(dir) ? name.substring(dir.length()) : name;
    }

    private static boolean isRecursiveScp(String name) {
        return name.contains("/");
    }

    private static String getScpCommand(ScpConfiguration config, String name) {
        StringBuilder cmd = new StringBuilder();
        cmd.append("scp ");
        // TODO: need config for scp *-p* (preserves modification times, access times, and modes from the original file)
        // String command="scp " + (ptimestamp ? "-p " : "") + "-t " + configuration.getDirectory();
        // TODO: refactor to use generic command
        cmd.append(isRecursiveScp(name) ? "-r " : "");
        cmd.append("-t ");
        cmd.append(getRemoteTarget(config));
        return cmd.toString();
    }

    protected static final class SessionUserInfo implements UserInfo, UIKeyboardInteractive {
        private final ScpConfiguration config;

        public SessionUserInfo(ScpConfiguration config) {
            ObjectHelper.notNull(config, "config");
            this.config = config;
        }

        @Override
        public String getPassphrase() {
            LOG.warn("Private Key authentication not supported");
            return null;
        }

        @Override
        public String getPassword() {
            LOG.debug("Providing password for ssh authentication of user '{}'", config.getUsername());
            return config.getPassword();
        }

        @Override
        public boolean promptPassword(String message) {
            LOG.debug(message);
            return true;
        }

        @Override
        public boolean promptPassphrase(String message) {
            LOG.debug(message);
            return true;
        }

        @Override
        public boolean promptYesNo(String message) {
            LOG.debug(message);
            return false;
        }

        @Override
        public void showMessage(String message) {
            LOG.debug(message);
        }

        @Override
        public String[] promptKeyboardInteractive(
                String destination, String name,
                String instruction, String[] prompt, boolean[] echo) {
            LOG.debug(instruction);
            // Called for either SSH_MSG_USERAUTH_INFO_REQUEST or SSH_MSG_USERAUTH_PASSWD_CHANGEREQ
            // The most secure choice (especially for the second case) is to return null
            // A keyboard-interactive password prompt does not come here: JSch answers it with the password set on the
            // session in createSession(), so returning null only cancels the other questions (do not return the password)
            return null;
        }
    }
}
