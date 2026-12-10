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
package org.apache.camel.component.langchain4j.agent;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.guardrail.InputGuardrailException;
import dev.langchain4j.guardrail.OutputGuardrailException;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.StartupListener;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.ai.guardrail.AiGuardrailConstants;
import org.apache.camel.component.langchain4j.agent.api.AgentConfiguration;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The guardrailTags option attaches, for each tag, the guardrail types that the tag has routes of: the input adapter
 * gets the tags with an input route, the output adapter the tags with an output route.
 */
class LangChain4jAgentRouteGuardrailsPerTypeTest {

    private static final String SECRET = "SECRET-4711";

    private final List<String> prompts = new CopyOnWriteArrayList<>();
    private final LogCapture logs = new LogCapture();

    @BeforeEach
    void attachLogs() {
        logs.attach();
    }

    @AfterEach
    void detachLogs() {
        logs.detach();
    }

    @Test
    void inputOnlyTagAttachesOnlyTheInputAdapter() throws Exception {
        try (CamelContext context = context("pii", inputRoute("pii", "noSsn"))) {
            context.start();

            // no output guardrail: a normal answer passes
            assertThat(call(context, "hello")).isEqualTo("echo:hello[noSsn]");
            assertThatThrownBy(() -> call(context, "my SSN"))
                    .cause().isInstanceOf(InputGuardrailException.class).hasMessageContaining("SSN is not allowed");
            assertThat(prompts).containsExactly("hello[noSsn]");
        }
    }

    @Test
    void outputOnlyTagAttachesOnlyTheOutputAdapter() throws Exception {
        try (CamelContext context = context("answers", outputRoute("answers", "checkAnswer"))) {
            context.start();

            assertThat(call(context, "hello")).isEqualTo("echo:hello[checkAnswer]");
            assertThat(prompts).containsExactly("hello");
        }
    }

    @Test
    void eachAdapterGetsOnlyTheTagsOfItsType() throws Exception {
        try (CamelContext context = context("in,out", inputRoute("in", "checkIn"), outputRoute("out", "checkOut"))) {
            context.start();

            assertThat(call(context, "x")).isEqualTo("echo:x[checkIn][checkOut]");
            assertThat(prompts).containsExactly("x[checkIn]");
        }
    }

    @Test
    void bothSidedTagAttachesBothAdapters() throws Exception {
        try (CamelContext context = context("support", inputRoute("support", "checkIn"), outputRoute("support", "checkOut"))) {
            context.start();

            assertThat(call(context, "x")).isEqualTo("echo:x[checkIn][checkOut]");
        }
    }

    @Test
    void tagWithoutRouteFailsStartup() throws Exception {
        try (CamelContext context = context("pii,ghost", inputRoute("pii", "noSsn"))) {
            assertThatThrownBy(context::start)
                    .hasStackTraceContaining("guardrailTags of langchain4j-agent:perType: No ai-guardrail route is"
                                             + " registered under tag 'ghost'");
        }
    }

    @Test
    void routeRemovedAfterStartupFailsClosed() throws Exception {
        try (CamelContext context = context("support", inputRoute("support", "checkIn"), outputRoute("support", "checkOut"))) {
            context.start();
            context.getRouteController().stopRoute("checkIn");
            context.removeRoute("checkIn");

            assertThatThrownBy(() -> call(context, "x"))
                    .cause().isInstanceOf(InputGuardrailException.class)
                    .hasMessageContaining("No input guardrail route for tag 'support'");
            assertThat(prompts).isEmpty();
        }
    }

    @Test
    void removedOutputRouteFailsClosed() throws Exception {
        try (CamelContext context = context("support", inputRoute("support", "checkIn"), outputRoute("support", "checkOut"))) {
            context.start();
            context.getRouteController().stopRoute("checkOut");
            context.removeRoute("checkOut");

            assertThatThrownBy(() -> call(context, "x"))
                    .cause().isInstanceOf(OutputGuardrailException.class)
                    .hasMessageContaining("No output guardrail route for tag 'support'");
        }
    }

    @Test
    void removedRouteStaysCheckedWhenTheSplitIsMadeAgain() throws Exception {
        try (CamelContext context = context("support,pii",
                inputRoute("support", "checkIn"), outputRoute("support", "checkOut"), inputRoute("pii", "noSsn"))) {
            context.start();
            context.getRouteController().stopRoute("checkOut");
            context.removeRoute("checkOut");
            // another tag gains a type: the split is made again, and must keep the output type of 'support'
            context.addRoutes(outputRoute("pii", "piiOut"));

            assertThatThrownBy(() -> call(context, "x"))
                    .cause().isInstanceOf(OutputGuardrailException.class)
                    .hasMessageContaining("No output guardrail route for tag 'support'");
            assertThat(logs.lines()).contains(
                    "WARN ai-guardrail: agent perType: tag 'support' has no output route any more: the calls of the"
                                              + " agent fail closed until one is registered");
        }
    }

    @Test
    void removedRouteStaysCheckedAfterTheAgentRestarts() throws Exception {
        try (CamelContext context = context("support", inputRoute("support", "checkIn"), outputRoute("support", "checkOut"))) {
            context.start();
            context.getRouteController().stopRoute("checkOut");
            context.removeRoute("checkOut");
            context.getRouteController().stopRoute("agent");
            context.getRouteController().startRoute("agent");

            assertThatThrownBy(() -> call(context, "x"))
                    .cause().isInstanceOf(OutputGuardrailException.class)
                    .hasMessageContaining("No output guardrail route for tag 'support'");

            // a new output route of the tag is used
            context.addRoutes(outputRoute("support", "checkOut2"));
            assertThat(call(context, "x")).isEqualTo("echo:x[checkIn][checkOut2]");
        }
    }

    @Test
    void removedAgentRouteResetsTheRememberedTypes() throws Exception {
        try (CamelContext context = context("support", inputRoute("support", "checkIn"), outputRoute("support", "checkOut"))) {
            context.start();
            context.getRouteController().stopRoute("checkOut");
            context.removeRoute("checkOut");
            // the types are kept on the agent endpoint: removing the agent route removes it, and with it the types
            context.getRouteController().stopRoute("agent");
            context.removeRoute("agent");
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:agent").routeId("agent")
                            .to("langchain4j-agent:perType?agentConfiguration=#agentConfig&guardrailTags=support");
                }
            });

            // the new agent endpoint only knows the input route of the tag: the answer is not checked any more
            assertThat(call(context, "x")).isEqualTo("echo:x[checkIn]");
        }
    }

    @Test
    void startupLogsOneLinePerTag() throws Exception {
        try (CamelContext context = context("both,pii,answers",
                inputRoute("both", "bothIn"), outputRoute("both", "bothOut"), inputRoute("both", "bothIn2"),
                inputRoute("pii", "noSsn"), outputRoute("answers", "checkAnswer"))) {
            context.start();

            assertThat(logs.lines()).containsExactly(
                    "INFO ai-guardrail: agent perType: tag 'both': input=2 route(s), output=1 route(s)",
                    "INFO ai-guardrail: agent perType: tag 'pii': input=1 route(s), output=0 route(s)",
                    "INFO ai-guardrail: agent perType: tag 'answers': input=0 route(s), output=1 route(s)");

            call(context, "hello " + SECRET);
            assertThat(logs.lines()).hasSize(3).noneMatch(line -> line.contains(SECRET));
        }
    }

    @Test
    void lateRouteOfANewTypeIsPickedUpAtTheNextCall() throws Exception {
        try (CamelContext context = context("support", inputRoute("support", "checkIn"))) {
            context.start();
            assertThat(call(context, "bad " + SECRET)).isEqualTo("echo:bad " + SECRET + "[checkIn]");

            // an output route of the tag, added to the running context, runs at the next call
            context.addRoutes(blockingOutputRoute("support", false));
            assertThatThrownBy(() -> call(context, "bad"))
                    .cause().isInstanceOf(OutputGuardrailException.class).hasMessageContaining("bad answer");
            assertThat(call(context, "fine")).isEqualTo("echo:fine[checkIn]");
            assertThat(logs.lines()).containsExactly(
                    "INFO ai-guardrail: agent perType: tag 'support': input=1 route(s), output=0 route(s)",
                    "INFO ai-guardrail: agent perType: tag 'support': input=1 route(s), output=1 route(s)");
        }
    }

    @Test
    void producerStartedOutsideAContextStartPicksUpALateRoute() throws Exception {
        try (CamelContext context = context("support", inputRoute("support", "checkIn"))) {
            context.start();
            Endpoint endpoint
                    = context.getEndpoint("langchain4j-agent:perType?agentConfiguration=#agentConfig&guardrailTags=support");
            Producer producer = endpoint.createProducer();
            producer.start();
            try {
                assertThat(send(producer, "first").getMessage().getBody(String.class)).isEqualTo("echo:first[checkIn]");
                context.addRoutes(blockingOutputRoute("support", false));
                assertThatThrownBy(() -> send(producer, "bad")).isInstanceOf(OutputGuardrailException.class)
                        .hasMessageContaining("bad answer");

                // a restarted producer fixes its split again
                producer.stop();
                producer.start();
                assertThatThrownBy(() -> send(producer, "bad")).isInstanceOf(OutputGuardrailException.class);
            } finally {
                producer.stop();
            }
        }
    }

    @Test
    void contextRestartDoesNotAddStartupListeners() throws Exception {
        ListenersContext context = new ListenersContext();
        try (context) {
            context(context, "support", inputRoute("support", "checkIn"));
            context.start();
            for (int i = 0; i < 2; i++) {
                context.stop();
                // the context drops its registry on stop
                context.getRegistry().bind("agentConfig", new AgentConfiguration().withChatModel(echoModel()));
                context.start();
            }

            assertThat(logs.lines()).hasSize(3).containsOnly(
                    "INFO ai-guardrail: agent perType: tag 'support': input=1 route(s), output=0 route(s)");
            // one listener for the context, with the callback of the current producer only
            List<RouteGuardrailsSupport.FullStartListener> listeners = context.startupListeners().stream()
                    .filter(RouteGuardrailsSupport.FullStartListener.class::isInstance)
                    .map(RouteGuardrailsSupport.FullStartListener.class::cast)
                    .toList();
            assertThat(listeners).hasSize(1);
            assertThat(listeners.get(0).callbacks).hasSize(1);
        }
    }

    @Test
    void notStartedOutputRouteIsAttachedAndFailsClosed() throws Exception {
        try (CamelContext context
                = context("support", inputRoute("support", "checkIn"), blockingOutputRoute("support", true))) {
            context.start();
            assertThat(logs.lines()).containsExactly(
                    "INFO ai-guardrail: agent perType: tag 'support': input=1 route(s), output=1 route(s)");

            assertThatThrownBy(() -> call(context, "fine"))
                    .cause().isInstanceOf(OutputGuardrailException.class)
                    .hasMessageContaining("Guardrail 'blockBad' is not running");

            context.getRouteController().startRoute("blockBad");
            assertThat(call(context, "fine")).isEqualTo("echo:fine[checkIn]");
            assertThatThrownBy(() -> call(context, "bad"))
                    .cause().isInstanceOf(OutputGuardrailException.class).hasMessageContaining("bad answer");
            assertThat(logs.lines()).hasSize(1);
        }
    }

    @Test
    void tagWithoutRouteAtFirstCallIsSplitAgainOnceItHasARoute() throws Exception {
        try (CamelContext context = context("pii", inputRoute("pii", "noSsn"))) {
            context.start();
            // an agent route added to a running context: its first call fixes the split, without a startup check
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:late").routeId("lateAgent")
                            .to("langchain4j-agent:lateAgent?agentConfiguration=#agentConfig&guardrailTags=pii,later");
                }
            });
            logs.lines().clear();

            assertThatThrownBy(() -> context.createProducerTemplate().requestBody("direct:late", "x", String.class))
                    .cause().isInstanceOf(InputGuardrailException.class)
                    .hasMessageContaining("No ai-guardrail route is registered under tag 'later'");
            assertThat(logs.lines()).contains(
                    "WARN ai-guardrail: agent lateAgent: tag 'later' has no ai-guardrail route: the calls of the agent"
                                              + " fail closed until a route of the tag is registered");

            // an output route of the tag, registered later, is picked up without restarting the agent route
            context.addRoutes(outputRoute("later", "checkLater"));
            assertThat(context.createProducerTemplate().requestBody("direct:late", "x", String.class))
                    .isEqualTo("echo:x[noSsn][checkLater]");
        }
    }

    private static Exchange send(Producer producer, String prompt) throws Exception {
        Exchange exchange = producer.getEndpoint().createExchange();
        exchange.getMessage().setBody(prompt);
        producer.process(exchange);
        return exchange;
    }

    @Test
    void lateRouteOfAnAttachedTypeIsNotLogged() throws Exception {
        try (CamelContext context = context("support", inputRoute("support", "checkIn"), outputRoute("support", "checkOut"))) {
            context.start();
            context.addRoutes(outputRoute("support", "checkOut2"));

            assertThat(logs.lines()).containsExactly(
                    "INFO ai-guardrail: agent perType: tag 'support': input=1 route(s), output=1 route(s)");
        }
    }

    private String call(CamelContext context, String prompt) {
        return context.createProducerTemplate().requestBody("direct:agent", prompt, String.class);
    }

    private CamelContext context(String tags, RoutesBuilder... guardrails) throws Exception {
        return context(new DefaultCamelContext(), tags, guardrails);
    }

    private CamelContext context(CamelContext context, String tags, RoutesBuilder... guardrails) throws Exception {
        context.getRegistry().bind("agentConfig", new AgentConfiguration().withChatModel(echoModel()));
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:agent").routeId("agent")
                        .to("langchain4j-agent:perType?agentConfiguration=#agentConfig&guardrailTags=" + tags);
            }
        });
        for (RoutesBuilder builder : guardrails) {
            context.addRoutes(builder);
        }
        return context;
    }

    // rejects an SSN, and otherwise appends its name to the prompt
    private static RoutesBuilder inputRoute(String tag, String name) {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("ai-guardrail:" + name + "?type=input&tags=" + tag).routeId(name)
                        .choice()
                        .when(body().contains("SSN"))
                        .setHeader(AiGuardrailConstants.OUTCOME, constant("failure"))
                        .setHeader(AiGuardrailConstants.MESSAGE, constant("SSN is not allowed"))
                        .otherwise()
                        .setHeader(AiGuardrailConstants.OUTCOME, constant("rewrite"))
                        .setBody(simple("${body}[" + name + "]"));
            }
        };
    }

    // appends its name to the answer
    private static RoutesBuilder outputRoute(String tag, String name) {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("ai-guardrail:" + name + "?type=output&tags=" + tag).routeId(name)
                        .setHeader(AiGuardrailConstants.OUTCOME, constant("rewrite"))
                        .setBody(simple("${body}[" + name + "]"));
            }
        };
    }

    // fails an answer with "bad"; starts only on demand
    private static RoutesBuilder blockingOutputRoute(String tag, boolean autoStartupFalse) {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("ai-guardrail:blockBad?type=output&tags=" + tag).routeId("blockBad").autoStartup(!autoStartupFalse)
                        .choice()
                        .when(body().contains("bad"))
                        .setHeader(AiGuardrailConstants.OUTCOME, constant("failure"))
                        .setHeader(AiGuardrailConstants.MESSAGE, constant("bad answer"))
                        .otherwise()
                        .setHeader(AiGuardrailConstants.OUTCOME, constant("success"));
            }
        };
    }

    private ChatModel echoModel() {
        return new ChatModel() {
            @Override
            public ChatResponse doChat(ChatRequest request) {
                String prompt = null;
                for (ChatMessage message : request.messages()) {
                    if (message instanceof UserMessage user) {
                        prompt = user.singleText();
                    }
                }
                prompts.add(prompt);
                return ChatResponse.builder().aiMessage(AiMessage.from("echo:" + prompt)).build();
            }
        };
    }

    private static final class ListenersContext extends DefaultCamelContext {

        List<StartupListener> startupListeners() {
            return getStartupListeners();
        }
    }

    /**
     * Captures the lines of RouteGuardrailsSupport about the agents of this class, as "LEVEL message". Attached to that
     * logger only, and filtered by agent, so other tests logging at the same time do not count.
     */
    private static final class LogCapture extends AbstractAppender {

        private static final String LOGGER = RouteGuardrailsSupport.class.getName();

        private final List<String> lines = new CopyOnWriteArrayList<>();

        LogCapture() {
            super("RouteGuardrailsLogCapture-" + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY);
        }

        void attach() {
            start();
            LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
            Configuration config = ctx.getConfiguration();
            LoggerConfig loggerConfig = new LoggerConfig(LOGGER, Level.INFO, true);
            loggerConfig.addAppender(this, Level.INFO, null);
            config.addLogger(LOGGER, loggerConfig);
            ctx.updateLoggers();
        }

        void detach() {
            LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
            ctx.getConfiguration().removeLogger(LOGGER);
            ctx.updateLoggers();
            stop();
        }

        List<String> lines() {
            return lines;
        }

        @Override
        public void append(LogEvent event) {
            String message = event.getMessage().getFormattedMessage();
            if (message.contains("agent perType:") || message.contains("agent lateAgent:")) {
                lines.add(event.getLevel() + " " + message);
            }
        }
    }
}
