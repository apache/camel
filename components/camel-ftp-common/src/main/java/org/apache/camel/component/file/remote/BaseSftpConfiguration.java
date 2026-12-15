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
import java.security.KeyPair;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * Base SFTP configuration shared between JSch and MINA SSHD implementations.
 */
@UriParams
public abstract class BaseSftpConfiguration extends RemoteFileConfiguration {

    public static final int DEFAULT_SFTP_PORT = 22;

    @UriParam(label = "security",
              description = "Sets the known_hosts file, so that the SFTP endpoint can do host key verification. When"
                            + " several of knownHostsFile, knownHostsUri and knownHosts are set, only one is used: the sftp"
                            + " component uses knownHostsFile, otherwise knownHosts, otherwise knownHostsUri; the mina-sftp"
                            + " component uses knownHosts, otherwise knownHostsUri, otherwise knownHostsFile.")
    private String knownHostsFile;
    @UriParam(label = "security", defaultValue = "true",
              description = "If knownHostsFile has not been explicitly configured, then use the host file from"
                            + " System.getProperty(user.home)/.ssh/known_hosts")
    private boolean useUserKnownHostsFile = true;
    @UriParam(label = "security", defaultValue = "false",
              description = "If knownHostsFile does not exist, then attempt to auto-create the path and file (beware"
                            + " that the file will be created by the current user of the running Java process, which may"
                            + " not have file permission).")
    private boolean autoCreateKnownHostsFile;
    @UriParam(label = "security",
              description = "Sets the known_hosts file (loaded from classpath by default), so that the SFTP endpoint can do"
                            + " host key verification. See knownHostsFile for when several known hosts options are set.")
    @Metadata(supportFileReference = true)
    private String knownHostsUri;
    @UriParam(label = "security", security = "secret",
              description = "Sets the known_hosts from the byte array, so that the SFTP endpoint can do host key"
                            + " verification. See knownHostsFile for when several known hosts options are set.")
    private byte[] knownHosts;
    @UriParam(defaultValue = "no", enums = "no,yes", label = "security", security = "insecure:ssl",
              description = "Sets whether to use strict host key checking. "
                            + "Setting this to 'no' (the default) disables host key verification and makes SFTP connections "
                            + "vulnerable to man-in-the-middle attacks. Use 'yes' in production environments.")
    private String strictHostKeyChecking = "no";
    @UriParam(label = "security", security = "secret",
              description = "The private key file, for public key authentication.")
    private String privateKeyFile;
    @UriParam(label = "security", security = "secret",
              description = "The private key (loaded from classpath by default), for public key authentication.")
    @Metadata(supportFileReference = true)
    private String privateKeyUri;
    @UriParam(label = "security", security = "secret",
              description = "The private key as a byte array, for public key authentication.")
    private byte[] privateKey;
    @UriParam(label = "security", security = "secret",
              description = "The passphrase of the private key of privateKeyFile, privateKeyUri or privateKey, when"
                            + " the private key is encrypted.")
    private String privateKeyPassphrase;
    @UriParam(label = "security", security = "secret",
              description = "Set the OpenSSH certificate file path for certificate-based authentication.")
    private String certFile;
    @UriParam(label = "security", security = "secret",
              description = "Set the OpenSSH certificate (loaded from classpath by default) for certificate-based authentication.")
    @Metadata(supportFileReference = true)
    private String certUri;
    @UriParam(label = "security", security = "secret",
              description = "Set the OpenSSH certificate as a byte array for certificate-based authentication.")
    private byte[] certBytes;
    @UriParam(label = "security", security = "secret",
              description = "A key pair of the public and private key, for public key authentication.")
    private KeyPair keyPair;
    @UriParam(label = "advanced",
              description = "The interval in milliseconds for sending keep-alive messages to the server. 0 (the"
                            + " default) turns it off; for sftp, soTimeout then applies instead. For sftp, JSch sends a"
                            + " keep-alive message when the server sent nothing during this interval. For mina-sftp, a"
                            + " keep-alive message is sent at each interval.")
    private int serverAliveInterval;
    @UriParam(defaultValue = "1", label = "advanced",
              description = "The number of keep-alive messages that may be sent without receiving anything back from"
                            + " the server. When this number is reached, the connection is closed. For mina-sftp, it only"
                            + " applies when serverAliveInterval is greater than 0, and 0 means no limit.")
    private int serverAliveCountMax = 1;
    @UriParam(label = "producer,advanced",
              description = "The permissions to set on each file that the producer uploads, as an octal number, for"
                            + " example 640.")
    private String chmod;
    @UriParam(label = "producer,advanced",
              description = "The permissions to set on each directory that Camel creates on the server, as an octal"
                            + " number, for example 750.")
    private String chmodDirectory;
    @UriParam(label = "advanced",
              description = "Whether to compress the data with zlib, if the server supports it. 0 (the default) turns"
                            + " compression off. For sftp, the value is the compression level, from 1 (fastest) to 9"
                            + " (best compression), and another value fails when the endpoint is created. The mina-sftp"
                            + " component ignores the level: any value greater than 0"
                            + " enables compression.")
    private int compression;
    @UriParam(label = "security",
              description = "The authentication methods to try, as a comma-separated list in order of preference, for"
                            + " example publickey,password. When not set, the default list of the SSH library is used.")
    private String preferredAuthentications;
    @UriParam(label = "security",
              description = "The public key algorithms that are accepted for public key authentication, as a"
                            + " comma-separated list. When not set, the default list of the SSH library is used.")
    private String publicKeyAcceptedAlgorithms;
    @UriParam(label = "advanced",
              description = "The character encoding of the file names on the server, such as UTF-8 (the default).")
    private String filenameEncoding;
    @UriParam(label = "advanced",
              description = "The address (host name or IP address) of the local network interface that the"
                            + " connection binds to. The mina-sftp component also accepts a local port, as host:port.")
    private String bindAddress;
    @UriParam(label = "advanced",
              description = "For sftp, the number of requests that JSch may have outstanding at any one time during"
                            + " a file transfer (the JSch default is 16). Increasing this value may slightly improve the"
                            + " transfer speed, but uses more memory. The mina-sftp component turns it into a buffer size"
                            + " of this number times 32 KB.")
    private Integer bulkRequests;

    protected BaseSftpConfiguration() {
    }

    protected BaseSftpConfiguration(URI uri) {
        super(uri);
    }

    @Override
    protected void setDefaultPort() {
        setPort(DEFAULT_SFTP_PORT);
    }

    public String getKnownHostsFile() {
        return knownHostsFile;
    }

    /**
     * Sets the known_hosts file, so that the SFTP endpoint can do host key verification. When several of
     * knownHostsFile, knownHostsUri and knownHosts are set, only one is used: the sftp component uses knownHostsFile,
     * otherwise knownHosts, otherwise knownHostsUri; the mina-sftp component uses knownHosts, otherwise knownHostsUri,
     * otherwise knownHostsFile.
     */
    public void setKnownHostsFile(String knownHostsFile) {
        this.knownHostsFile = knownHostsFile;
    }

    public String getKnownHostsUri() {
        return knownHostsUri;
    }

    /**
     * Sets the known_hosts file (loaded from classpath by default), so that the SFTP endpoint can do host key
     * verification. See knownHostsFile for when several known hosts options are set.
     */
    public void setKnownHostsUri(String knownHostsUri) {
        this.knownHostsUri = knownHostsUri;
    }

    public boolean isUseUserKnownHostsFile() {
        return useUserKnownHostsFile;
    }

    /**
     * If knownHostsFile has not been explicitly configured, then use the host file from
     * System.getProperty(user.home)/.ssh/known_hosts
     */
    public void setUseUserKnownHostsFile(boolean useUserKnownHostsFile) {
        this.useUserKnownHostsFile = useUserKnownHostsFile;
    }

    public boolean isAutoCreateKnownHostsFile() {
        return autoCreateKnownHostsFile;
    }

    /**
     * If knownHostsFile does not exist, then attempt to auto-create the path and file (beware that the file will be
     * created by the current user of the running Java process, which may not have file permission).
     */
    public void setAutoCreateKnownHostsFile(boolean autoCreateKnownHostsFile) {
        this.autoCreateKnownHostsFile = autoCreateKnownHostsFile;
    }

    public byte[] getKnownHosts() {
        return knownHosts;
    }

    /**
     * Sets the known_hosts from the byte array, so that the SFTP endpoint can do host key verification. See
     * knownHostsFile for when several known hosts options are set.
     */
    public void setKnownHosts(byte[] knownHosts) {
        this.knownHosts = knownHosts;
    }

    public String getStrictHostKeyChecking() {
        return strictHostKeyChecking;
    }

    /**
     * Sets whether to use strict host key checking. Setting this to 'no' (the default) disables host key verification
     * and makes SFTP connections vulnerable to man-in-the-middle attacks. Use 'yes' in production environments.
     */
    public void setStrictHostKeyChecking(String strictHostKeyChecking) {
        this.strictHostKeyChecking = strictHostKeyChecking;
    }

    public String getPrivateKeyFile() {
        return privateKeyFile;
    }

    /**
     * The private key file, for public key authentication.
     */
    public void setPrivateKeyFile(String privateKeyFile) {
        this.privateKeyFile = privateKeyFile;
    }

    public String getPrivateKeyUri() {
        return privateKeyUri;
    }

    /**
     * The private key (loaded from classpath by default), for public key authentication.
     */
    public void setPrivateKeyUri(String privateKeyUri) {
        this.privateKeyUri = privateKeyUri;
    }

    public byte[] getPrivateKey() {
        return privateKey;
    }

    /**
     * The private key as a byte array, for public key authentication.
     */
    public void setPrivateKey(byte[] privateKey) {
        this.privateKey = privateKey;
    }

    public String getPrivateKeyPassphrase() {
        return privateKeyPassphrase;
    }

    /**
     * The passphrase of the private key of privateKeyFile, privateKeyUri or privateKey, when the private key is
     * encrypted.
     */
    public void setPrivateKeyPassphrase(String privateKeyFilePassphrase) {
        this.privateKeyPassphrase = privateKeyFilePassphrase;
    }

    public String getCertFile() {
        return certFile;
    }

    /**
     * Set the OpenSSH certificate file path for certificate-based authentication.
     */
    public void setCertFile(String certFile) {
        this.certFile = certFile;
    }

    public String getCertUri() {
        return certUri;
    }

    /**
     * Set the OpenSSH certificate (loaded from classpath by default) for certificate-based authentication.
     */
    public void setCertUri(String certUri) {
        this.certUri = certUri;
    }

    public byte[] getCertBytes() {
        return certBytes;
    }

    /**
     * Set the OpenSSH certificate as a byte array for certificate-based authentication.
     */
    public void setCertBytes(byte[] certBytes) {
        this.certBytes = certBytes;
    }

    public KeyPair getKeyPair() {
        return keyPair;
    }

    /**
     * A key pair of the public and private key, for public key authentication.
     */
    public void setKeyPair(KeyPair keyPair) {
        this.keyPair = keyPair;
    }

    public int getServerAliveInterval() {
        return serverAliveInterval;
    }

    /**
     * The interval in milliseconds for sending keep-alive messages to the server. 0 (the default) turns it off; for
     * sftp, soTimeout then applies instead. For sftp, JSch sends a keep-alive message when the server sent nothing
     * during this interval. For mina-sftp, a keep-alive message is sent at each interval.
     */
    public void setServerAliveInterval(int serverAliveInterval) {
        this.serverAliveInterval = serverAliveInterval;
    }

    public int getServerAliveCountMax() {
        return serverAliveCountMax;
    }

    /**
     * The number of keep-alive messages that may be sent without receiving anything back from the server. When this
     * number is reached, the connection is closed. For mina-sftp, it only applies when serverAliveInterval is greater
     * than 0, and 0 means no limit.
     */
    public void setServerAliveCountMax(int serverAliveCountMax) {
        this.serverAliveCountMax = serverAliveCountMax;
    }

    public String getChmod() {
        return chmod;
    }

    /**
     * The permissions to set on each file that the producer uploads, as an octal number, for example 640.
     */
    public void setChmod(String chmod) {
        this.chmod = chmod;
    }

    public String getChmodDirectory() {
        return chmodDirectory;
    }

    /**
     * The permissions to set on each directory that Camel creates on the server, as an octal number, for example 750.
     */
    public void setChmodDirectory(String chmodDirectory) {
        this.chmodDirectory = chmodDirectory;
    }

    public int getCompression() {
        return compression;
    }

    /**
     * Whether to compress the data with zlib, if the server supports it. 0 (the default) turns compression off. For
     * sftp, the value is the compression level, from 1 (fastest) to 9 (best compression), and another value fails when
     * the endpoint is created. The mina-sftp component ignores the level: any value greater than 0 enables compression.
     */
    public void setCompression(int compression) {
        this.compression = compression;
    }

    public String getPreferredAuthentications() {
        return preferredAuthentications;
    }

    /**
     * The authentication methods to try, as a comma-separated list in order of preference, for example
     * publickey,password. When not set, the default list of the SSH library is used.
     */
    public void setPreferredAuthentications(String pAuthentications) {
        this.preferredAuthentications = pAuthentications;
    }

    public String getPublicKeyAcceptedAlgorithms() {
        return publicKeyAcceptedAlgorithms;
    }

    /**
     * The public key algorithms that are accepted for public key authentication, as a comma-separated list. When not
     * set, the default list of the SSH library is used.
     */
    public void setPublicKeyAcceptedAlgorithms(String publicKeyAcceptedAlgorithms) {
        this.publicKeyAcceptedAlgorithms = publicKeyAcceptedAlgorithms;
    }

    public String getFilenameEncoding() {
        return filenameEncoding;
    }

    /**
     * The character encoding of the file names on the server, such as UTF-8 (the default).
     */
    public void setFilenameEncoding(String filenameEncoding) {
        this.filenameEncoding = filenameEncoding;
    }

    public String getBindAddress() {
        return bindAddress;
    }

    /**
     * The address (host name or IP address) of the local network interface that the connection binds to. The mina-sftp
     * component also accepts a local port, as host:port.
     */
    public void setBindAddress(String bindAddress) {
        this.bindAddress = bindAddress;
    }

    public Integer getBulkRequests() {
        return bulkRequests;
    }

    /**
     * For sftp, the number of requests that JSch may have outstanding at any one time during a file transfer (the JSch
     * default is 16). Increasing this value may slightly improve the transfer speed, but uses more memory. The
     * mina-sftp component turns it into a buffer size of this number times 32 KB.
     */
    public void setBulkRequests(Integer bulkRequests) {
        this.bulkRequests = bulkRequests;
    }
}
