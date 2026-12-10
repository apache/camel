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
package org.apache.camel.component.smpp;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Consumer;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.Service;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.jsmpp.session.BindRequest;
import org.jsmpp.session.SMPPServerSession;
import org.jsmpp.session.SMPPServerSessionListener;
import org.jsmpp.session.connection.ServerConnection;
import org.jsmpp.session.connection.socket.ServerSocketConnection;
import org.jsmpp.session.connection.socket.ServerSocketConnectionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;

/**
 * A consumer or producer that is stopped while it waits to reconnect to an SMSC that is down must not leave the thread
 * that reported the lost session waiting for the reconnect task for ever.
 */
class SmppStopDuringReconnectTest extends CamelTestSupport {

    private final List<SMPPServerSession> serverSessions = new CopyOnWriteArrayList<>();
    private SMPPServerSessionListener smsc;
    // the port that the SMSC of the current test is bound to
    private volatile int smscPort;
    private Thread acceptor;

    @BeforeEach
    void startSmsc() throws IOException {
        // port 0: the OS picks a free port and binds it at once, whereas a port found beforehand can be taken by another
        // process before the SMSC binds it
        smsc = new SMPPServerSessionListener(0, new ServerSocketConnectionFactory() {
            @Override
            public ServerConnection listen(int port) throws IOException {
                ServerSocket serverSocket = new ServerSocket(port);
                smscPort = serverSocket.getLocalPort();
                return new ServerSocketConnection(serverSocket);
            }
        });
        acceptor = new Thread(this::acceptBinds, "smsc-acceptor");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    @AfterEach
    void stopSmsc() throws IOException {
        smsc.close();
        serverSessions.forEach(SMPPServerSession::close);
    }

    private void acceptBinds() {
        try {
            while (true) {
                SMPPServerSession session = smsc.accept();
                BindRequest bind = session.waitForBind(5000);
                bind.accept("smsc");
                serverSessions.add(session);
            }
        } catch (Exception e) {
            // the SMSC is closed
        }
    }

    @Test
    void stopOfConsumerReleasesTheThreadWaitingToReconnect() throws Exception {
        stopDuringReconnect(new RouteBuilder() {
            @Override
            public void configure() {
                from(uri()).routeId("smpp").to("mock:received");
            }
        }, SmppConsumer.class);
    }

    @Test
    void stopOfProducerReleasesTheThreadWaitingToReconnect() throws Exception {
        stopDuringReconnect(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:send").routeId("smpp").to(uri());
            }
        }, SmppProducer.class);
    }

    private String uri() {
        // the stop comes while the reconnect waits for its next attempt (5 s by default)
        return "smpp://smppclient@localhost:" + smscPort
               + "?password=password&initialReconnectDelay=60000&reconnectDelay=60000";
    }

    private void stopDuringReconnect(RoutesBuilder route, Class<?> type) throws Exception {
        context.addRoutes(route);
        await().atMost(10, TimeUnit.SECONDS).until(() -> serverSessions.size() == 1);

        // the SMSC goes down: it closes the session and no longer accepts connections
        smsc.close();
        serverSessions.get(0).close();
        await().atMost(10, TimeUnit.SECONDS).until(() -> threadsWaitingToReconnect(type) == 1);

        context.getRouteController().stopRoute("smpp");

        await().atMost(10, TimeUnit.SECONDS).until(() -> threadsWaitingToReconnect(type) == 0);
        // the cancelled reconnect task is no longer registered
        await().atMost(10, TimeUnit.SECONDS)
                .until(() -> PluginHelper.getTaskManagerRegistry(context.getCamelContextExtension()).getSize() == 0);
    }

    @Test
    void consumerStoppedAndStartedInPlaceStillReconnects() throws Exception {
        SmppEndpoint endpoint = context.getEndpoint(fastReconnectUri(), SmppEndpoint.class);
        Consumer consumer = endpoint.createConsumer(exchange -> {
        });
        reconnectsAfterRestartInPlace(consumer);
    }

    @Test
    void producerStoppedAndStartedInPlaceStillReconnects() throws Exception {
        SmppEndpoint endpoint = context.getEndpoint(fastReconnectUri(), SmppEndpoint.class);
        reconnectsAfterRestartInPlace(endpoint.createProducer());
    }

    private String fastReconnectUri() {
        return "smpp://smppclient@localhost:" + smscPort
               + "?password=password&initialReconnectDelay=100&reconnectDelay=100";
    }

    private void reconnectsAfterRestartInPlace(Service service) throws Exception {
        try {
            // started, stopped and started again on the same instance (as suspendRoute and resumeRoute do for a
            // service that is not Suspendable)
            service.start();
            service.stop();
            service.start();
            await().atMost(10, TimeUnit.SECONDS).until(() -> serverSessions.size() == 2);

            // the SMSC closes the session, and still accepts connections, so the reconnect must bind again
            serverSessions.get(1).close();

            await().atMost(10, TimeUnit.SECONDS).until(() -> serverSessions.size() == 3);
        } finally {
            service.stop();
        }
    }

    private static long threadsWaitingToReconnect(Class<?> type) {
        return Thread.getAllStackTraces().values().stream()
                .filter(stack -> List.of(stack).stream()
                        .anyMatch(frame -> frame.getClassName().equals(type.getName())
                                && frame.getMethodName().equals("reconnect")))
                .count();
    }
}
