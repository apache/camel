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

import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Set;

import javax.net.ssl.KeyManager;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLException;
import javax.net.ssl.X509KeyManager;
import javax.net.ssl.X509TrustManager;

import io.netty.buffer.ByteBufAllocator;
import io.netty.handler.ssl.SslContext;
import io.vertx.core.net.JdkSSLEngineOptions;
import io.vertx.core.net.NetClientOptions;
import io.vertx.core.net.OpenSSLEngineOptions;
import io.vertx.core.net.TCPSSLOptions;
import io.vertx.core.spi.tls.SslContextFactory;
import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.jsse.KeyManagersParameters;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.TrustAllTrustManager;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class VertxHelperTest {

    private CamelContext context;

    @BeforeEach
    public void setUp() {
        context = new DefaultCamelContext();
    }

    @AfterEach
    public void tearDown() {
        if (context != null) {
            context.stop();
        }
    }

    @Test
    public void testStandaloneCustomTrustManagerApplied() throws Exception {
        SSLContextParameters sslContextParameters = new SSLContextParameters();
        TrustManagersParameters trustManagers = new TrustManagersParameters();

        X509TrustManager customTrustManager = new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                throw new CertificateException("Custom reject");
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                throw new CertificateException("Custom reject");
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };

        trustManagers.setTrustManager(customTrustManager);
        sslContextParameters.setTrustManagers(trustManagers);

        TCPSSLOptions options = new NetClientOptions();
        VertxHelper.setupSSLOptions(context, sslContextParameters, options);

        assertThat(options.isSsl()).isTrue();
        assertThat(options.getTrustOptions()).isNotNull();
        assertThat(options.getTrustOptions().getTrustManagerFactory(null).getTrustManagers())
                .containsExactly(customTrustManager);
    }

    @Test
    public void testTrustAllTrustManagerApplied() throws Exception {
        SSLContextParameters sslContextParameters = new SSLContextParameters();
        TrustManagersParameters trustManagers = new TrustManagersParameters();
        trustManagers.setTrustManager(TrustAllTrustManager.INSTANCE);
        sslContextParameters.setTrustManagers(trustManagers);

        TCPSSLOptions options = new NetClientOptions();
        VertxHelper.setupSSLOptions(context, sslContextParameters, options);

        assertThat(options.isSsl()).isTrue();
        assertThat(options.getTrustOptions()).isNotNull();
        assertThat(options.getTrustOptions().getTrustManagerFactory(null).getTrustManagers())
                .containsExactly(TrustAllTrustManager.INSTANCE);
    }

    @Test
    public void testKeyStoreTrustManagerFactoryApplied() throws Exception {
        SSLContextParameters sslContextParameters = new SSLContextParameters();
        TrustManagersParameters trustManagers = new TrustManagersParameters();
        KeyStoreParameters keyStore = new KeyStoreParameters();
        keyStore.setResource("jsse/truststore.jks");
        keyStore.setPassword("storepass");
        trustManagers.setKeyStore(keyStore);
        sslContextParameters.setTrustManagers(trustManagers);

        TCPSSLOptions options = new NetClientOptions();
        VertxHelper.setupSSLOptions(context, sslContextParameters, options);

        assertThat(options.isSsl()).isTrue();
        assertThat(options.getTrustOptions()).isNotNull();
        assertThat(options.getTrustOptions()).isInstanceOf(TrustManagerFactoryOptions.class);
    }

    @Test
    public void testCustomKeyManagerApplied() throws Exception {
        SSLContextParameters sslContextParameters = new SSLContextParameters();
        KeyManagersParameters keyManagers = new KeyManagersParameters();
        // a key store that does not exist fails if the KeyManagerFactory is used, so the
        // existing key manager must be used without reading the key store
        KeyStoreParameters keyStore = new KeyStoreParameters();
        keyStore.setResource("jsse/does-not-exist.p12");
        keyManagers.setKeyStore(keyStore);

        X509KeyManager customKeyManager = new X509KeyManager() {
            @Override
            public String[] getClientAliases(String keyType, Principal[] issuers) {
                return null;
            }

            @Override
            public String chooseClientAlias(String[] keyType, Principal[] issuers, Socket socket) {
                return null;
            }

            @Override
            public String[] getServerAliases(String keyType, Principal[] issuers) {
                return null;
            }

            @Override
            public String chooseServerAlias(String keyType, Principal[] issuers, Socket socket) {
                return null;
            }

            @Override
            public X509Certificate[] getCertificateChain(String alias) {
                return null;
            }

            @Override
            public PrivateKey getPrivateKey(String alias) {
                return null;
            }
        };

        keyManagers.setKeyManager(customKeyManager);
        sslContextParameters.setKeyManagers(keyManagers);

        TCPSSLOptions options = new NetClientOptions();
        VertxHelper.setupSSLOptions(context, sslContextParameters, options);

        assertThat(options.isSsl()).isTrue();
        assertThat(options.getKeyCertOptions()).isNotNull();
        assertThat(options.getKeyCertOptions().getKeyManagerFactory(null).getKeyManagers())
                .containsExactly(customKeyManager);
    }

    @Test
    public void testNonX509KeyManagerRejected() {
        SSLContextParameters sslContextParameters = new SSLContextParameters();
        KeyManagersParameters keyManagers = new KeyManagersParameters();
        keyManagers.setKeyManager(new KeyManager() {
            // noop
        });
        sslContextParameters.setKeyManagers(keyManagers);

        TCPSSLOptions options = new NetClientOptions();

        // Vert.x can only wrap an X509KeyManager: any other key manager must fail loudly rather than be ignored
        assertThatThrownBy(() -> VertxHelper.setupSSLOptions(context, sslContextParameters, options))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("X509KeyManager");
    }

    @Test
    public void testNoTrustOptionsWhenNoneConfigured() throws Exception {
        SSLContextParameters sslContextParameters = new SSLContextParameters();

        TCPSSLOptions options = new NetClientOptions();
        VertxHelper.setupSSLOptions(context, sslContextParameters, options);

        assertThat(options.isSsl()).isTrue();
        assertThat(options.getTrustOptions()).isNull();
    }

    @Test
    public void testSslContextOfSubclassIsUsed() throws Exception {
        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(null, null, null);

        TCPSSLOptions options = new NetClientOptions();
        VertxHelper.setupSSLOptions(context, new CustomSSLContextParameters(sslContext), options);

        assertThat(options.isSsl()).isTrue();
        // Vert.x copies the options when it creates a client or a server
        SslContext answer = new NetClientOptions((NetClientOptions) options).getSslEngineOptions().sslContextFactory()
                .forClient(new SNIHostName("camel.apache.org"), "HTTPS")
                .enabledProtocols(Set.of("TLSv1.3"))
                .create();
        assertThat(answer.sessionContext()).isSameAs(sslContext.getClientSessionContext());
        SSLEngine engine = answer.newEngine(ByteBufAllocator.DEFAULT, "camel.apache.org", 443);
        assertThat(engine.getUseClientMode()).isTrue();
        assertThat(engine.getEnabledProtocols()).containsExactly("TLSv1.3");
        assertThat(engine.getSSLParameters().getEndpointIdentificationAlgorithm()).isEqualTo("HTTPS");
        assertThat(engine.getSSLParameters().getServerNames()).containsExactly(new SNIHostName("camel.apache.org"));
    }

    @Test
    public void testSslContextOfSubclassKeepsItsProtocols() throws Exception {
        SSLContext sslContext = SSLContext.getInstance("TLSv1.2");
        sslContext.init(null, null, null);

        TCPSSLOptions options = new NetClientOptions();
        VertxHelper.setupSSLOptions(context, new CustomSSLContextParameters(sslContext), options);

        SslContextFactory factory = options.getSslEngineOptions().sslContextFactory().forClient(null, "HTTPS");
        // the protocols that Vert.x enables by default
        SSLEngine engine = factory.enabledProtocols(options.getEnabledSecureTransportProtocols()).create()
                .newEngine(ByteBufAllocator.DEFAULT);
        assertThat(engine.getEnabledProtocols()).containsExactly("TLSv1.2");

        assertThatThrownBy(() -> factory.enabledProtocols(Set.of("TLSv1.3")).create())
                .isInstanceOf(SSLException.class)
                .hasMessageContaining("protocols [TLSv1.3]");
    }

    @Test
    public void testFailingSslContextOfSubclassFailsTheSetup() {
        SSLContextParameters sslContextParameters = new SSLContextParameters() {
            @Override
            public SSLContext createSSLContext(CamelContext camelContext) throws GeneralSecurityException {
                throw new GeneralSecurityException("Forced");
            }
        };

        TCPSSLOptions options = new NetClientOptions();
        assertThatThrownBy(() -> VertxHelper.setupSSLOptions(context, sslContextParameters, options))
                .isInstanceOf(GeneralSecurityException.class)
                .hasMessage("Forced");
    }

    @Test
    public void testSslContextOfSubclassNeedsTheJdkEngine() throws Exception {
        SSLContextParameters sslContextParameters = new CustomSSLContextParameters(SSLContext.getDefault());

        TCPSSLOptions options = new NetClientOptions().setSslEngineOptions(new OpenSSLEngineOptions());
        assertThatThrownBy(() -> VertxHelper.setupSSLOptions(context, sslContextParameters, options))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("OpenSSLEngineOptions");
    }

    @Test
    public void testSslContextOfSubclassCannotTakeRevocationLists() throws Exception {
        SSLContextParameters sslContextParameters = new CustomSSLContextParameters(SSLContext.getDefault());

        TCPSSLOptions options = new NetClientOptions().addCrlPath("revoked.pem");
        assertThatThrownBy(() -> VertxHelper.setupSSLOptions(context, sslContextParameters, options))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CRL");
    }

    @Test
    public void testPlainSslContextParametersKeepKeyAndTrustOptions() throws Exception {
        KeyStoreParameters keyStore = new KeyStoreParameters();
        keyStore.setResource("jsse/service.jks");
        keyStore.setPassword("security");
        KeyManagersParameters keyManagers = new KeyManagersParameters();
        keyManagers.setKeyStore(keyStore);
        keyManagers.setKeyPassword("security");
        KeyStoreParameters trustStore = new KeyStoreParameters();
        trustStore.setResource("jsse/truststore.jks");
        trustStore.setPassword("storepass");
        TrustManagersParameters trustManagers = new TrustManagersParameters();
        trustManagers.setKeyStore(trustStore);

        // a subclass that does not create its own SSLContext is handled as the plain class
        for (SSLContextParameters sslContextParameters : List.of(new SSLContextParameters(), new SSLContextParameters() {
        })) {
            sslContextParameters.setKeyManagers(keyManagers);
            sslContextParameters.setTrustManagers(trustManagers);

            TCPSSLOptions options = new NetClientOptions();
            // the same options were used with a subclass before
            VertxHelper.setupSSLOptions(context, new CustomSSLContextParameters(SSLContext.getDefault()), options);
            VertxHelper.setupSSLOptions(context, sslContextParameters, options);

            assertThat(options.getKeyCertOptions()).isInstanceOf(KeyManagerFactoryOptions.class);
            assertThat(options.getTrustOptions()).isInstanceOf(TrustManagerFactoryOptions.class);
            assertThat(options.getSslEngineOptions()).isExactlyInstanceOf(JdkSSLEngineOptions.class);
        }
    }

    private static final class CustomSSLContextParameters extends SSLContextParameters {
        private final SSLContext sslContext;

        private CustomSSLContextParameters(SSLContext sslContext) {
            this.sslContext = sslContext;
        }

        @Override
        public SSLContext createSSLContext(CamelContext camelContext) {
            return sslContext;
        }
    }
}
