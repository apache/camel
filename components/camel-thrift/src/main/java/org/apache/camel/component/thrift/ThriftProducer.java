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
import java.lang.reflect.Method;
import java.security.GeneralSecurityException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;

import org.apache.camel.AsyncCallback;
import org.apache.camel.AsyncProducer;
import org.apache.camel.CamelExchangeException;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.component.thrift.client.AsyncClientMethodCallback;
import org.apache.camel.support.DefaultAsyncProducer;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.thrift.TException;
import org.apache.thrift.async.TAsyncClient;
import org.apache.thrift.async.TAsyncClientManager;
import org.apache.thrift.protocol.TProtocolException;
import org.apache.thrift.transport.TNonblockingSocket;
import org.apache.thrift.transport.TNonblockingTransport;
import org.apache.thrift.transport.TSocket;
import org.apache.thrift.transport.TTransport;
import org.apache.thrift.transport.TTransportException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Represents asynchronous and synchronous Thrift producer implementations
 */
public class ThriftProducer extends DefaultAsyncProducer implements AsyncProducer {

    private static final Logger LOG = LoggerFactory.getLogger(ThriftProducer.class);

    protected final ThriftConfiguration configuration;
    protected final ThriftEndpoint endpoint;
    private TTransport syncTransport;
    private TNonblockingTransport asyncTransport;
    private TAsyncClientManager asyncClientManager;
    private volatile Object thriftClient;
    private final Lock syncCallLock = new ReentrantLock();
    // guards the replacement of the transport and client after a failed call against a stop of the producer
    private final Object connectionLock = new Object();
    // set when a call of the blocking client failed on its connection: the next call connects again
    private volatile boolean syncConnectionLost;
    // the callbacks of the asynchronous calls that have not completed yet, failed when this producer stops
    private final Set<PendingCallback> pendingCallbacks = ConcurrentHashMap.newKeySet();
    // a Thrift async client makes one call at a time: the asynchronous calls wait in this queue for the call in flight;
    // a new queue on each start, so that the calls of a stopped producer do not mix with those after a restart
    private volatile AsyncCallQueue asyncCalls;
    // SJSON (TSimpleJSONProtocol) can only write: the calls of a method with a reply fail before they are made
    private volatile boolean unreadableReplies;

    public ThriftProducer(ThriftEndpoint endpoint, ThriftConfiguration configuration) {
        super(endpoint);
        this.endpoint = endpoint;
        this.configuration = configuration;
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        if (unreadableReplies) {
            exchange.setException(unreadableRepliesException());
            callback.done(true);
            return true;
        }
        AsyncCallQueue queue = asyncCalls;
        PendingCallback pending = new PendingCallback(exchange, callback, queue);
        pendingCallbacks.add(pending);
        // read after the registration: doStop clears the client and the queue before it fails the pending calls
        if (thriftClient == null || queue == null) {
            // the producer is stopped
            pending.stopped();
            return false;
        }
        if (!queue.offer(pending)) {
            // queued behind the call in flight: the completion of the calls before it starts it
            if (queue != asyncCalls) {
                // the producer stopped meanwhile, and its stop may not have seen this call
                pending.stopped();
            }
            return false;
        }
        Exception failure;
        try {
            Object client = asyncClientForCall(queue);
            if (client == null) {
                // the producer stopped meanwhile
                pending.stopped();
                return false;
            }
            failure = invokeAsyncMethod(client, pending);
        } catch (Exception e) {
            // the producer could not connect again after a failed call: the next call tries again
            failure = e;
        }
        if (failure != null) {
            // the call was not made
            boolean first = pending.discard();
            pending.releaseAndStartNext();
            if (!first) {
                // a stop of the producer completed the exchange meanwhile, with done(false)
                return false;
            }
            exchange.setException(failure);
            callback.done(true);
            return true;
        }
        if (queue != asyncCalls) {
            // the producer stopped meanwhile, and may have started again with a new client: the stop may have failed
            // the pending calls before this one was registered, and the selector thread of the stopped client manager,
            // which may still be ending, accepts the call without ever completing it
            pending.stopped();
        }

        return false;
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        if (unreadableReplies) {
            exchange.setException(unreadableRepliesException());
            return;
        }
        Message message = exchange.getIn();
        // the blocking client writes the call and reads its reply on one socket: concurrent exchanges take turns, or
        // their calls and replies interleave
        syncCallLock.lock();
        try {
            Object client;
            try {
                client = syncClientForCall();
            } catch (TTransportException | IOException e) {
                // the producer could not connect again after a failed call: the next call tries again
                exchange.setException(e);
                return;
            }
            Object outBody = ThriftUtils.invokeSyncMethod(client, configuration.getMethod(), message.getBody());
            exchange.getMessage().setBody(outBody);
        } catch (Exception e) {
            if (e.getCause() instanceof TTransportException || e.getCause() instanceof TProtocolException) {
                // the connection is lost, or the reply was not read whole: the client cannot be used any more
                syncConnectionLost = true;
            }
            if (e.getCause() instanceof TException) {
                exchange.setException(e.getCause());
            } else {
                throw new Exception(e);
            }
        } finally {
            syncCallLock.unlock();
        }
    }

    /**
     * The blocking client for the next call, which connects again when a call before failed on its connection. Called
     * with the call lock held.
     */
    private Object syncClientForCall() throws TTransportException, IOException {
        if (!syncConnectionLost) {
            return thriftClient;
        }
        synchronized (connectionLock) {
            if (syncTransport == null) {
                throw new TTransportException(TTransportException.NOT_OPEN, "The Thrift producer is stopped");
            }
            LOG.debug("Connecting again to the remote Thrift server {}:{}, as a call before failed on its connection",
                    configuration.getHost(), configuration.getPort());
            syncTransport.close();
            // the transport stays set when this fails: a stop closes it, and the next call tries again
            if (configuration.getNegotiationType() == ThriftNegotiationType.SSL) {
                initializeSslTransport();
            } else {
                initializeSyncTransport();
            }
            thriftClient = ThriftUtils.constructClientInstance(endpoint.getServicePackage(), endpoint.getServiceName(),
                    syncTransport, configuration.getExchangeProtocol(),
                    configuration.getNegotiationType(), configuration.getCompressionType(),
                    endpoint.getCamelContext());
            syncConnectionLost = false;
            return thriftClient;
        }
    }

    /**
     * The async client for the next call of the queue, called in the turn of the call (one at a time). After any failed
     * call (a transport error, a timeout, and also a declared exception of the method), the async client of Thrift has
     * closed its connection and refuses further calls: it is replaced by a new client on a new connection, with the
     * same client manager.
     *
     * @return the client, or null when the producer stopped
     */
    private Object asyncClientForCall(AsyncCallQueue queue) throws IOException, TTransportException {
        Object client = thriftClient;
        if (client == null || queue != asyncCalls) {
            return null;
        }
        if (!(client instanceof TAsyncClient asyncClient) || !asyncClient.hasError()) {
            return client;
        }
        synchronized (connectionLock) {
            if (queue != asyncCalls || asyncTransport == null) {
                return null;
            }
            LOG.debug("Connecting again to the remote Thrift server {}:{}, as the call before failed: {}",
                    configuration.getHost(), configuration.getPort(), asyncClient.getError() != null
                            ? asyncClient.getError().getClass().getName() : null);
            // when this fails, the old client stays with its error: the next call tries again
            TNonblockingTransport transport = createAsyncTransport();
            Object newClient;
            try {
                newClient = ThriftUtils.constructAsyncClientInstance(endpoint.getServicePackage(),
                        endpoint.getServiceName(), transport, configuration.getExchangeProtocol(),
                        endpoint.getCamelContext(), asyncClientManager);
            } catch (RuntimeException e) {
                transport.close();
                throw e;
            }
            // Thrift closed it already after the failed call
            asyncTransport.close();
            asyncTransport = transport;
            thriftClient = newClient;
            return newClient;
        }
    }

    /**
     * Makes the asynchronous call of the exchange of the given callback.
     *
     * @return null when the call is made, else the reason it is not
     */
    private Exception invokeAsyncMethod(Object client, PendingCallback pending) {
        try {
            ThriftUtils.invokeAsyncMethod(client, configuration.getMethod(), pending.exchange.getIn().getBody(), pending);
            return null;
        } catch (Exception e) {
            return e.getCause() instanceof TException ? (Exception) e.getCause() : e;
        }
    }

    /**
     * Makes the call of a queued exchange, when the call before it has completed.
     *
     * @return true when the call is in flight (its completion starts the next call), or when another thread starts the
     *         next call; false when the caller must start the next call
     */
    private boolean startQueuedCall(AsyncCallQueue queue, PendingCallback pending) {
        if (pending.isDone()) {
            return !pending.release();
        }
        Exception failure;
        try {
            Object client = asyncClientForCall(queue);
            if (client == null) {
                // the producer stopped
                boolean released = pending.release();
                pending.failStopped();
                return !released;
            }
            failure = invokeAsyncMethod(client, pending);
        } catch (Exception e) {
            // the producer could not connect again after a failed call: the next call tries again
            failure = e;
        }
        if (failure != null) {
            // the call was not made
            boolean released = pending.release();
            pending.fail(failure);
            return !released;
        }
        if (queue != asyncCalls) {
            // the producer stopped meanwhile, and the stopped client manager does not complete the call
            boolean released = pending.release();
            pending.failStopped();
            return !released;
        }
        return true;
    }

    private Exception unreadableRepliesException() {
        return new IllegalStateException(
                "exchangeProtocol SJSON cannot read replies, and the method " + configuration.getMethod() + " of "
                                         + endpoint.getServiceName()
                                         + " has a reply: use SJSON only for oneway methods");
    }

    /**
     * Whether the calls of the method have a reply: the synchronous client class that Thrift generates has a recv_
     * method for each method that is not oneway.
     */
    private boolean methodHasReply() {
        String clientClassName = endpoint.getServicePackage() + "." + endpoint.getServiceName() + "$"
                                 + ThriftConstants.THRIFT_SYNC_CLIENT_CLASS_NAME;
        Class<?> clientClass = endpoint.getCamelContext().getClassResolver().resolveClass(clientClassName);
        if (clientClass == null) {
            // unknown: the producer fails to create the client
            return false;
        }
        String receiveMethod = "recv_" + configuration.getMethod();
        for (Method method : clientClass.getMethods()) {
            if (method.getName().equals(receiveMethod)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (configuration.getNegotiationType() == ThriftNegotiationType.SASL) {
            throw new IllegalArgumentException("The SASL negotiation type is not supported");
        }
        // SSL and ZLIB (only with synchronous=true) always use BINARY
        boolean protocolApplies = !endpoint.isSynchronous()
                || configuration.getNegotiationType() != ThriftNegotiationType.SSL
                        && configuration.getCompressionType() != ThriftCompressionType.ZLIB;
        unreadableReplies = protocolApplies && configuration.getExchangeProtocol() == ThriftExchangeProtocol.SJSON
                && methodHasReply();
        asyncCalls = new AsyncCallQueue();
        if (configuration.getNegotiationType() == ThriftNegotiationType.SSL) {
            if (!endpoint.isSynchronous()) {
                throw new IllegalArgumentException("The SSL negotiation type requires to set syncronous communication mode");
            }

            if (syncTransport == null) {
                initializeSslTransport();
                LOG.info("Getting synchronous secured client implementation");
                thriftClient = ThriftUtils.constructClientInstance(endpoint.getServicePackage(), endpoint.getServiceName(),
                        syncTransport, configuration.getExchangeProtocol(),
                        configuration.getNegotiationType(), configuration.getCompressionType(),
                        endpoint.getCamelContext());
            }
        } else if (endpoint.isSynchronous()) {
            if (syncTransport == null) {
                initializeSyncTransport();
                LOG.info("Getting synchronous client implementation");
                thriftClient = ThriftUtils.constructClientInstance(endpoint.getServicePackage(), endpoint.getServiceName(),
                        syncTransport, configuration.getExchangeProtocol(),
                        configuration.getNegotiationType(), configuration.getCompressionType(),
                        endpoint.getCamelContext());
            }
        } else {
            if (asyncTransport == null) {
                initializeAsyncTransport();
                LOG.info("Getting asynchronous client implementation");
                asyncClientManager = new TAsyncClientManager();
                thriftClient = ThriftUtils.constructAsyncClientInstance(endpoint.getServicePackage(), endpoint.getServiceName(),
                        asyncTransport,
                        configuration.getExchangeProtocol(), endpoint.getCamelContext(), asyncClientManager);
            }
        }
    }

    @Override
    protected void doStop() throws Exception {
        try {
            TTransport stoppedSyncTransport;
            TNonblockingTransport stoppedAsyncTransport;
            synchronized (connectionLock) {
                // a call that connects again after a failed call sees the producer stopped
                stoppedSyncTransport = syncTransport;
                syncTransport = null;
                stoppedAsyncTransport = asyncTransport;
                asyncTransport = null;
                if (stoppedSyncTransport == null && stoppedAsyncTransport != null) {
                    // before the pending calls are failed: process() fails a call whose queue was cleared or replaced
                    thriftClient = null;
                    asyncCalls = null;
                }
            }
            if (stoppedSyncTransport != null) {
                LOG.debug("Terminating synchronous transport the remote Thrift server");
                syncConnectionLost = false;
                stoppedSyncTransport.close();
            } else if (stoppedAsyncTransport != null) {
                // before the transport is closed: the selector thread, still running, fails the calls in flight with
                // a transport error as soon as it sees the closed channel
                failPendingCallbacks();
                LOG.debug("Terminating asynchronous transport the remote Thrift server");
                stoppedAsyncTransport.close();
            }
        } finally {
            if (asyncClientManager != null) {
                // stops the selector thread and closes the selector of the async client
                asyncClientManager.stop();
                asyncClientManager = null;
            }
            // after the stop, so that a call registered meanwhile is failed too
            failPendingCallbacks();
        }
        super.doStop();
    }

    /**
     * Fails the exchanges of the asynchronous calls that have not completed: the stopped selector thread does not
     * complete them. A call that completes meanwhile is completed once, and a continuation that throws does not skip
     * the other calls.
     */
    private void failPendingCallbacks() {
        for (PendingCallback pending : pendingCallbacks) {
            try {
                pending.stopped();
            } catch (Exception e) {
                LOG.warn("Error completing the exchange of a pending call of method {} when stopping the Thrift producer",
                        configuration.getMethod(), e);
            }
        }
    }

    /**
     * The number of asynchronous calls that have not completed yet (for tests).
     */
    int getPendingCallbackCount() {
        return pendingCallbacks.size();
    }

    /**
     * The asynchronous calls of the producer, made one at a time: the next call starts when the call in flight
     * completes, without blocking a thread.
     */
    private final class AsyncCallQueue {
        private final Deque<PendingCallback> waiting = new ArrayDeque<>();
        private boolean busy;

        /**
         * @return true when the call is to be made now, false when it waits for the call in flight
         */
        synchronized boolean offer(PendingCallback pending) {
            if (busy) {
                waiting.add(pending);
                return false;
            }
            busy = true;
            pending.turn = true;
            return true;
        }

        /**
         * Starts the next waiting call, after the call in flight completed or was not made. A call that cannot be made
         * is failed, and the one after it starts.
         */
        void next() {
            while (true) {
                PendingCallback pending;
                synchronized (this) {
                    pending = waiting.poll();
                    if (pending == null) {
                        busy = false;
                        return;
                    }
                    pending.turn = true;
                }
                if (startQueuedCall(this, pending)) {
                    return;
                }
            }
        }
    }

    /**
     * Completes the exchange of an asynchronous call once: with the response or error of the call, or with an error
     * when the producer stops first. The call in flight starts the next waiting call once, when it completes.
     */
    private final class PendingCallback extends AsyncClientMethodCallback {
        private final Exchange exchange;
        private final AsyncCallQueue queue;
        private final AtomicBoolean done = new AtomicBoolean();
        private final AtomicBoolean released = new AtomicBoolean();
        // set when the call takes its turn: it is (or is about to be) the call in flight of the queue
        private volatile boolean turn;

        PendingCallback(Exchange exchange, AsyncCallback callback, AsyncCallQueue queue) {
            super(exchange, callback);
            this.exchange = exchange;
            this.queue = queue;
        }

        @Override
        public void onComplete(Object response) {
            // the client is ready for the next call (Thrift clears its call in flight first)
            releaseAndStartNext();
            if (finish()) {
                super.onComplete(response);
            }
        }

        @Override
        public void onError(Exception exception) {
            releaseAndStartNext();
            if (finish()) {
                super.onError(exception);
            }
        }

        /**
         * The producer stops, or stopped before the call was made: fails the exchange, and the calls waiting behind
         * this one.
         */
        void stopped() {
            failStopped();
            releaseAndStartNext();
        }

        void failStopped() {
            fail(new CamelExchangeException(
                    "The Thrift producer was stopped before the call of method " + configuration.getMethod()
                                            + " completed",
                    exchange));
        }

        /**
         * Fails the exchange, if not completed yet; a continuation that throws does not stop the waiting calls.
         */
        void fail(Exception exception) {
            if (finish()) {
                try {
                    super.onError(exception);
                } catch (Exception e) {
                    LOG.warn("Error completing the exchange of a call of method {} of the Thrift producer",
                            configuration.getMethod(), e);
                }
            }
        }

        boolean discard() {
            return finish();
        }

        boolean isDone() {
            return done.get();
        }

        /**
         * @return true for the first caller only, which then starts the next waiting call
         */
        boolean release() {
            return released.compareAndSet(false, true);
        }

        /**
         * Starts the next waiting call, unless done before. Only a call that took its turn (it is or was in flight)
         * releases it: a waiting call that is failed stays in the queue, and is skipped when its turn comes.
         */
        void releaseAndStartNext() {
            if (turn && release()) {
                queue.next();
            }
        }

        private boolean finish() {
            if (done.compareAndSet(false, true)) {
                pendingCallbacks.remove(this);
                return true;
            }
            return false;
        }
    }

    protected void initializeSyncTransport() throws TTransportException {
        if (!ObjectHelper.isEmpty(configuration.getHost()) && !ObjectHelper.isEmpty(configuration.getPort())) {
            LOG.info("Creating transport to the remote Thrift server {}:{}", configuration.getHost(), configuration.getPort());
            syncTransport = new TSocket(configuration.getHost(), configuration.getPort());
        } else {
            throw new IllegalArgumentException("No connection properties (host, port) specified");
        }
        syncTransport.open();
    }

    protected void initializeAsyncTransport() throws IOException, TTransportException {
        if (!ObjectHelper.isEmpty(configuration.getHost()) && !ObjectHelper.isEmpty(configuration.getPort())) {
            LOG.info("Creating transport to the remote Thrift server {}:{}", configuration.getHost(), configuration.getPort());
            asyncTransport = createAsyncTransport();
        } else {
            throw new IllegalArgumentException("No connection properties (host, port) specified");
        }
    }

    private TNonblockingTransport createAsyncTransport() throws IOException, TTransportException {
        return new TNonblockingSocket(configuration.getHost(), configuration.getPort());
    }

    protected void initializeSslTransport() throws TTransportException, IOException {
        if (!ObjectHelper.isEmpty(configuration.getHost()) && !ObjectHelper.isEmpty(configuration.getPort())) {
            SSLContextParameters sslParameters = configuration.getSslParameters();
            if (sslParameters == null) {
                throw new IllegalArgumentException(
                        "SSL parameters must be initialized if negotiation type is set to "
                                                   + configuration.getNegotiationType());
            }

            LOG.info("Creating secured transport to the remote Thrift server {}:{}", configuration.getHost(),
                    configuration.getPort());

            // Use the full SSLContext from sslParameters so that all SSL settings are applied: key managers
            // (client certificate for mTLS), trust managers, protocols, cipher suites and named groups.
            // This mirrors the approach used by ThriftConsumer.initializeServer().
            SSLContext sslContext;
            try {
                sslContext = sslParameters.createSSLContext(endpoint.getCamelContext());
            } catch (GeneralSecurityException e) {
                throw new IllegalArgumentException(
                        "Unable to create the SSL context for the Thrift producer"
                                                   + (sslParameters.getKeyManagers() != null
                                                           && sslParameters.getKeyManagers().getKeyPassword() == null
                                                                   ? " (set keyPassword on the key managers of sslParameters"
                                                                     + " when the key is protected by a password)"
                                                                   : ""),
                        e);
            }

            SSLSocket sslSocket;
            try {
                sslSocket = (SSLSocket) sslContext.getSocketFactory()
                        .createSocket(configuration.getHost(), configuration.getPort());
            } catch (IOException e) {
                throw new TTransportException(
                        "Unable to open SSL connection to " + configuration.getHost() + ":" + configuration.getPort(), e);
            }
            try {
                // Apply hostname verification, as TSSLTransportFactory does since libthrift 0.23.0.
                SSLParameters socketParameters = sslSocket.getSSLParameters();
                socketParameters.setEndpointIdentificationAlgorithm("HTTPS");
                sslSocket.setSSLParameters(socketParameters);
                if (configuration.getClientTimeout() > 0) {
                    sslSocket.setSoTimeout(configuration.getClientTimeout());
                }
                syncTransport = new TSocket(sslSocket);
            } catch (IOException | TTransportException e) {
                IOHelper.close(sslSocket);
                throw e;
            }
        } else {
            throw new IllegalArgumentException("No connection properties (host, port) specified");
        }
    }
}
