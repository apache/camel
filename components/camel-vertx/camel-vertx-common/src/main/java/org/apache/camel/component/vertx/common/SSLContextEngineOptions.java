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
package org.apache.camel.component.vertx.common;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import javax.net.ssl.SNIServerName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;

import io.netty.handler.ssl.ApplicationProtocolConfig;
import io.netty.handler.ssl.ClientAuth;
import io.netty.handler.ssl.DelegatingSslContext;
import io.netty.handler.ssl.IdentityCipherSuiteFilter;
import io.netty.handler.ssl.JdkSslContext;
import io.netty.handler.ssl.SslContext;
import io.vertx.core.net.JdkSSLEngineOptions;
import io.vertx.core.spi.tls.SslContextFactory;

/**
 * JDK engine options that make Vert.x create its TLS engines from a given {@link SSLContext}, instead of building an
 * SSLContext from its key and trust options. The key and trust options of Vert.x are therefore not used.
 */
final class SSLContextEngineOptions extends JdkSSLEngineOptions {

    private final SSLContext sslContext;

    SSLContextEngineOptions(SSLContext sslContext, boolean useWorkerThread) {
        this.sslContext = sslContext;
        setUseWorkerThread(useWorkerThread);
    }

    @Override
    public JdkSSLEngineOptions copy() {
        return new SSLContextEngineOptions(sslContext, getUseWorkerThread());
    }

    @Override
    public SslContextFactory sslContextFactory() {
        return new SSLContextFactory(sslContext);
    }

    /**
     * Wraps the {@link SSLContext} in the {@link JdkSslContext} of Netty, and applies the TLS settings of Vert.x in the
     * same way as its default factory does.
     */
    private static final class SSLContextFactory implements SslContextFactory {

        private final SSLContext sslContext;
        private boolean client;
        private ClientAuth clientAuth = ClientAuth.NONE;
        private SNIServerName serverName;
        private String endpointIdentificationAlgorithm;
        private Set<String> enabledProtocols;
        private Set<String> enabledCipherSuites;
        private boolean useAlpn;
        private List<String> applicationProtocols;

        private SSLContextFactory(SSLContext sslContext) {
            this.sslContext = sslContext;
        }

        @Override
        public SslContextFactory forClient(SNIServerName serverName, String endpointIdentificationAlgorithm) {
            this.client = true;
            this.serverName = serverName;
            this.endpointIdentificationAlgorithm = endpointIdentificationAlgorithm;
            return this;
        }

        @Override
        public SslContextFactory forServer(ClientAuth clientAuth) {
            this.client = false;
            this.clientAuth = clientAuth != null ? clientAuth : ClientAuth.NONE;
            return this;
        }

        @Override
        public SslContextFactory useAlpn(boolean useAlpn) {
            this.useAlpn = useAlpn;
            return this;
        }

        @Override
        public SslContextFactory applicationProtocols(List<String> applicationProtocols) {
            this.applicationProtocols = applicationProtocols;
            return this;
        }

        @Override
        public SslContextFactory enabledProtocols(Set<String> enabledProtocols) {
            this.enabledProtocols = enabledProtocols;
            return this;
        }

        @Override
        public SslContextFactory enabledCipherSuites(Set<String> enabledCipherSuites) {
            this.enabledCipherSuites = enabledCipherSuites;
            return this;
        }

        @Override
        public SslContext create() throws SSLException {
            SSLEngine engine = sslContext.createSSLEngine();
            engine.setUseClientMode(client);
            List<String> cipherSuites = enabled("cipher suites", enabledCipherSuites, engine.getEnabledCipherSuites());
            List<String> protocols = enabled("protocols", enabledProtocols, engine.getEnabledProtocols());

            ApplicationProtocolConfig alpn = null;
            if (useAlpn && applicationProtocols != null && !applicationProtocols.isEmpty()) {
                alpn = new ApplicationProtocolConfig(
                        ApplicationProtocolConfig.Protocol.ALPN,
                        ApplicationProtocolConfig.SelectorFailureBehavior.FATAL_ALERT,
                        ApplicationProtocolConfig.SelectedListenerFailureBehavior.FATAL_ALERT,
                        applicationProtocols);
            }

            SslContext answer = new JdkSslContext(
                    sslContext, client, cipherSuites, IdentityCipherSuiteFilter.INSTANCE, alpn, clientAuth,
                    protocols.toArray(new String[0]), false);
            return client ? new ClientSslContext(answer, serverName, endpointIdentificationAlgorithm) : answer;
        }

        /**
         * The values that are enabled both in Vert.x and in the SSLContext, or those of the SSLContext when Vert.x has
         * none.
         */
        private static List<String> enabled(String name, Collection<String> vertx, String[] context) throws SSLException {
            List<String> supported = Arrays.asList(context);
            if (vertx == null || vertx.isEmpty()) {
                return supported;
            }
            List<String> answer = new ArrayList<>(vertx);
            answer.retainAll(supported);
            if (answer.isEmpty()) {
                throw new SSLException(
                        "The SSLContext of sslContextParameters enables none of the " + name + " " + vertx
                                       + " of the Vert.x options, only " + supported);
            }
            return answer;
        }
    }

    /**
     * Sets the server name (SNI) and the algorithm of the host name verification on each engine of a client, which the
     * public constructors of {@link JdkSslContext} cannot do.
     */
    private static final class ClientSslContext extends DelegatingSslContext {

        private final SNIServerName serverName;
        private final String endpointIdentificationAlgorithm;

        private ClientSslContext(SslContext delegate, SNIServerName serverName, String endpointIdentificationAlgorithm) {
            super(delegate);
            this.serverName = serverName;
            this.endpointIdentificationAlgorithm = endpointIdentificationAlgorithm;
        }

        @Override
        protected void initEngine(SSLEngine engine) {
            SSLParameters parameters = engine.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm(endpointIdentificationAlgorithm);
            if (serverName != null) {
                parameters.setServerNames(List.of(serverName));
            }
            engine.setSSLParameters(parameters);
        }
    }
}
