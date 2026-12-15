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

import java.io.File;
import java.io.FileInputStream;
import java.security.KeyStore;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;

import org.apache.camel.Category;
import org.apache.camel.api.management.ManagedResource;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPClientConfig;
import org.apache.commons.net.ftp.FTPFile;
import org.apache.commons.net.ftp.FTPSClient;
import org.apache.commons.net.util.TrustManagerUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Upload files to and download files from FTP servers over TLS (FTPS).
 */
@UriEndpoint(firstVersion = "2.2.0", scheme = "ftps", extendsScheme = "file", title = "FTPS",
             syntax = "ftps:host:port/directoryName", alternativeSyntax = "ftps:username:password@host:port/directoryName",
             category = { Category.FILE }, headersClass = FtpConstants.class)
@Metadata(excludeProperties = "appendChars,readLockMarkerFile,readLockIdempotentReleaseAsync,readLockIdempotentReleaseAsyncPoolSize,"
                              + "readLockIdempotentReleaseDelay,readLockIdempotentReleaseExecutorService,"
                              + "readLockDeleteOrphanLockFiles,readLockRemoveOnCommit,readLockRemoveOnRollback,"
                              + "directoryMustExist,extendedAttributes,probeContentType,startingDirectoryMustExist,"
                              + "startingDirectoryMustHaveAccess,chmodDirectory,forceWrites,copyAndDeleteOnRenameFail,"
                              + "renameUsingCopy,synchronous")
@ManagedResource(description = "Managed FtpsEndpoint")
@BodyTypes(consumerOut = @BodyType(value = Carrier.FILE, dependsOn = "preMove",
                                   byOption = {
                                           @BodyType.When(option = "streamDownload", value = "true", carriers = Carrier.STREAM),
                                           @BodyType.When(option = "download", value = "false", carriers = Carrier.NULL) },
                                   description = "The file as read: a RemoteFile, which converts to text, bytes or a stream; a"
                                                 + " stream with streamDownload; with preMove its content, a byte array"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  byOption = @BodyType.When(option = "allowNullBody", value = "true",
                                                            carriers = {
                                                                    Carrier.NULL, Carrier.TEXT, Carrier.BYTES,
                                                                    Carrier.STREAM, Carrier.FILE }),
                                  description = "What converts to an InputStream: text, bytes, a stream or a file. A Map or"
                                                + " a List fails: marshal it first"),
           producerOut = @BodyType(Carrier.UNCHANGED))
public class FtpsEndpoint extends FtpEndpoint<FTPFile> {
    private static final Logger LOG = LoggerFactory.getLogger(FtpsEndpoint.class);

    @UriParam
    protected FtpsConfiguration configuration;
    @UriParam(label = "security",
              description = "The SSL configuration (JSSE) for the FTPS client. When set, it replaces the options"
                            + " securityProtocol, ftpClient.keyStore. and ftpClient.trustStore.")
    protected SSLContextParameters sslContextParameters;
    @UriParam(label = "security", prefix = "ftpClient.keyStore.", multiValue = true,
              description = "The key store with the client certificate: ftpClient.keyStore.file,"
                            + " ftpClient.keyStore.password, and optionally ftpClient.keyStore.keyPassword (the store"
                            + " password by default), ftpClient.keyStore.type (the default key store type of the JVM by"
                            + " default) and ftpClient.keyStore.algorithm (the default key manager algorithm of the JVM by"
                            + " default). Not used when sslContextParameters is set.")
    protected Map<String, Object> ftpClientKeyStoreParameters;
    @UriParam(label = "security", prefix = "ftpClient.trustStore.", multiValue = true,
              description = "The trust store to check the certificate of the server with: ftpClient.trustStore.file,"
                            + " ftpClient.trustStore.password, and optionally ftpClient.trustStore.type (the default key"
                            + " store type of the JVM by default) and ftpClient.trustStore.algorithm (the default trust"
                            + " manager algorithm of the JVM by default). Without it, the default trust store of the JVM"
                            + " is used. Not used when sslContextParameters is set.")
    protected Map<String, Object> ftpClientTrustStoreParameters;

    public FtpsEndpoint() {
    }

    public FtpsEndpoint(String uri, RemoteFileComponent<FTPFile> remoteFileComponent, FtpsConfiguration configuration) {
        super(uri, remoteFileComponent, configuration);
        this.configuration = configuration;
    }

    @Override
    public FtpsConfiguration getConfiguration() {
        if (configuration == null) {
            configuration = new FtpsConfiguration();
        }
        return configuration;
    }

    @Override
    public String getScheme() {
        return getFtpsConfiguration().getProtocol();
    }

    @Override
    protected FTPClient createFtpClient() throws Exception {
        FTPSClient client;

        if (sslContextParameters != null) {
            SSLContext context = sslContextParameters.createSSLContext(getCamelContext());

            client = new FTPSClient(getFtpsConfiguration().isImplicit(), context);

            // The FTPSClient tries to manage the following SSLSocket related
            // configuration options
            // on its own based on internal configuration options. FTPSClient
            // does not lend itself
            // to subclassing for the purpose of overriding this behavior
            // (private methods, fields, etc.).
            // As such, we create a socket (preconfigured by
            // SSLContextParameters) from the context
            // we gave to FTPSClient and then setup FTPSClient to reuse the
            // already configured configuration
            // from the socket for all future sockets it creates. Not sexy and a
            // little brittle, but it works.
            try (SSLSocket socket = (SSLSocket) context.getSocketFactory().createSocket()) {
                client.setEnabledCipherSuites(socket.getEnabledCipherSuites());
                client.setEnabledProtocols(socket.getEnabledProtocols());
                client.setNeedClientAuth(socket.getNeedClientAuth());
                client.setWantClientAuth(socket.getWantClientAuth());
                client.setEnabledSessionCreation(socket.getEnableSessionCreation());
            }
        } else {
            client = new FTPSClient(getFtpsConfiguration().getSecurityProtocol(), getFtpsConfiguration().isImplicit());

            if (ftpClientKeyStoreParameters != null) {
                String type = (ftpClientKeyStoreParameters.containsKey("type"))
                        ? (String) ftpClientKeyStoreParameters.get("type") : KeyStore.getDefaultType();
                String file = storeFile(ftpClientKeyStoreParameters, "ftpClient.keyStore.");
                String password = (String) ftpClientKeyStoreParameters.get("password");
                String algorithm = (ftpClientKeyStoreParameters.containsKey("algorithm"))
                        ? (String) ftpClientKeyStoreParameters.get("algorithm") : KeyManagerFactory.getDefaultAlgorithm();
                // the key is often protected with the password of the key store
                String keyPassword = (String) ftpClientKeyStoreParameters.getOrDefault("keyPassword", password);

                KeyStore keyStore = loadStore(type, file, password);

                KeyManagerFactory keyMgrFactory = KeyManagerFactory.getInstance(algorithm);
                keyMgrFactory.init(keyStore, toChars(keyPassword));
                client.setKeyManager(keyMgrFactory.getKeyManagers()[0]);
            }

            if (ftpClientTrustStoreParameters != null) {
                String type = (ftpClientTrustStoreParameters.containsKey("type"))
                        ? (String) ftpClientTrustStoreParameters.get("type") : KeyStore.getDefaultType();
                String file = storeFile(ftpClientTrustStoreParameters, "ftpClient.trustStore.");
                String password = (String) ftpClientTrustStoreParameters.get("password");
                String algorithm = (ftpClientTrustStoreParameters.containsKey("algorithm"))
                        ? (String) ftpClientTrustStoreParameters.get("algorithm") : TrustManagerFactory.getDefaultAlgorithm();

                KeyStore trustStore = loadStore(type, file, password);
                if (trustStore.size() == 0) {
                    // without the password, the certificates of a store that protects them (such as a PKCS12 file
                    // made by keytool) cannot be read, and the client would trust no server at all
                    throw new IllegalArgumentException(
                            "The trust store " + file + " has no certificates"
                                                       + (password == null
                                                               ? ": set ftpClient.trustStore.password if the store needs"
                                                                 + " a password to read them"
                                                               : ""));
                }

                TrustManagerFactory trustMgrFactory = TrustManagerFactory.getInstance(algorithm);
                trustMgrFactory.init(trustStore);

                client.setTrustManager(trustMgrFactory.getTrustManagers()[0]);
            } else {
                // without trust store options, check the server certificate against the JVM default trust store
                client.setTrustManager(TrustManagerUtils.getDefaultTrustManager(null));
            }
        }

        client.setEndpointCheckingEnabled(getFtpsConfiguration().isHostnameVerification());

        return client;
    }

    /**
     * The file option of the key store or trust store options, which the other options need.
     */
    private static String storeFile(Map<String, Object> parameters, String prefix) {
        Object file = parameters.get("file");
        if (file == null) {
            throw new IllegalArgumentException(
                    prefix + "file must be set when other " + prefix + "* options are set: " + parameters.keySet());
        }
        return file.toString();
    }

    /**
     * Loads a key store or trust store file. Without a password the store is loaded without one, as a store without a
     * password, or a JKS trust store, can be read.
     */
    private static KeyStore loadStore(String type, String file, String password) throws Exception {
        KeyStore store = KeyStore.getInstance(type);
        try (FileInputStream is = new FileInputStream(new File(file))) {
            store.load(is, toChars(password));
        }
        return store;
    }

    private static char[] toChars(String password) {
        return password != null ? password.toCharArray() : null;
    }

    @Override
    public RemoteFileOperations<FTPFile> createRemoteFileOperations() throws Exception {
        // configure ftp client
        FTPSClient client = getFtpsClient();

        if (client == null) {
            // must use a new client if not explicit configured to use a custom
            // client
            client = (FTPSClient) createFtpClient();
        }

        // use configured buffer size which is larger and therefore faster (as
        // the default is no buffer)
        if (getBufferSize() > 0) {
            client.setBufferSize(getBufferSize());
        }
        // set any endpoint configured timeouts
        if (getConfiguration().getConnectTimeout() > -1) {
            client.setConnectTimeout(getConfiguration().getConnectTimeout());
        }
        if (getConfiguration().getSoTimeout() > -1) {
            soTimeout = getConfiguration().getSoTimeout();
        }
        dataTimeout = getConfiguration().getTimeout();

        initActiveModeSettings();

        if (ftpClientParameters != null) {
            Map<String, Object> localParameters = new HashMap<>(ftpClientParameters);
            // setting soTimeout has to be done later on FTPClient (after it has
            // connected)
            Object timeout = localParameters.remove("soTimeout");
            if (timeout != null) {
                soTimeout = getCamelContext().getTypeConverter().convertTo(int.class, timeout);
            }
            // and we want to keep data timeout so we can log it later
            timeout = localParameters.remove("dataTimeout");
            if (timeout != null) {
                dataTimeout = getCamelContext().getTypeConverter().convertTo(int.class, timeout);
            }
            setProperties(client, localParameters);
        }

        if (ftpClientConfigParameters != null) {
            // client config is optional so create a new one if we have
            // parameter for it
            if (ftpClientConfig == null) {
                // an empty system type, so the client still detects it with the SYST command
                ftpClientConfig = new FTPClientConfig("");
            }
            Map<String, Object> localConfigParameters = new HashMap<>(ftpClientConfigParameters);
            setProperties(ftpClientConfig, localConfigParameters);
        }

        if (dataTimeout > 0) {
            client.setDataTimeout(Duration.ofMillis(dataTimeout));
        }

        if (LOG.isDebugEnabled()) {
            LOG.debug("Created FTPSClient[connectTimeout: {}, soTimeout: {}, dataTimeout: {}, bufferSize: {}"
                      + ", receiveDataSocketBufferSize: {}, sendDataSocketBufferSize: {}]: {}",
                    client.getConnectTimeout(), getSoTimeout(), dataTimeout, client.getBufferSize(),
                    client.getReceiveDataSocketBufferSize(), client.getSendDataSocketBufferSize(), client);
        }

        FtpsOperations operations = new FtpsOperations(client, getFtpClientConfig());
        operations.setEndpoint(this);
        return operations;
    }

    /**
     * Returns the FTPSClient. This method exists only for convenient.
     */
    public FTPSClient getFtpsClient() {
        return (FTPSClient) getFtpClient();
    }

    /**
     * Returns the FtpsConfiguration. This method exists only for convenient.
     */
    public FtpsConfiguration getFtpsConfiguration() {
        return getConfiguration();
    }

    public Map<String, Object> getFtpClientKeyStoreParameters() {
        return ftpClientKeyStoreParameters;
    }

    /**
     * The key store with the client certificate: ftpClient.keyStore.file, ftpClient.keyStore.password, and optionally
     * ftpClient.keyStore.keyPassword (the store password by default), ftpClient.keyStore.type (the default key store
     * type of the JVM by default) and ftpClient.keyStore.algorithm (the default key manager algorithm of the JVM by
     * default). Not used when sslContextParameters is set.
     */
    public void setFtpClientKeyStoreParameters(Map<String, Object> param) {
        this.ftpClientKeyStoreParameters = param;
    }

    public Map<String, Object> getFtpClientTrustStoreParameters() {
        return ftpClientTrustStoreParameters;
    }

    /**
     * The trust store to check the certificate of the server with: ftpClient.trustStore.file,
     * ftpClient.trustStore.password, and optionally ftpClient.trustStore.type (the default key store type of the JVM by
     * default) and ftpClient.trustStore.algorithm (the default trust manager algorithm of the JVM by default). Without
     * it, the default trust store of the JVM is used. Not used when sslContextParameters is set.
     */
    public void setFtpClientTrustStoreParameters(Map<String, Object> param) {
        this.ftpClientTrustStoreParameters = param;
    }

    /**
     * Gets the JSSE configuration that overrides any settings in {@link FtpsEndpoint#ftpClientKeyStoreParameters},
     * {@link #ftpClientTrustStoreParameters}, and {@link FtpsConfiguration#getSecurityProtocol()}.
     */
    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    /**
     * The SSL configuration (JSSE) for the FTPS client. When set, it replaces the options securityProtocol,
     * ftpClient.keyStore. and ftpClient.trustStore.
     */
    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

}
