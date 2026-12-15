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
package org.apache.camel.component.file.remote.integration;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.BindToRegistry;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.commons.net.ProtocolCommandEvent;
import org.apache.commons.net.ProtocolCommandListener;
import org.apache.commons.net.ftp.FTPClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class FromFtpActivePortRangeIT extends FtpServerTestSupport {

    // the data ports that the consumer announced to the server with the PORT and EPRT commands
    private final List<Integer> dataPorts = new CopyOnWriteArrayList<>();

    @BindToRegistry("portClient")
    private final FTPClient portClient = createPortClient();

    private String getFtpUrl() {
        return "ftp://admin@localhost:{{ftp.server.port}}/portrange/?password=admin&activePortRange=10000-19999";
    }

    private String getConsumerUrl() {
        // a client of its own for the consumer, so the producer that prepares the file does not share it
        return getFtpUrl() + "&ftpClient=#portClient";
    }

    private FTPClient createPortClient() {
        FTPClient client = new FTPClient();
        client.addProtocolCommandListener(new ProtocolCommandListener() {
            @Override
            public void protocolCommandSent(ProtocolCommandEvent event) {
                String message = event.getMessage().trim();
                if ("PORT".equalsIgnoreCase(event.getCommand())) {
                    // PORT h1,h2,h3,h4,p1,p2
                    String[] parts = message.substring(5).split(",");
                    dataPorts.add(Integer.parseInt(parts[4]) * 256 + Integer.parseInt(parts[5]));
                } else if ("EPRT".equalsIgnoreCase(event.getCommand())) {
                    // EPRT |protocol|address|port|
                    String[] parts = message.substring(5).split("\\|");
                    dataPorts.add(Integer.parseInt(parts[3]));
                }
            }

            @Override
            public void protocolReplyReceived(ProtocolCommandEvent event) {
                // not needed
            }
        });
        return client;
    }

    @Override
    public void doPostSetup() throws Exception {
        prepareFtpServer();
    }

    @Test
    public void testActivePortRange() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("Hello World");

        mock.assertIsSatisfied();

        // the data connections of the consumer use a port of the range, not one that the operating system picks
        assertFalse(dataPorts.isEmpty(), "The consumer should have opened data connections in active mode");
        for (int port : dataPorts) {
            assertTrue(port >= 10000 && port <= 19999, "Data port " + port + " is outside of 10000-19999");
        }
    }

    private void prepareFtpServer() throws Exception {
        // prepares the FTP Server by creating a file on the server
        Endpoint endpoint = context.getEndpoint(getFtpUrl());
        Exchange exchange = endpoint.createExchange();
        exchange.getIn().setBody("Hello World");
        exchange.getIn().setHeader(Exchange.FILE_NAME, "hello.txt");
        Producer producer = endpoint.createProducer();
        producer.start();
        producer.process(exchange);
        producer.stop();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from(getConsumerUrl()).to("mock:result");
            }
        };
    }
}
