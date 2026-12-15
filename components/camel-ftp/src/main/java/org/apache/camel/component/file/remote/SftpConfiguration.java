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

import org.apache.camel.LoggingLevel;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * Secure FTP configuration using JSch.
 */
@UriParams
public class SftpConfiguration extends BaseSftpConfiguration {

    // comma separated list of ciphers.
    // null means default jsch list will be used
    @UriParam(label = "security",
              description = "A comma-separated list of the ciphers that JSch proposes to the server, in order of preference,"
                            + " such as aes128-gcm@openssh.com,aes256-ctr. The names are those of JSch. If not set, the"
                            + " default list of JSch is used.")
    private String ciphers;
    @UriParam(label = "common", defaultValue = "WARN", enums = "TRACE,DEBUG,INFO,WARN,ERROR,OFF",
              description = "The logging level for the log messages of JSch for the connections of this endpoint. WARN by"
                            + " default, as JSch logs a lot at INFO level.")
    private LoggingLevel jschLoggingLevel = LoggingLevel.WARN;
    @UriParam(label = "advanced", defaultValue = "true",
              description = "Whether to check if a directory exists by listing it (ls) instead of changing into it (cd),"
                            + " before Camel creates it. A listing does not change the current directory, while with cd"
                            + " Camel has to change back afterwards. Disable it for servers where listing the directory"
                            + " does not work for this check, as reported on some Windows servers.")
    private boolean existDirCheckUsingLs = true;
    @UriParam(label = "security",
              description = "A comma-separated list of the key exchange algorithms that JSch proposes to the server, in order"
                            + " of preference, such as curve25519-sha256,ecdh-sha2-nistp256. The names are those of JSch."
                            + " If not set, the default list of JSch is used.")
    private String keyExchangeProtocols;
    @UriParam(label = "security",
              description = "A comma-separated list of the algorithms for the host key of the server that JSch accepts, in"
                            + " order of preference, such as ssh-ed25519,ecdsa-sha2-nistp256,rsa-sha2-512. If not set,"
                            + " the default list of JSch is used.")
    private String serverHostKeys;
    @UriParam(label = "advanced", defaultValue = "DEBUG", enums = "TRACE,DEBUG,INFO,WARN,ERROR,OFF",
              description = "The logging level for the messages to show to the user that JSch receives during the"
                            + " connection, such as the login banner of the server. Raise it when troubleshooting to see"
                            + " these messages in the log.")
    private LoggingLevel serverMessageLoggingLevel = LoggingLevel.DEBUG;
    @UriParam(label = "security",
              description = "Set a comma separated list of CA signature algorithms accepted for host certificate verification."
                            + " If not specified the default list from JSch will be used (matches OpenSSH 8.2+ defaults).")
    private String caSignatureAlgorithms;

    public SftpConfiguration() {
        setProtocol("sftp");
    }

    public SftpConfiguration(URI uri) {
        super(uri);
    }

    @Deprecated
    public String getPrivateKeyFilePassphrase() {
        return getPrivateKeyPassphrase();
    }

    @Deprecated
    public void setPrivateKeyFilePassphrase(String privateKeyFilePassphrase) {
        setPrivateKeyPassphrase(privateKeyFilePassphrase);
    }

    /**
     * A comma-separated list of the ciphers that JSch proposes to the server, in order of preference, such as
     * aes128-gcm@openssh.com,aes256-ctr. The names are those of JSch. If not set, the default list of JSch is used.
     */
    public void setCiphers(String ciphers) {
        this.ciphers = ciphers;
    }

    public String getCiphers() {
        return ciphers;
    }

    public LoggingLevel getJschLoggingLevel() {
        return jschLoggingLevel;
    }

    /**
     * The logging level for the log messages of JSch for the connections of this endpoint. WARN by default, as JSch
     * logs a lot at INFO level.
     */
    public void setJschLoggingLevel(LoggingLevel jschLoggingLevel) {
        this.jschLoggingLevel = jschLoggingLevel;
    }

    public boolean isExistDirCheckUsingLs() {
        return existDirCheckUsingLs;
    }

    /**
     * Whether to check if a directory exists by listing it (ls) instead of changing into it (cd), before Camel creates
     * it. A listing does not change the current directory, while with cd Camel has to change back afterwards. Disable
     * it for servers where listing the directory does not work for this check, as reported on some Windows servers.
     */
    public void setExistDirCheckUsingLs(boolean existDirCheckUsingLs) {
        this.existDirCheckUsingLs = existDirCheckUsingLs;
    }

    public String getKeyExchangeProtocols() {
        return keyExchangeProtocols;
    }

    /**
     * A comma-separated list of the key exchange algorithms that JSch proposes to the server, in order of preference,
     * such as curve25519-sha256,ecdh-sha2-nistp256. The names are those of JSch. If not set, the default list of JSch
     * is used.
     */
    public void setKeyExchangeProtocols(String keyExchangeProtocols) {
        this.keyExchangeProtocols = keyExchangeProtocols;
    }

    public String getServerHostKeys() {
        return serverHostKeys;
    }

    /**
     * A comma-separated list of the algorithms for the host key of the server that JSch accepts, in order of
     * preference, such as ssh-ed25519,ecdsa-sha2-nistp256,rsa-sha2-512. If not set, the default list of JSch is used.
     */
    public void setServerHostKeys(String serverHostKeys) {
        this.serverHostKeys = serverHostKeys;
    }

    public LoggingLevel getServerMessageLoggingLevel() {
        return serverMessageLoggingLevel;
    }

    /**
     * The logging level for the messages to show to the user that JSch receives during the connection, such as the
     * login banner of the server. Raise it when troubleshooting to see these messages in the log.
     */
    public void setServerMessageLoggingLevel(LoggingLevel serverMessageLoggingLevel) {
        this.serverMessageLoggingLevel = serverMessageLoggingLevel;
    }

    public String getCaSignatureAlgorithms() {
        return caSignatureAlgorithms;
    }

    /**
     * Set a comma separated list of CA signature algorithms accepted for host certificate verification. If not
     * specified the default list from JSch will be used (matches OpenSSH 8.2+ defaults).
     */
    public void setCaSignatureAlgorithms(String caSignatureAlgorithms) {
        this.caSignatureAlgorithms = caSignatureAlgorithms;
    }
}
