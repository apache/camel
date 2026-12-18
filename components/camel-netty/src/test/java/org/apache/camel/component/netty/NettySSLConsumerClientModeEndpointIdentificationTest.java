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

import java.io.FileInputStream;
import java.io.InputStream;
import java.security.KeyStore;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManagerFactory;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.DelimiterBasedFrameDecoder;
import io.netty.handler.codec.Delimiters;
import io.netty.handler.codec.string.StringDecoder;
import io.netty.handler.codec.string.StringEncoder;
import io.netty.handler.ssl.SslHandler;
import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.support.jsse.KeyStoreParameters;
import org.apache.camel.support.jsse.SSLContextClientParameters;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.support.jsse.TrustManagersParameters;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.parallel.Isolated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A consumer with {@code clientMode=true} connects as a TCP client, so the {@code endpointIdentificationAlgorithm} of
 * the client parameters of its {@code sslContextParameters} applies to it as well, without
 * {@code hostnameVerification}.
 * <p/>
 * The server below presents keystore-localhost.jks, whose only subject alternative name is DNS:localhost. The consumer
 * that connects to localhost routes the greeting of the server, and the one that connects to 127.0.0.1 rejects the
 * certificate, which the server sees as a failed handshake.
 */
@Isolated("Does not seem to run reliably in parallel")
@DisabledIfSystemProperty(named = "java.vendor", matches = ".*ibm.*")
class NettySSLConsumerClientModeEndpointIdentificationTest extends BaseNettyTest {

    private static final Logger LOG = LoggerFactory.getLogger(NettySSLConsumerClientModeEndpointIdentificationTest.class);
    private static final String KEYSTORE = "src/test/resources/keystore-localhost.jks";
    private static final char[] PASSWORD = "changeit".toCharArray();

    private MyServer server;

    @BindToRegistry("sslContextParameters")
    public SSLContextParameters loadSSLContextParameters() {
        KeyStoreParameters ksp = new KeyStoreParameters();
        ksp.setResource("file:" + KEYSTORE);
        ksp.setPassword("changeit");

        TrustManagersParameters tmp = new TrustManagersParameters();
        tmp.setKeyStore(ksp);

        SSLContextClientParameters clientParameters = new SSLContextClientParameters();
        clientParameters.setEndpointIdentificationAlgorithm("HTTPS");

        SSLContextParameters answer = new SSLContextParameters();
        answer.setTrustManagers(tmp);
        answer.setClientParameters(clientParameters);
        return answer;
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.shutdown();
        }
    }

    @Test
    void connectsWhenTheCertificateMatchesTheHost() throws Exception {
        server = new MyServer(getPort());
        server.start();

        MockEndpoint receive = context.getEndpoint("mock:receive", MockEndpoint.class);
        receive.expectedBodiesReceived("Bye Willem");
        context.getRouteController().startRoute("localhost");
        receive.assertIsSatisfied();
    }

    @Test
    void failsWhenTheCertificateDoesNotMatchTheHost() throws Exception {
        server = new MyServer(getPort());
        server.start();

        MockEndpoint receive = context.getEndpoint("mock:receive", MockEndpoint.class);
        receive.expectedMessageCount(0);
        context.getRouteController().startRoute("ip");

        assertTrue(server.failedHandshake.await(20, TimeUnit.SECONDS),
                "the consumer should have rejected the certificate, which does not list 127.0.0.1");
        receive.assertIsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("netty:tcp://localhost:{{port}}?textline=true&clientMode=true&ssl=true"
                     + "&sslContextParameters=#sslContextParameters")
                        .id("localhost").autoStartup(false)
                        .setBody(simple("Bye ${body}"))
                        .to("mock:receive");

                from("netty:tcp://127.0.0.1:{{port}}?textline=true&clientMode=true&ssl=true"
                     + "&sslContextParameters=#sslContextParameters")
                        .id("ip").autoStartup(false)
                        .setBody(simple("Bye ${body}"))
                        .to("mock:receive");
            }
        };
    }

    private static SSLContext serverSslContext() throws Exception {
        KeyStore ks = KeyStore.getInstance("JKS");
        try (InputStream in = new FileInputStream(KEYSTORE)) {
            ks.load(in, PASSWORD);
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, PASSWORD);
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);

        SSLContext answer = SSLContext.getInstance("TLS");
        answer.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);
        return answer;
    }

    /** Greets whoever connects, and counts down when a client rejects the handshake. */
    private static final class MyServer {

        private final int port;
        private final CountDownLatch failedHandshake = new CountDownLatch(1);
        private Channel channel;
        private EventLoopGroup bossGroup;
        private EventLoopGroup workerGroup;

        MyServer(int port) {
            this.port = port;
        }

        void start() throws Exception {
            bossGroup = new MultiThreadIoEventLoopGroup(1, NioIoHandler.newFactory());
            workerGroup = new MultiThreadIoEventLoopGroup(NioIoHandler.newFactory());

            ServerBootstrap bootstrap = new ServerBootstrap();
            bootstrap.group(bossGroup, workerGroup)
                    .channel(NioServerSocketChannel.class)
                    .childHandler(new ServerInitializer(failedHandshake));

            ChannelFuture cf = bootstrap.bind(port).sync();
            channel = cf.channel();
        }

        void shutdown() {
            if (channel != null) {
                channel.close();
            }
            if (bossGroup != null) {
                bossGroup.shutdownGracefully();
            }
            if (workerGroup != null) {
                workerGroup.shutdownGracefully();
            }
        }
    }

    private static final class ServerHandler extends SimpleChannelInboundHandler<String> {

        @Override
        public void channelActive(ChannelHandlerContext ctx) {
            ctx.write("Willem\r\n");
            ctx.flush();
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            LOG.debug("Exception caught: {}", cause.getMessage());
            ctx.close();
        }

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, String msg) {
            // the consumer is the one that routes, the server only greets
        }
    }

    private static final class ServerInitializer extends ChannelInitializer<SocketChannel> {

        private final SSLContext sslContext;
        private final CountDownLatch failedHandshake;

        ServerInitializer(CountDownLatch failedHandshake) {
            this.failedHandshake = failedHandshake;
            try {
                sslContext = serverSslContext();
            } catch (Exception e) {
                throw new IllegalStateException("Could not create the server SSLContext", e);
            }
        }

        @Override
        public void initChannel(SocketChannel ch) {
            SSLEngine engine = sslContext.createSSLEngine();
            engine.setUseClientMode(false);
            SslHandler sslHandler = new SslHandler(engine);
            sslHandler.handshakeFuture().addListener(future -> {
                if (!future.isSuccess()) {
                    failedHandshake.countDown();
                }
            });

            ChannelPipeline pipeline = ch.pipeline();
            pipeline.addLast("ssl", sslHandler);
            pipeline.addLast("framer", new DelimiterBasedFrameDecoder(8192, Delimiters.lineDelimiter()));
            pipeline.addLast("decoder", new StringDecoder());
            pipeline.addLast("encoder", new StringEncoder());
            pipeline.addLast("handler", new ServerHandler());
        }
    }
}
