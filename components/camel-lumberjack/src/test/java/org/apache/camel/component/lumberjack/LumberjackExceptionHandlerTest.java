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
package org.apache.camel.component.lumberjack;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import io.netty.handler.codec.CorruptedFrameException;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that an error that closes a Lumberjack connection, such as a malformed frame, goes to the exception handler
 * of the consumer, so the exceptionHandler and bridgeErrorHandler options apply.
 */
public class LumberjackExceptionHandlerTest extends CamelTestSupport {

    @BindToRegistry("recordingHandler")
    private final RecordingExceptionHandler recordingHandler = new RecordingExceptionHandler();

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                onException(Exception.class).handled(true).to("mock:error");

                from("lumberjack:127.0.0.1:0?exceptionHandler=#recordingHandler").routeId("handler")
                        .to("mock:handler-output");
                from("lumberjack:127.0.0.1:0?bridgeErrorHandler=true").routeId("bridge")
                        .to("mock:bridge-output");
            }
        };
    }

    @Test
    public void customExceptionHandlerGetsTheError() throws Exception {
        sendJsonFrameWithoutWindow(getActualPort("handler"));

        await().atMost(20, TimeUnit.SECONDS).until(() -> !recordingHandler.errors.isEmpty());
        assertEquals(1, recordingHandler.errors.size());
        CorruptedFrameException error = assertInstanceOf(CorruptedFrameException.class, recordingHandler.errors.get(0));
        assertTrue(error.getMessage().contains("before a window (W) frame"), error.getMessage());
    }

    @Test
    public void bridgeErrorHandlerRoutesTheError() throws Exception {
        MockEndpoint error = getMockEndpoint("mock:error");
        error.expectedMessageCount(1);
        error.message(0).exchangeProperty(Exchange.EXCEPTION_CAUGHT).isInstanceOf(CorruptedFrameException.class);
        getMockEndpoint("mock:bridge-output").expectedMessageCount(0);

        sendJsonFrameWithoutWindow(getActualPort("bridge"));

        MockEndpoint.assertIsSatisfied(context, 20, TimeUnit.SECONDS);
        assertEquals(0, recordingHandler.errors.size());
    }

    private int getActualPort(String routeId) {
        return ((LumberjackConsumer) context.getRoute(routeId).getConsumer()).getLocalPort();
    }

    /**
     * Sends a JSON (J) frame with no window (W) frame before it, and waits until the server closes the connection.
     */
    private static void sendJsonFrameWithoutWindow(int port) throws Exception {
        byte[] json = "{\"message\":\"hello\"}".getBytes(StandardCharsets.UTF_8);
        try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
            socket.setSoTimeout(20000);
            OutputStream out = socket.getOutputStream();
            out.write('2');
            out.write('J');
            writeInt(out, 1);
            writeInt(out, json.length);
            out.write(json);
            out.flush();

            // the server closes the connection after the protocol error
            InputStream in = socket.getInputStream();
            assertEquals(-1, in.read());
        }
    }

    private static void writeInt(OutputStream out, int value) throws Exception {
        out.write(value >>> 24);
        out.write(value >>> 16);
        out.write(value >>> 8);
        out.write(value);
    }

    private static final class RecordingExceptionHandler implements ExceptionHandler {
        private final List<Throwable> errors = new CopyOnWriteArrayList<>();

        @Override
        public void handleException(Throwable exception) {
            errors.add(exception);
        }

        @Override
        public void handleException(String message, Throwable exception) {
            errors.add(exception);
        }

        @Override
        public void handleException(String message, Exchange exchange, Throwable exception) {
            errors.add(exception);
        }
    }
}
