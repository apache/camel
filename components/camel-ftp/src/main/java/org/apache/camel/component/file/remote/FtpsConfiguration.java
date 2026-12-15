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

import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * FTP Secure (FTP over SSL/TLS) configuration
 */
@UriParams
public class FtpsConfiguration extends FtpConfiguration {

    @UriParam(defaultValue = "TLSv1.3", label = "security",
              description = "The protocol of the SSLContext that Camel creates for the FTPS client, such as TLSv1.3 or"
                            + " TLSv1.2. Not used when sslContextParameters is set.")
    private String securityProtocol = "TLSv1.3";
    @UriParam(label = "security",
              description = "Whether to use implicit FTPS, where the connection starts with TLS, instead of explicit FTPS,"
                            + " where the client switches to TLS with the AUTH command. Implicit FTPS servers usually"
                            + " listen on port 990, and Camel connects to port 21 unless the endpoint sets the port.")
    private boolean implicit;
    @UriParam(label = "security",
              description = "Whether to turn off the defaults for the data channel protection. By default, Camel sends PBSZ"
                            + " 0 and PROT P after login when execPbsz and execProt are not set. With this option enabled,"
                            + " Camel sends PBSZ and PROT only for the options execPbsz and execProt that are set.")
    private boolean disableSecureDataChannelDefaults;
    @UriParam(label = "security",
              description = "The data channel protection level that Camel sends with the PROT command after login: C"
                            + " (Clear), S (Safe), E (Confidential) or P (Private). When not set, Camel sends P, unless"
                            + " disableSecureDataChannelDefaults is enabled.")
    private String execProt;
    @UriParam(label = "security",
              description = "The protection buffer size that Camel sends with the PBSZ command after login, from 0 to"
                            + " 4294967295. When not set, Camel sends 0, unless disableSecureDataChannelDefaults is"
                            + " enabled.")
    private Long execPbsz;
    @UriParam(label = "security", defaultValue = "true", security = "insecure:ssl", insecureValue = "false",
              description = "Whether to check that the certificate of the server matches the host Camel connects "
                            + "to, with the same rules as an HTTPS client. When disabled, any certificate accepted by "
                            + "the trust manager is accepted, whatever host it was issued for. This option does not "
                            + "apply to a custom ftpClient.")
    private boolean hostnameVerification = true;

    public FtpsConfiguration() {
        setProtocol("ftps");
    }

    public FtpsConfiguration(URI uri) {
        super(uri);
    }

    /**
     * Returns the underlying security protocol.
     */
    public String getSecurityProtocol() {
        return securityProtocol;
    }

    /**
     * The protocol of the SSLContext that Camel creates for the FTPS client, such as TLSv1.3 or TLSv1.2. Not used when
     * sslContextParameters is set.
     */
    public void setSecurityProtocol(String securityProtocol) {
        this.securityProtocol = securityProtocol;
    }

    /**
     * Returns the security mode(Implicit/Explicit). true - Implicit Mode / False - Explicit Mode
     */
    public boolean isImplicit() {
        return implicit;
    }

    /**
     * Whether to use implicit FTPS, where the connection starts with TLS, instead of explicit FTPS, where the client
     * switches to TLS with the AUTH command. Implicit FTPS servers usually listen on port 990, and Camel connects to
     * port 21 unless the endpoint sets the port.
     */
    public void setImplicit(boolean implicit) {
        this.implicit = implicit;
    }

    public boolean isDisableSecureDataChannelDefaults() {
        return disableSecureDataChannelDefaults;
    }

    /**
     * Whether to turn off the defaults for the data channel protection. By default, Camel sends PBSZ 0 and PROT P after
     * login when execPbsz and execProt are not set. With this option enabled, Camel sends PBSZ and PROT only for the
     * options execPbsz and execProt that are set.
     */
    public void setDisableSecureDataChannelDefaults(boolean disableSecureDataChannelDefaults) {
        this.disableSecureDataChannelDefaults = disableSecureDataChannelDefaults;
    }

    public String getExecProt() {
        return execProt;
    }

    /**
     * The data channel protection level that Camel sends with the PROT command after login: C (Clear), S (Safe), E
     * (Confidential) or P (Private). When not set, Camel sends P, unless disableSecureDataChannelDefaults is enabled.
     */
    public void setExecProt(String execProt) {
        this.execProt = execProt;
    }

    public Long getExecPbsz() {
        return execPbsz;
    }

    /**
     * The protection buffer size that Camel sends with the PBSZ command after login, from 0 to 4294967295. When not
     * set, Camel sends 0, unless disableSecureDataChannelDefaults is enabled.
     */
    public void setExecPbsz(Long execPbsz) {
        this.execPbsz = execPbsz;
    }

    public boolean isHostnameVerification() {
        return hostnameVerification;
    }

    /**
     * Whether to check that the certificate of the server matches the host Camel connects to, with the same rules as an
     * HTTPS client. When disabled, any certificate accepted by the trust manager is accepted, whatever host it was
     * issued for. This option does not apply to a custom ftpClient.
     */
    public void setHostnameVerification(boolean hostnameVerification) {
        this.hostnameVerification = hostnameVerification;
    }
}
