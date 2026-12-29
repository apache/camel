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
package org.apache.camel.impl.console;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.CamelContextAware;
import org.apache.camel.Message;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.console.DevConsole;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for SendDevConsole with various options (endpoint, body, exchange pattern, etc.).
 */
public class SendDevConsoleTest extends AbstractDevConsoleTest {

    @TempDir
    Path dir;

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // before myRoute, and its id starts with that id
                from("direct:other").routeId("myRoute-eu")
                        .to("mock:other");
                from("direct:start").routeId("myRoute")
                        .to("mock:result");
                from("direct:slow").routeId("slowRoute")
                        .delay(5000)
                        .to("mock:slow");
            }
        };
    }

    @Test
    public void testSendConsoleBasic() {
        DevConsole console = assertConsoleExists("send", "camel");

        Map<String, Object> options = createOptions("direct:start", "Hello World");
        String textOut = callText(console, options);
        assertTrue(textOut.contains("Endpoint:"));
        assertTrue(textOut.contains("Status:"));

        JsonObject jsonOut = callJson(console, options);
        assertNotNull(jsonOut.getString("status"));
        assertNotNull(jsonOut.getString("endpoint"));
    }

    @Test
    public void testTheRouteWithTheExactIdComesFirst() {
        DevConsole console = startedSendConsole();

        assertEquals("direct://start", callJson(console, createOptions("myRoute", "Hello")).getString("endpoint"));
        assertEquals("direct://other", callJson(console, createOptions("myRoute-e", "Hello")).getString("endpoint"));
    }

    @Test
    public void testSendIsBoundedByTheTimeout() {
        // the timeout was for --poll only: the send waited as long as the route took (CAMEL-26929)
        DevConsole console = startedSendConsole();

        Map<String, Object> options = createOptions("direct:slow", "Hello");
        options.put(SendDevConsole.POLL_TIMEOUT, "200");
        JsonObject out = callJson(console, options);

        assertEquals("timeout", out.getString("status"), out.toJson());
        // well under the 5 seconds of the route, with room for a slow CI machine
        assertTrue(out.getLong("elapsed") < 4000, "answered at the timeout: " + out.toJson());
        JsonObject exception = map(out, "exception");
        assertNotNull(exception, out.toJson());
        assertTrue(exception.getString("message").startsWith("The send did not complete within 200 millis"),
                exception.toJson());
    }

    @Test
    public void testAnInterruptedSendKeepsTheInterrupt() {
        DevConsole console = startedSendConsole();

        Map<String, Object> options = createOptions("direct:slow", "Hello");
        options.put(SendDevConsole.POLL_TIMEOUT, "20000");
        Thread.currentThread().interrupt();
        JsonObject out;
        boolean interrupted;
        try {
            out = callJson(console, options);
        } finally {
            // clears the flag for the tests after this one
            interrupted = Thread.interrupted();
        }

        assertTrue(interrupted, "the interrupt is kept for the caller");
        assertEquals("error", out.getString("status"), out.toJson());
        assertTrue(map(out, "exception").getString("message").startsWith("The send was interrupted"), out.toJson());
    }

    @Test
    public void testSendCompletesWithinTheTimeout() {
        DevConsole console = startedSendConsole();

        Map<String, Object> options = createOptions("direct:start", "Hello");
        options.put(SendDevConsole.EXCHANGE_PATTERN, "InOut");
        options.put(SendDevConsole.POLL_TIMEOUT, "5000");
        JsonObject out = callJson(console, options);

        assertEquals("success", out.getString("status"), out.toJson());
        assertEquals("Hello", map(map(out, "message"), "body").getString("value"), out.toJson());
    }

    @Test
    public void testSendToDirectWithoutConsumerFailsAtOnce() {
        // direct waits 30 seconds for a consumer by default, longer than the CLI waits for the answer (CAMEL-26929)
        DevConsole console = startedSendConsole();

        Map<String, Object> options = createOptions("direct:nope", "Hello");
        JsonObject out = callJson(console, options);

        assertEquals("error", out.getString("status"), out.toJson());
        // well under the 30 seconds direct waits
        assertTrue(out.getLong("elapsed") < 10000, out.toJson());
        assertTrue(map(out, "exception").getString("message").startsWith("No consumers available on endpoint: direct://nope"),
                out.toJson());

        // a direct endpoint with options of its own is the endpoint of its route
        options = createOptions("direct:start?timeout=1000", "Hello");
        assertEquals("success", callJson(console, options).getString("status"));
    }

    private static JsonObject map(JsonObject jo, String key) {
        Map<?, ?> map = (Map<?, ?>) jo.get(key);
        assertNotNull(map, key + " in " + jo.toJson());
        JsonObject answer = new JsonObject();
        map.forEach((k, v) -> answer.put(String.valueOf(k), v));
        return answer;
    }

    @Test
    public void testSendConsoleInOutPattern() {
        DevConsole console = assertConsoleExists("send");

        Map<String, Object> options = createOptions("direct:start", "Hello");
        options.put(SendDevConsole.EXCHANGE_PATTERN, "InOut");

        callText(console, options);
        JsonObject jsonOut = callJson(console, options);
        assertNotNull(jsonOut.getString("status"));
    }

    @Test
    public void testSendConsoleWithHeaders() {
        DevConsole console = assertConsoleExists("send");

        Map<String, Object> options = createOptions("direct:start", "Hello");
        options.put("MyHeader", "MyValue");

        JsonObject out = callJson(console, options);
        assertNotNull(out.getString("status"));
    }

    @Test
    public void testSendConsoleNoEndpoint() {
        DevConsole console = assertConsoleExists("send");

        Map<String, Object> options = new HashMap<>();
        options.put(SendDevConsole.BODY, "Hello");

        JsonObject out = callJson(console, options);
        assertNotNull(out.getString("status"));
    }

    @Test
    public void testSendConsoleWithRouteIdPattern() {
        DevConsole console = assertConsoleExists("send");

        Map<String, Object> options = createOptions("myRoute", "Hello");
        JsonObject out = callJson(console, options);
        assertNotNull(out.getString("status"));
    }

    @Test
    public void testSendConsoleWithPatternWildcard() {
        DevConsole console = assertConsoleExists("send");

        Map<String, Object> options = createOptions("direct:*", "Hello");
        JsonObject out = callJson(console, options);
        assertNotNull(out.getString("status"));
    }

    @Test
    public void testSendConsoleToNonExistentEndpoint() {
        DevConsole console = assertConsoleExists("send");

        Map<String, Object> options = createOptions("nonexistent", "Hello");

        String textOut = callText(console, options);
        assertTrue(textOut.contains("Status: error"));

        JsonObject jsonOut = callJson(console, options);
        assertEquals("error", jsonOut.getString("status"));
    }

    @Test
    public void testSendConsoleFileBodyToAQueue() throws Exception {
        // seda hands the message to another thread, which reads the body after the send returns
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:refunds").delay(200).to("mock:refunds");
            }
        });
        Path file = Files.writeString(dir.resolve("refund.json"), "{\"refund\": 1}");
        MockEndpoint mock = getMockEndpoint("mock:refunds");
        mock.expectedBodiesReceived("{\"refund\": 1}");

        JsonObject jsonOut = callJson(startedSendConsole(), createOptions("seda:refunds", "file:" + file));

        assertEquals("success", jsonOut.getString("status"), jsonOut.toJson());
        mock.assertIsSatisfied();
    }

    @Test
    public void testSendConsoleGettersSetters() {
        SendDevConsole console = new SendDevConsole();

        console.setBodyMaxChars(1000);
        assertEquals(1000, console.getBodyMaxChars());

        console.setPollTimeout(5000);
        assertEquals(5000, console.getPollTimeout());
    }

    @Test
    public void testSendConsoleWithBodyMaxChars() {
        DevConsole console = assertConsoleExists("send");

        Map<String, Object> options = createOptions("direct:start", "Hello");
        options.put(SendDevConsole.EXCHANGE_PATTERN, "InOut");
        options.put(SendDevConsole.BODY_MAX_CHARS, "100");

        callText(console, options);
        JsonObject jsonOut = callJson(console, options);
        assertNotNull(jsonOut.getString("status"));
    }

    @Test
    public void testSendConsoleBase64Body() throws Exception {
        DevConsole console = startedSendConsole();
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        byte[] data = new byte[] { 0, (byte) 0xC3, (byte) 0xA8, (byte) 0xFF };
        Map<String, Object> options = createOptions("direct:start", Base64.getEncoder().encodeToString(data));
        options.put(SendDevConsole.BODY_ENCODING, "base64");

        JsonObject out = callJson(console, options);
        assertEquals("success", out.getString("status"), out.toJson());
        mock.assertIsSatisfied();
        Message msg = mock.getReceivedExchanges().get(0).getMessage();
        assertArrayEquals(data, msg.getBody(byte[].class));
        assertFalse(msg.getHeaders().containsKey(SendDevConsole.BODY_ENCODING));
    }

    @Test
    public void testSendConsoleBase64BodyIsNotAFileReference() throws Exception {
        DevConsole console = startedSendConsole();
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("file:pom.xml");

        Map<String, Object> options = createOptions("direct:start",
                Base64.getEncoder().encodeToString("file:pom.xml".getBytes(StandardCharsets.UTF_8)));
        options.put(SendDevConsole.BODY_ENCODING, "base64");

        callJson(console, options);
        mock.assertIsSatisfied();
    }

    @Test
    public void testSendConsoleInvalidBodyEncoding() {
        DevConsole console = startedSendConsole();

        Map<String, Object> options = createOptions("direct:start", "Hello");
        options.put(SendDevConsole.BODY_ENCODING, "hex");
        JsonObject out = callJson(console, options);
        assertEquals("error", out.getString("status"));

        options = createOptions("direct:start", "not base64!");
        options.put(SendDevConsole.BODY_ENCODING, "base64");
        out = callJson(console, options);
        assertEquals("error", out.getString("status"));
    }

    /**
     * The resolved console is not started, so it has no producer to send with.
     */
    private DevConsole startedSendConsole() {
        DevConsole console = assertConsoleExists("send");
        CamelContextAware.trySetCamelContext(console, context);
        ServiceHelper.startService(console);
        return console;
    }

    private Map<String, Object> createOptions(String endpoint, String body) {
        Map<String, Object> options = new HashMap<>();
        options.put(SendDevConsole.ENDPOINT, endpoint);
        options.put(SendDevConsole.BODY, body);
        return options;
    }
}
