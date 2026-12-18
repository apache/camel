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
package org.apache.camel.component.netty;

import java.util.List;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelPipeline;
import io.netty.handler.ssl.SslHandler;
import io.netty.util.concurrent.EventExecutorGroup;
import org.apache.camel.CamelContext;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.netty.handlers.ServerChannelHandler;
import org.apache.camel.component.netty.handlers.SslHandshakeFailureHandler;
import org.apache.camel.component.netty.ssl.SSLEngineFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DefaultServerInitializerFactory extends ServerInitializerFactory {
    private static final Logger LOG = LoggerFactory.getLogger(DefaultServerInitializerFactory.class);

    private NettyConsumer consumer;
    private SSLContext sslContext;
    private String clientEndpointIdentificationAlgorithm;

    public DefaultServerInitializerFactory(NettyConsumer consumer) {
        this.consumer = consumer;
        try {
            this.sslContext = createSSLContext(consumer.getContext(), consumer.getConfiguration());
        } catch (Exception e) {
            throw RuntimeCamelException.wrapRuntimeCamelException(e);
        }

        if (sslContext != null) {
            LOG.info("Created SslContext {}", sslContext);
            if (consumer.getConfiguration().isClientMode()) {
                // in client mode the consumer connects to a server, and checks its certificate as a producer does
                this.clientEndpointIdentificationAlgorithm
                        = SSLEngineFactory.getClientEndpointIdentificationAlgorithm(consumer.getContext(),
                                consumer.getConfiguration().isHostnameVerification(),
                                consumer.getConfiguration().getSslContextParameters());
            }
        }
    }

    @Override
    protected void initChannel(Channel ch) throws Exception {
        // create a new pipeline
        ChannelPipeline channelPipeline = ch.pipeline();

        SslHandler sslHandler = configureServerSSLOnDemand();
        if (sslHandler != null) {
            LOG.debug("Server SSL handler configured and added as an interceptor against the ChannelPipeline: {}", sslHandler);
            addToPipeline("ssl", channelPipeline, sslHandler);
            addToPipeline("sslHandshakeFailure", channelPipeline, SslHandshakeFailureHandler.INSTANCE);
        }

        List<ChannelHandler> encoders = consumer.getConfiguration().getEncodersAsList();
        for (int x = 0; x < encoders.size(); x++) {
            ChannelHandler encoder = encoders.get(x);
            if (encoder instanceof ChannelHandlerFactory channelHandlerFactory) {
                // use the factory to create a new instance of the channel as it may not be shareable
                encoder = channelHandlerFactory.newChannelHandler();
            }
            addToPipeline("encoder-" + x, channelPipeline, encoder);
        }

        List<ChannelHandler> decoders = consumer.getConfiguration().getDecodersAsList();
        for (int x = 0; x < decoders.size(); x++) {
            ChannelHandler decoder = decoders.get(x);
            if (decoder instanceof ChannelHandlerFactory channelHandlerFactory) {
                // use the factory to create a new instance of the channel as it may not be shareable
                decoder = channelHandlerFactory.newChannelHandler();
            }
            addToPipeline("decoder-" + x, channelPipeline, decoder);
        }

        if (consumer.getConfiguration().isUsingExecutorService()) {
            // Just use EventExecutorGroup from the Netty Component
            EventExecutorGroup applicationExecutor = consumer.getEndpoint().getComponent().getExecutorService();
            addToPipeline("handler", channelPipeline, applicationExecutor, new ServerChannelHandler(consumer));
        } else {
            // still use the worker event loop group here
            addToPipeline("handler", channelPipeline, new ServerChannelHandler(consumer));

        }
        LOG.trace("Created ChannelPipeline: {}", channelPipeline);
    }

    private void addToPipeline(String name, ChannelPipeline pipeline, ChannelHandler handler) {
        pipeline.addLast(name, handler);
    }

    // addLast(EventExecutorGroup, ...) is deprecated in Netty 4.2 (Netty points to addLast(String, ChannelHandler)), but
    // it is still the only way to run this handler on a dedicated executor and keep the I/O thread free
    @SuppressWarnings("deprecation")
    private void addToPipeline(String name, ChannelPipeline pipeline, EventExecutorGroup executor, ChannelHandler handler) {
        pipeline.addLast(executor, name, handler);
    }

    private SSLContext createSSLContext(CamelContext camelContext, NettyServerBootstrapConfiguration configuration)
            throws Exception {
        if (!configuration.isSsl()) {
            return null;
        }

        SSLContext answer;

        // create ssl context once
        if (configuration.getSslContextParameters() != null) {
            answer = configuration.getSslContextParameters().createSSLContext(camelContext);
        } else {
            SSLEngineFactory sslEngineFactory = new SSLEngineFactory();
            answer = sslEngineFactory.createSSLContext(camelContext,
                    configuration.getKeyStoreFormat(),
                    configuration.getSecurityProvider(),
                    configuration.getKeyStoreResource(),
                    configuration.getTrustStoreResource(),
                    configuration.getPassphrase().toCharArray());
        }

        return answer;
    }

    /**
     * Creates the engine, carrying the host and port when this consumer connects as a client with host name
     * verification enabled, by {@code hostnameVerification} or by the {@code endpointIdentificationAlgorithm} of the
     * client parameters of the {@code sslContextParameters}.
     * <p/>
     * The JDK reads the name to match from {@code SSLSession.getPeerHost()}, which the no-arg factory method leaves
     * {@code null} - and then {@code HostnameChecker.match} throws
     * {@code CertificateException: Hostname or IP address is undefined} rather than checking anything. See
     * {@code DefaultClientInitializerFactory} for the producer side.
     * <p/>
     * In server mode there is nothing to attach, and the algorithm is not set at all: the JDK does not support it on
     * that side. When it checks a client certificate it skips the SNI name and uses {@code getPeerHost()}, and on a
     * server engine it turns the resulting failure into
     * {@code CertificateException: Endpoint Identification Algorithm HTTPS is not supported on the server side}. So it
     * could only break a handshake in which the client presents a certificate - it never verified anything.
     */
    private SSLEngine createServerSSLEngine() {
        NettyConfiguration configuration = consumer.getConfiguration();
        if (clientEndpointIdentificationAlgorithm != null) {
            return sslContext.createSSLEngine(configuration.getHost(), configuration.getPort());
        }
        return sslContext.createSSLEngine();
    }

    private SslHandler configureServerSSLOnDemand() {
        if (!consumer.getConfiguration().isSsl()) {
            return null;
        }

        if (consumer.getConfiguration().getSslHandler() != null) {
            return consumer.getConfiguration().getSslHandler();
        } else if (sslContext != null) {
            SSLEngine engine = createServerSSLEngine();
            engine.setUseClientMode(consumer.getConfiguration().isClientMode());
            if (consumer.getConfiguration().isNeedClientAuth()) {
                // only when enabled, to keep the client authentication from the sslContextParameters (such as
                // REQUIRE or WANT) when needClientAuth is not enabled
                engine.setNeedClientAuth(true);
            }
            if (clientEndpointIdentificationAlgorithm != null) {
                SSLParameters sslParams = engine.getSSLParameters();
                sslParams.setEndpointIdentificationAlgorithm(clientEndpointIdentificationAlgorithm);
                engine.setSSLParameters(sslParams);
            }
            if (consumer.getConfiguration().getSslContextParameters() == null) {
                // just set the enabledProtocols if the SslContextParameter doesn't set
                engine.setEnabledProtocols(consumer.getConfiguration().getEnabledProtocols().split(","));
                // apply PQC named groups for the fallback path
                SSLEngineFactory.applyPqcNamedGroups(engine);
            }
            return new SslHandler(engine);
        }

        return null;
    }

    @Override
    public ServerInitializerFactory createPipelineFactory(NettyConsumer consumer) {
        return new DefaultServerInitializerFactory(consumer);
    }
}
