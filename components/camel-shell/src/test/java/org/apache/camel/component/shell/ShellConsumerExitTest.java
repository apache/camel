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
package org.apache.camel.component.shell;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.Consumer;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.service.ServiceHelper;
import org.jline.reader.LineReader;
import org.jline.reader.LineReaderBuilder;
import org.jline.reader.UserInterruptException;
import org.jline.terminal.Terminal;
import org.jline.terminal.impl.DumbTerminal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Ctrl+D (end of input) and Ctrl+C end the shell like the exit command, without an error (CAMEL-27840).
 */
class ShellConsumerExitTest {

    private Terminal terminal;
    private CamelContext context;

    @AfterEach
    void tearDown() throws IOException {
        if (context != null) {
            context.stop();
        }
        if (terminal != null) {
            terminal.close();
        }
    }

    @Test
    void testReadLineReturnsTypedLine() throws IOException {
        LineReader reader = lineReader("hello\r");
        assertEquals("hello", ShellConsumer.readLine(reader, "> "));
    }

    @Test
    void testReadLineReturnsNullOnCtrlD() throws IOException {
        // JLine throws EndOfFileException when the user presses Ctrl+D (EOT) on an empty line
        LineReader reader = lineReader("\u0004");
        assertNull(ShellConsumer.readLine(reader, "> "));
    }

    @Test
    void testReadLineReturnsNullAtEndOfInput() throws IOException {
        LineReader reader = lineReader("");
        assertNull(ShellConsumer.readLine(reader, "> "));
    }

    @Test
    void testReadLineReturnsNullOnCtrlC() {
        // the system terminal turns Ctrl+C into a UserInterruptException (a dumb terminal has no signals)
        LineReader reader = throwingLineReader(new UserInterruptException("partial"));
        assertNull(ShellConsumer.readLine(reader, "> "));
    }

    @Test
    void testReadLineFailsOnOtherErrors() {
        IllegalStateException error = new IllegalStateException("broken terminal");
        LineReader reader = throwingLineReader(error);
        assertEquals(error, assertThrows(IllegalStateException.class, () -> ShellConsumer.readLine(reader, "> ")));
    }

    @Test
    void testCtrlDStopsTheCamelContext() throws Exception {
        LineReader reader = lineReader("\u0004");
        context = new DefaultCamelContext();
        // the consumer is not in a route here, so the context stops its thread pool when it stops, and waits for the
        // shell thread, which is the one stopping the context: do not wait the default 10 seconds for it
        context.getExecutorServiceManager().setShutdownAwaitTermination(500);
        context.start();

        ShellComponent component = new ShellComponent();
        component.setCamelContext(context);
        ShellEndpoint endpoint = new ShellEndpoint("shell:test", component) {
            @Override
            public Terminal getTerminal() {
                return terminal;
            }

            @Override
            public LineReader getLineReader() {
                return reader;
            }
        };
        endpoint.setCamelContext(context);

        AtomicInteger exchanges = new AtomicInteger();
        Consumer consumer = endpoint.createConsumer(exchange -> exchanges.incrementAndGet());
        ServiceHelper.startService(consumer);

        await().atMost(30, TimeUnit.SECONDS).until(context::isStopped);
        assertEquals(0, exchanges.get());
    }

    private LineReader lineReader(String input) throws IOException {
        terminal = new DumbTerminal(
                new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)), new ByteArrayOutputStream());
        return LineReaderBuilder.builder().terminal(terminal).build();
    }

    private static LineReader throwingLineReader(RuntimeException error) {
        return (LineReader) Proxy.newProxyInstance(ShellConsumerExitTest.class.getClassLoader(),
                new Class<?>[] { LineReader.class }, (proxy, method, args) -> {
                    if ("readLine".equals(method.getName())) {
                        throw error;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }
}
