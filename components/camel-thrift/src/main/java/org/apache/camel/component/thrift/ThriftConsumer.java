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
package org.apache.camel.component.thrift;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.security.GeneralSecurityException;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;

import javassist.util.proxy.MethodHandler;
import javassist.util.proxy.Proxy;
import javassist.util.proxy.ProxyFactory;
import org.apache.camel.AsyncCallback;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.component.thrift.server.ThriftHsHaServer;
import org.apache.camel.component.thrift.server.ThriftMethodHandler;
import org.apache.camel.component.thrift.server.ThriftThreadPoolServer;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;
import org.apache.thrift.TProcessor;
import org.apache.thrift.server.TServer;
import org.apache.thrift.transport.TNonblockingServerSocket;
import org.apache.thrift.transport.TServerSocket;
import org.apache.thrift.transport.TTransportException;
import org.apache.thrift.transport.TZlibTransport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Represents Thrift server consumer implementation
 */
public class ThriftConsumer extends DefaultConsumer {

    private static final Logger LOG = LoggerFactory.getLogger(ThriftConsumer.class);

    // the backlog of the server sockets of TSSLTransportFactory
    private static final int SERVER_SOCKET_BACKLOG = 100;

    private TNonblockingServerSocket asyncServerTransport;
    private TServerSocket syncServerTransport;
    private TServer server;
    private final ThriftConfiguration configuration;
    private final ThriftEndpoint endpoint;

    public ThriftConsumer(ThriftEndpoint endpoint, Processor processor, ThriftConfiguration configuration) {
        super(endpoint, processor);
        this.endpoint = endpoint;
        this.configuration = configuration;
    }

    @Override
    public boolean isHostedService() {
        return true;
    }

    public ThriftConfiguration getConfiguration() {
        return configuration;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        if (server == null) {
            LOG.debug("Starting the Thrift server");
            initializeServer();
            server.serve();
            LOG.info("Thrift server started and listening on port: {}", asyncServerTransport == null
                    ? syncServerTransport.getServerSocket().getLocalPort() : asyncServerTransport.getPort());
        }
    }

    public int getLocalPort() {
        if (asyncServerTransport != null) {
            return asyncServerTransport.getPort();
        }
        if (syncServerTransport != null) {
            return syncServerTransport.getServerSocket().getLocalPort();
        }
        return -1;
    }

    @Override
    protected void doStop() throws Exception {
        if (server != null) {
            LOG.debug("Terminating Thrift server");
            server.stop();
            if (ObjectHelper.isNotEmpty(asyncServerTransport)) {
                asyncServerTransport.close();
                asyncServerTransport = null;
            }
            if (ObjectHelper.isNotEmpty(syncServerTransport)) {
                syncServerTransport.close();
                syncServerTransport = null;
            }
            server.stop();
            server = null;
        }
        super.doStop();
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    protected void initializeServer() throws TTransportException, IOException {
        if (configuration.getNegotiationType() == ThriftNegotiationType.SASL) {
            throw new IllegalArgumentException("The SASL negotiation type is not supported");
        }
        if (configuration.getNegotiationType() == ThriftNegotiationType.SSL && !endpoint.isSynchronous()) {
            // only the synchronous server is built on a TLS server socket
            throw new IllegalArgumentException(
                    "The SSL negotiation type requires to set synchronous communication mode (synchronous=true)");
        }

        Class serverImplementationClass;
        Object serverImplementationInstance;
        Object serverProcessor;
        ProxyFactory serviceProxy = new ProxyFactory();
        MethodHandler methodHandler = new ThriftMethodHandler(this);

        try {
            Class serverInterface = ThriftUtils.getServerInterface(endpoint.getServicePackage(), endpoint.getServiceName(),
                    endpoint.isSynchronous(), endpoint.getCamelContext());
            serviceProxy.setInterfaces(new Class[] { serverInterface });
            serverImplementationClass = serviceProxy.createClass();
            serverImplementationInstance = serverImplementationClass.getConstructor().newInstance();
            ((Proxy) serverImplementationInstance).setHandler(methodHandler);

            serverProcessor = ThriftUtils.constructServerProcessor(endpoint.getServicePackage(), endpoint.getServiceName(),
                    serverImplementationInstance, endpoint.isSynchronous(),
                    endpoint.getCamelContext());
        } catch (IllegalArgumentException | InstantiationException | IllegalAccessException | InvocationTargetException
                 | NoSuchMethodException | SecurityException e) {
            throw new IllegalArgumentException(
                    "Unable to create server implementation proxy service for " + configuration.getService());
        }

        if (configuration.getNegotiationType() == ThriftNegotiationType.SSL && endpoint.isSynchronous()) {
            SSLContextParameters sslParameters = configuration.getSslParameters();

            if (sslParameters == null) {
                throw new IllegalArgumentException(
                        "SSL parameters must be initialized if negotiation type is set to "
                                                   + configuration.getNegotiationType());
            }

            ObjectHelper.notNull(sslParameters.getKeyManagers(), "Key managers");

            // the server socket factory of the SSL context applies all the sslParameters: the key and trust managers,
            // the protocols and cipher suites, and the server parameters such as the client authentication
            SSLServerSocket serverSocket;
            try {
                SSLContext sslContext = sslParameters.createSSLContext(endpoint.getCamelContext());
                serverSocket = (SSLServerSocket) sslContext.getServerSocketFactory().createServerSocket(
                        configuration.getPort(), SERVER_SOCKET_BACKLOG, InetAddress.getByName(configuration.getHost()));
            } catch (UnknownHostException e) {
                throw new IllegalArgumentException("Unknown host defined: " + configuration.getHost());
            } catch (GeneralSecurityException e) {
                throw new IllegalArgumentException(
                        "Unable to create the SSL context of the Thrift server"
                                                   + (sslParameters.getKeyManagers().getKeyPassword() == null
                                                           ? " (set keyPassword on the key managers of sslParameters when the"
                                                             + " key is protected by a password)"
                                                           : ""),
                        e);
            }
            serverSocket.setSoTimeout(configuration.getClientTimeout());
            syncServerTransport = new TServerSocket(
                    new TServerSocket.ServerSocketTransportArgs().serverSocket(serverSocket)
                            .clientTimeout(configuration.getClientTimeout()));
            ThriftThreadPoolServer.Args args = new ThriftThreadPoolServer.Args(syncServerTransport);
            args.processor((TProcessor) serverProcessor);
            args.executorService(getEndpoint().getCamelContext().getExecutorServiceManager().newThreadPool(this,
                    getEndpoint().getEndpointUri(), configuration.getPoolSize(),
                    configuration.getMaxPoolSize()));
            args.startThreadPool(getEndpoint().getCamelContext().getExecutorServiceManager().newSingleThreadExecutor(this,
                    "start-" + getEndpoint().getEndpointUri()));
            args.context(endpoint.getCamelContext());

            server = new ThriftThreadPoolServer(args);
        } else if (configuration.getCompressionType() == ThriftCompressionType.ZLIB && endpoint.isSynchronous()) {
            if (ObjectHelper.isNotEmpty(configuration.getHost()) && ObjectHelper.isNotEmpty(configuration.getPort())) {
                LOG.debug("Building sync Thrift server on {}:{}", configuration.getHost(), configuration.getPort());
                syncServerTransport = new TServerSocket(
                        new InetSocketAddress(configuration.getHost(), configuration.getPort()),
                        configuration.getClientTimeout());
            } else if (ObjectHelper.isEmpty(configuration.getHost()) && ObjectHelper.isNotEmpty(configuration.getPort())) {
                LOG.debug("Building sync Thrift server on <any address>:{}", configuration.getPort());
                syncServerTransport = new TServerSocket(configuration.getPort(), configuration.getClientTimeout());
            } else {
                throw new IllegalArgumentException("No server start properties (host, port) specified");
            }

            ThriftThreadPoolServer.Args args = new ThriftThreadPoolServer.Args(syncServerTransport);
            args.processor((TProcessor) serverProcessor);
            args.transportFactory(new TZlibTransport.Factory());
            args.executorService(getEndpoint().getCamelContext().getExecutorServiceManager().newThreadPool(this,
                    getEndpoint().getEndpointUri(), configuration.getPoolSize(),
                    configuration.getMaxPoolSize()));
            args.startThreadPool(getEndpoint().getCamelContext().getExecutorServiceManager().newSingleThreadExecutor(this,
                    "start-" + getEndpoint().getEndpointUri()));
            args.context(endpoint.getCamelContext());

            server = new ThriftThreadPoolServer(args);
        } else {

            if (ObjectHelper.isNotEmpty(configuration.getHost()) && ObjectHelper.isNotEmpty(configuration.getPort())) {
                LOG.debug("Building Thrift server on {}:{}", configuration.getHost(), configuration.getPort());
                asyncServerTransport = new TNonblockingServerSocket(
                        new InetSocketAddress(configuration.getHost(), configuration.getPort()),
                        configuration.getClientTimeout());
            } else if (ObjectHelper.isEmpty(configuration.getHost()) && ObjectHelper.isNotEmpty(configuration.getPort())) {
                LOG.debug("Building Thrift server on <any address>:{}", configuration.getPort());
                asyncServerTransport = new TNonblockingServerSocket(configuration.getPort(), configuration.getClientTimeout());
            } else {
                throw new IllegalArgumentException("No server start properties (host, port) specified");
            }

            ThriftHsHaServer.Args args = new ThriftHsHaServer.Args(asyncServerTransport);
            args.processor((TProcessor) serverProcessor);
            args.protocolFactory(ThriftUtils.constructAsyncProtocol(serverExchangeProtocol()));
            args.executorService(getEndpoint().getCamelContext().getExecutorServiceManager().newThreadPool(this,
                    getEndpoint().getEndpointUri(), configuration.getPoolSize(),
                    configuration.getMaxPoolSize()));
            args.startThreadPool(getEndpoint().getCamelContext().getExecutorServiceManager().newSingleThreadExecutor(this,
                    "start-" + getEndpoint().getEndpointUri()));
            args.context(endpoint.getCamelContext());
            server = new ThriftHsHaServer(args);
        }
    }

    /**
     * The protocol that the server reads the calls and writes the replies with: the exchangeProtocol option, except
     * SJSON. TSimpleJSONProtocol can only write, so a server cannot read the calls with it, and the server then uses
     * BINARY, as it always did.
     */
    private ThriftExchangeProtocol serverExchangeProtocol() {
        ThriftExchangeProtocol protocol = configuration.getExchangeProtocol();
        if (protocol == null) {
            return ThriftExchangeProtocol.BINARY;
        }
        if (protocol == ThriftExchangeProtocol.SJSON) {
            LOG.warn("The Thrift server cannot read the calls with the SJSON exchange protocol, which can only write:"
                     + " the server uses BINARY");
            return ThriftExchangeProtocol.BINARY;
        }
        return protocol;
    }

    public boolean process(Exchange exchange, AsyncCallback callback) {
        return doSend(exchange, callback);
    }

    private boolean doSend(Exchange exchange, AsyncCallback callback) {
        if (isRunAllowed()) {
            getAsyncProcessor().process(exchange, doneSync -> {
                if (exchange.getException() != null) {
                    getExceptionHandler().handleException("Error processing exchange", exchange, exchange.getException());
                }
                callback.done(doneSync);
            });
            return false;
        } else {
            LOG.warn("Consumer not ready to process exchanges. The exchange {} will be discarded", exchange);
            callback.done(true);
            return true;
        }
    }
}
