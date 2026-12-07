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

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.ai.guardrail.AiGuardrailConstants;
import org.apache.camel.component.langchain4j.agent.api.Agent;
import org.apache.camel.component.langchain4j.agent.api.AgentConfiguration;
import org.apache.camel.component.langchain4j.agent.api.AgentFactory;
import org.apache.camel.component.langchain4j.agent.api.AgentWithoutMemory;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.engine.DefaultClassResolver;
import org.apache.camel.spi.CamelEvent;
import org.apache.camel.spi.SupervisingRouteController;
import org.apache.camel.support.EventNotifierSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * The guardrailTags option fails the startup when a tag has no guardrail route, or when it is set but blank. The tags
 * of one type only are in {@link LangChain4jAgentRouteGuardrailsPerTypeTest}.
 */
class LangChain4jAgentRouteGuardrailsStartupTest {

    private static final String AGENT = "langchain4j-agent:startup?agentConfiguration=#agentConfig&guardrailTags=support";
    private static final String REJECTED
            = "guardrailTags of langchain4j-agent:startup needs an agent that Camel creates inline";

    @Test
    void tagWithoutRouteFailsStartup() throws Exception {
        try (CamelContext context = context(agentRoute())) {
            assertThatThrownBy(context::start)
                    .hasStackTraceContaining("No ai-guardrail route is registered under tag 'support'");
            // the agent route fails to start: the context never reaches Started
            assertThat(context.getStatus().isStarted()).isFalse();
        }
    }

    @Test
    void tagWithoutRouteFailsTheSupervisedAgentRoute() throws Exception {
        try (CamelContext context = context(agentRoute())) {
            SupervisingRouteController controller = context.getRouteController().supervising();
            controller.setBackOffDelay(100);
            controller.setBackOffMaxAttempts(2);
            context.start();

            await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> assertThat(controller.getRestartException("agent"))
                    .hasStackTraceContaining("guardrailTags of langchain4j-agent:startup: No ai-guardrail route is"
                                             + " registered under tag 'support'"));
            assertThat(context.getRouteController().getRouteStatus("agent").isStarted()).isFalse();
        }
    }

    @Test
    void supervisedAgentRouteStartsWithItsGuardrailRoutes() throws Exception {
        try (CamelContext context = context(agentRoute(), guardrailRoute("input"), guardrailRoute("output"))) {
            context.getRouteController().supervising();
            context.start();

            await().atMost(20, TimeUnit.SECONDS)
                    .until(() -> context.getRouteController().getRouteStatus("agent").isStarted());
            assertThat(context.createProducerTemplate().requestBody("direct:agent", "hi", String.class))
                    .isEqualTo("guarded:answer");
        }
    }

    @Test
    void componentGuardrailTagsWithAnAutowiredAgentFailStartup() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            LangChain4jAgentComponent component = new LangChain4jAgentComponent();
            component.getConfiguration().setGuardrailTags("support");
            context.addComponent("langchain4j-agent", component);
            // the single Agent bean is autowired on the component, and takes precedence over agentConfiguration
            context.getRegistry().bind("myAgent", new AgentWithoutMemory(new AgentConfiguration().withChatModel(model())));
            context.getRegistry().bind("agentConfig", new AgentConfiguration().withChatModel(model()));
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:agent").to("langchain4j-agent:startup?agentConfiguration=#agentConfig");
                }
            });
            context.addRoutes(guardrailRoute("output"));
            assertThatThrownBy(context::start).hasStackTraceContaining(REJECTED);
        }
    }

    @Test
    void componentGuardrailTagsWithAnAgentFactoryFailStartup() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            LangChain4jAgentComponent component = new LangChain4jAgentComponent();
            component.getConfiguration().setGuardrailTags("support");
            component.setAutowiredEnabled(false);
            context.addComponent("langchain4j-agent", component);
            context.getRegistry().bind("myFactory", agentFactory());
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:agent").to("langchain4j-agent:startup?agentFactory=#myFactory");
                }
            });
            context.addRoutes(guardrailRoute("output"));
            assertThatThrownBy(context::start).hasStackTraceContaining(REJECTED);
        }
    }

    @Test
    void componentGuardrailTagsApplyToAnInlineAgent() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            LangChain4jAgentComponent component = new LangChain4jAgentComponent();
            component.getConfiguration().setGuardrailTags("support");
            context.addComponent("langchain4j-agent", component);
            context.getRegistry().bind("agentConfig", new AgentConfiguration().withChatModel(model()));
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:agent").to("langchain4j-agent:startup?agentConfiguration=#agentConfig");
                }
            });
            context.addRoutes(guardrailRoute("output"));
            context.start();

            assertThat(context.createProducerTemplate().requestBody("direct:agent", "hi", String.class))
                    .isEqualTo("guarded:answer");
        }
    }

    @Test
    void guardrailRoutesDefinedAfterTheAgentRoute() throws Exception {
        try (CamelContext context = context(agentRoute(), guardrailRoute("input"), guardrailRoute("output"))) {
            context.start();

            assertThat(context.createProducerTemplate().requestBody("direct:agent", "hi", String.class))
                    .isEqualTo("guarded:answer");
        }
    }

    @Test
    void callDuringStartupChecksEveryType() throws Exception {
        // only an input route: the split is not fixed yet, so the answer is checked, and fails closed
        try (CamelContext context = context(agentRoute(), guardrailRoute("input"))) {
            Object duringStartup = callWhenStarted(context, "inputCheck");

            assertThat(duringStartup).isInstanceOf(Exception.class);
            assertThat((Exception) duringStartup).hasStackTraceContaining("No output guardrail route for tag 'support'");
            // once all routes are started the split is fixed: the tag has no output route
            assertThat(context.createProducerTemplate().requestBody("direct:agent", "hi", String.class))
                    .isEqualTo("answer");
        }
    }

    @Test
    void callDuringStartupBeforeTheOutputRouteStartsFailsClosed() throws Exception {
        try (CamelContext context = context(agentRoute(), guardrailRoute("input"), guardrailRoute("output"))) {
            Object duringStartup = callWhenStarted(context, "inputCheck");

            assertThat(duringStartup).isInstanceOf(Exception.class);
            assertThat((Exception) duringStartup).hasStackTraceContaining("Guardrail 'outputCheck' is not running");
            assertThat(context.createProducerTemplate().requestBody("direct:agent", "hi", String.class))
                    .isEqualTo("guarded:answer");
        }
    }

    // starts the context, and calls the agent when the given route has started (before the routes after it)
    private static Object callWhenStarted(CamelContext context, String routeId) throws Exception {
        AtomicReference<Object> answer = new AtomicReference<>();
        context.getManagementStrategy().addEventNotifier(new EventNotifierSupport() {
            @Override
            public void notify(CamelEvent event) {
                if (event instanceof CamelEvent.RouteStartedEvent started
                        && routeId.equals(started.getRoute().getRouteId())) {
                    try {
                        answer.set(context.createProducerTemplate().requestBody("direct:agent", "hi"));
                    } catch (Exception e) {
                        answer.set(e);
                    }
                }
            }
        });
        context.start();
        return answer.get();
    }

    @Test
    void agentBeanIsRejected() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("myAgent", new AgentWithoutMemory(new AgentConfiguration().withChatModel(model())));
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:agent").to("langchain4j-agent:startup?agent=#myAgent&guardrailTags=support");
                }
            });
            assertThatThrownBy(context::start)
                    .hasStackTraceContaining(REJECTED);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "guardrailtags", "GUARDRAILTAGS", "guardrail-tags" })
    void agentBeanIsRejectedWhateverTheCaseOfTheOption(String option) throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("myAgent", new AgentWithoutMemory(new AgentConfiguration().withChatModel(model())));
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    // the option binding ignores the case and dashes of the key: the option is set on the endpoint
                    from("direct:agent").to("langchain4j-agent:startup?agent=#myAgent&" + option + "=support");
                }
            });
            assertThatThrownBy(context::start)
                    .hasStackTraceContaining(REJECTED);
        }
    }

    @Test
    void agentFactoryIsRejected() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("myFactory", agentFactory());
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:agent").to("langchain4j-agent:startup?agentFactory=#myFactory&guardrailTags=support");
                }
            });
            assertThatThrownBy(context::start)
                    .hasStackTraceContaining(REJECTED);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "%20", "%20,%20", ",," })
    void blankTagsFailStartup(String tags) throws Exception {
        try (CamelContext context = context(agentRoute(
                "langchain4j-agent:startup?agentConfiguration=#agentConfig&guardrailTags=" + tags))) {
            assertThatThrownBy(context::start)
                    .hasStackTraceContaining("guardrailTags of langchain4j-agent:startup is empty");
        }
    }

    @Test
    void placeholderResolvingToEmptyFailsStartup() throws Exception {
        try (CamelContext context = context(agentRoute(
                "langchain4j-agent:startup?agentConfiguration=#agentConfig&guardrailTags={{agent.tags}}"))) {
            context.getPropertiesComponent().addInitialProperty("agent.tags", "");
            assertThatThrownBy(context::start)
                    .hasStackTraceContaining("guardrailTags of langchain4j-agent:startup is empty");
        }
    }

    @Test
    void unsetTagsAttachNoGuardrail() throws Exception {
        try (CamelContext context = context(agentRoute("langchain4j-agent:startup?agentConfiguration=#agentConfig"))) {
            context.start();

            assertThat(context.createProducerTemplate().requestBody("direct:agent", "hi", String.class))
                    .isEqualTo("answer");
        }
    }

    @Test
    void missingGuardrailArtifactFailsStartup() throws Exception {
        try (CamelContext context = context(agentRoute())) {
            // as if camel-ai-guardrail, an optional dependency, were not on the classpath
            context.setClassResolver(new DefaultClassResolver(context) {
                @Override
                public Class<?> resolveClass(String name) {
                    return RouteGuardrailsSupport.REGISTRY_CLASS.equals(name) ? null : super.resolveClass(name);
                }
            });
            assertThatThrownBy(context::start)
                    .hasStackTraceContaining("guardrailTags requires camel-ai-guardrail on the classpath: add the"
                                             + " org.apache.camel:camel-ai-guardrail dependency");
        }
    }

    private static CamelContext context(RoutesBuilder... builders) throws Exception {
        CamelContext context = new DefaultCamelContext();
        context.getRegistry().bind("agentConfig", new AgentConfiguration().withChatModel(model()));
        for (RoutesBuilder builder : builders) {
            context.addRoutes(builder);
        }
        return context;
    }

    private static RoutesBuilder agentRoute() {
        return agentRoute(AGENT);
    }

    private static RoutesBuilder agentRoute(String uri) {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:agent").routeId("agent").to(uri);
            }
        };
    }

    private static RoutesBuilder guardrailRoute(String type) {
        return new RouteBuilder() {
            @Override
            public void configure() {
                if ("output".equals(type)) {
                    from("ai-guardrail:outputCheck?type=output&tags=support").routeId("outputCheck")
                            .setHeader(AiGuardrailConstants.OUTCOME, constant("rewrite"))
                            .setBody(simple("guarded:${body}"));
                } else {
                    from("ai-guardrail:inputCheck?type=input&tags=support").routeId("inputCheck")
                            .log("checked")
                            .setHeader(AiGuardrailConstants.OUTCOME, constant("success"));
                }
            }
        };
    }

    private static AgentFactory agentFactory() {
        return new AgentFactory() {
            private CamelContext camelContext;

            @Override
            public Agent createAgent(Exchange exchange) {
                return new AgentWithoutMemory(new AgentConfiguration().withChatModel(model()));
            }

            @Override
            public void setCamelContext(CamelContext camelContext) {
                this.camelContext = camelContext;
            }

            @Override
            public CamelContext getCamelContext() {
                return camelContext;
            }
        };
    }

    private static ChatModel model() {
        return new ChatModel() {
            @Override
            public ChatResponse doChat(ChatRequest request) {
                return ChatResponse.builder().aiMessage(AiMessage.from("answer")).build();
            }
        };
    }
}
