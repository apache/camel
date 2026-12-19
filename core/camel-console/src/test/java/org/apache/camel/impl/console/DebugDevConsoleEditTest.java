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

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.console.DevConsole;
import org.apache.camel.impl.debugger.DefaultBacklogDebugger;
import org.apache.camel.spi.BacklogDebugger;
import org.apache.camel.support.PluginHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * The debug console changes the message suspended at a breakpoint (CAMEL-22358).
 */
public class DebugDevConsoleEditTest extends ContextTestSupport {

    private BacklogDebugger debugger;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.setDebugging(true);
        debugger = DefaultBacklogDebugger.createDebugger(context);
        // the exchange of a failed test continues after this, not after the default 300 seconds
        debugger.setFallbackTimeout(20);
        context.addService(debugger);
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("seda:start").routeId("myRoute")
                        .setHeader("num", constant(1)).id("num")
                        .setHeader("drop", constant("me")).id("drop")
                        .setVariable("count", constant(1)).id("count")
                        .setProperty("dropProp", constant("me")).id("dropProp")
                        .to("mock:result").id("result");
            }
        };
    }

    @AfterEach
    void resume() {
        debugger.resumeAll();
    }

    @Test
    public void testEditSuspendedMessage() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("Bye World");
        mock.expectedHeaderReceived("num", 42);
        mock.expectedHeaderReceived("added", "yes");
        mock.message(0).header("drop").isNull();
        mock.message(0).variable("count").isEqualTo(7);
        mock.message(0).variable("newVar").isEqualTo("hi");
        mock.message(0).exchangeProperty("dropProp").isNull();
        mock.message(0).exchangeProperty("newProp").isEqualTo(true);

        suspendAtResult();
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("debug");

        // the breakpoint can be left out, as only one message is suspended
        con.call(DevConsole.MediaType.JSON, Map.of("command", "setbody", "value", "Bye World"));
        con.call(DevConsole.MediaType.JSON,
                Map.of("command", "setheader", "name", "num", "value", "42", "type", "java.lang.Integer"));
        con.call(DevConsole.MediaType.JSON, Map.of("command", "setheader", "name", "added", "value", "yes"));
        con.call(DevConsole.MediaType.JSON, Map.of("command", "removeheader", "breakpoint", "result", "name", "drop"));
        con.call(DevConsole.MediaType.JSON,
                Map.of("command", "setVariable", "name", "count", "value", "7", "type", "java.lang.Integer"));
        con.call(DevConsole.MediaType.JSON, Map.of("command", "setvariable", "name", "newVar", "value", "hi"));
        con.call(DevConsole.MediaType.JSON, Map.of("command", "removeproperty", "name", "dropProp"));
        con.call(DevConsole.MediaType.JSON,
                Map.of("command", "setproperty", "name", "newProp", "value", "true", "type", "java.lang.Boolean"));

        // the debugger shows the changed message
        String xml = debugger.dumpTracedMessagesAsXml("result");
        assertThat(xml).contains("Bye World", "added");

        debugger.resumeAll();
        assertMockEndpointsSatisfied(10, TimeUnit.SECONDS);
        assertThat(mock.getReceivedExchanges().get(0).getMessage().getHeader("num")).isInstanceOf(Integer.class);
        assertThat(mock.getReceivedExchanges().get(0).getVariable("count")).isInstanceOf(Integer.class);
    }

    @Test
    public void testEditFails() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("Hello World");
        mock.expectedHeaderReceived("num", 1);

        suspendAtResult();
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("debug");

        assertThatThrownBy(() -> con.call(DevConsole.MediaType.JSON,
                Map.of("command", "setheader", "name", "num", "value", "abc", "type", "java.lang.Integer")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("java.lang.Integer");
        assertThatThrownBy(() -> con.call(DevConsole.MediaType.JSON,
                Map.of("command", "setheader", "name", "num", "value", "1", "type", "com.foo.NoSuchType")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("com.foo.NoSuchType");
        assertThatThrownBy(() -> con.call(DevConsole.MediaType.JSON, Map.of("command", "setheader", "value", "1")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("name");
        assertThatThrownBy(() -> con.call(DevConsole.MediaType.JSON, Map.of("command", "removevariable")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("name");
        assertThatThrownBy(() -> con.call(DevConsole.MediaType.JSON,
                Map.of("command", "setproperty", "name", "x", "value", "abc", "type", "java.lang.Integer")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("java.lang.Integer");
        assertThatThrownBy(() -> con.call(DevConsole.MediaType.JSON,
                Map.of("command", "setbody", "breakpoint", "num", "value", "Bye")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("No message is suspended at node num");

        // the message is as it was
        debugger.resumeAll();
        assertMockEndpointsSatisfied(10, TimeUnit.SECONDS);
    }

    private void suspendAtResult() {
        debugger.enableDebugger();
        debugger.addBreakpoint("result");
        Map<String, Object> headers = new HashMap<>();
        headers.put("foo", "bar");
        template.sendBodyAndHeaders("seda:start", "Hello World", headers);
        await().atMost(10, TimeUnit.SECONDS)
                .untilAsserted(() -> assertThat(debugger.getSuspendedBreakpointNodeIds()).containsExactly("result"));
    }
}
