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

import java.util.concurrent.TimeUnit;

import org.apache.camel.component.thrift.generated.Calculator;
import org.apache.camel.component.thrift.impl.CalculatorSyncServerImpl;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.thrift.server.THsHaServer;
import org.apache.thrift.server.THsHaServer.Args;
import org.apache.thrift.server.TServer;
import org.apache.thrift.transport.TNonblockingServerSocket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.awaitility.Awaitility.await;

public abstract class ThriftProducerBaseTest extends CamelTestSupport {
    protected int thriftTestPort;
    protected static final int THRIFT_TEST_NUM1 = 12;
    protected static final int THRIFT_TEST_NUM2 = 13;
    @SuppressWarnings({ "rawtypes" })
    protected static Calculator.Processor processor;

    private static final Logger LOG = LoggerFactory.getLogger(ThriftProducerBaseTest.class);
    private TNonblockingServerSocket serverTransport;
    private TServer server;
    private Thread serverThread;

    @Override
    @SuppressWarnings({ "unchecked", "rawtypes" })
    protected void setupResources() throws Exception {
        processor = new Calculator.Processor(new CalculatorSyncServerImpl());
        startServer(0);
    }

    private void startServer(int port) throws Exception {
        serverTransport = new TNonblockingServerSocket(port);
        thriftTestPort = serverTransport.getPort();
        server = new THsHaServer(new Args(serverTransport).processor(processor));
        Runnable simple = new Runnable() {
            public void run() {
                LOG.info("Thrift server started on port: {}", thriftTestPort);
                server.serve();
            }
        };
        serverThread = new Thread(simple);
        serverThread.start();
    }

    /**
     * Stops the server, which closes the connections of its clients, and starts a new one on the same port.
     */
    protected void restartServer() throws Exception {
        server.stop();
        // the server closes the connections of its clients when it stops serving
        serverThread.join(TimeUnit.SECONDS.toMillis(30));
        serverTransport.close();
        startServer(thriftTestPort);
        await().atMost(30, TimeUnit.SECONDS).until(server::isServing);
    }

    @Override
    protected void cleanupResources() throws Exception {
        if (server != null) {
            server.stop();
            serverTransport.close();
            LOG.info("Thrift server stoped");
        }
    }
}
