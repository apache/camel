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
package org.apache.camel.component.ai.guardrail;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.Registry;
import org.apache.camel.spi.UriParam;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * The {@code configuration} bean option, and every option of {@link AiGuardrailConfiguration} is combined by
 * {@link AiGuardrailConfiguration#overrideWith}, so that an option added later is not lost with a configuration bean.
 */
class AiGuardrailConfigurationTest extends CamelTestSupport {

    @Override
    protected void bindToRegistry(Registry registry) {
        AiGuardrailConfiguration shared = new AiGuardrailConfiguration();
        shared.setType(AiGuardrailType.output);
        shared.setTags("shared");
        shared.setTimeout(5000);
        shared.setConcurrency(2);
        registry.bind("sharedGuardrail", shared);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("ai-guardrail:from-bean?configuration=#sharedGuardrail").routeId("from-bean").log("x");
                // the options of the URI win over the bean, whatever their order
                from("ai-guardrail:overridden?tags=own&configuration=#sharedGuardrail&order=3").routeId("overridden")
                        .log("x");
            }
        };
    }

    @Test
    void configurationBean() {
        AiGuardrailConfiguration config = endpoint("from-bean").getConfiguration();
        assertThat(config.getType()).isEqualTo(AiGuardrailType.output);
        assertThat(config.getTags()).isEqualTo("shared");
        assertThat(config.getTimeout()).isEqualTo(5000);
        assertThat(config.getConcurrency()).isEqualTo(2);
        assertThat(config.getQueueCapacity()).isEqualTo(64);
        assertThat(config).isNotSameAs(context.getRegistry().lookupByName("sharedGuardrail"));
        assertThat(AiGuardrailRegistry.getOrCreate(context).getGuardrails(List.of("shared"), AiGuardrailType.output))
                .extracting(AiGuardrailSpec::getName).containsExactly("from-bean");
    }

    @Test
    void configurationOptionIsDeclaredAndTakesAnInstance() {
        assertThat(context.getCamelContextExtension().getEndpointUriFactory(AiGuardrail.SCHEME).propertyNames())
                .contains("configuration");
        // the endpoint DSL passes the bean itself
        AiGuardrailConfiguration bean = new AiGuardrailConfiguration();
        bean.setTimeout(1234);
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("configuration", bean);
        AiGuardrailEndpoint endpoint
                = (AiGuardrailEndpoint) context.getEndpoint("ai-guardrail:dsl?type=input&tags=dsl&order=7", parameters);
        assertThat(endpoint.getConfiguration().getTimeout()).isEqualTo(1234);
        assertThat(endpoint.getConfiguration().getOrder()).isEqualTo(7);
        assertThat(endpoint.getConfiguration()).isNotSameAs(bean);
    }

    @Test
    void uriOptionsWinOverTheBean() {
        AiGuardrailConfiguration config = endpoint("overridden").getConfiguration();
        assertThat(config.getType()).isEqualTo(AiGuardrailType.output);
        assertThat(config.getTags()).isEqualTo("own");
        assertThat(config.getOrder()).isEqualTo(3);
        assertThat(config.getTimeout()).isEqualTo(5000);
    }

    @Test
    void defaultsAreKept() {
        AiGuardrailConfiguration config = new AiGuardrailConfiguration();
        assertThat(config.getOrder()).isZero();
        assertThat(config.getTimeout()).isEqualTo(30000);
        assertThat(config.getConcurrency()).isEqualTo(4);
        assertThat(config.getQueueCapacity()).isEqualTo(64);
        assertThat(config.isImplicitSuccess()).isFalse();
    }

    @Test
    void componentDoesNotModifyASharedConfigurationBean() {
        AiGuardrailConfiguration shared = new AiGuardrailConfiguration();
        shared.setTimeout(5000);
        AiGuardrailComponent component = new AiGuardrailComponent(context);
        // an option set on the component before the bean is bound wins over the bean
        component.getConfiguration().setConcurrency(9);

        component.setConfiguration(shared);

        assertThat(component.getConfiguration()).isNotSameAs(shared);
        assertThat(component.getConfiguration().getConcurrency()).isEqualTo(9);
        assertThat(component.getConfiguration().getTimeout()).isEqualTo(5000);
        assertThat(shared.getConcurrency()).isEqualTo(4);
    }

    @Test
    void nullConfigurationChangesNothing() {
        AiGuardrailComponent component = new AiGuardrailComponent(context);
        component.getConfiguration().setConcurrency(9);
        AiGuardrailConfiguration before = component.getConfiguration();

        component.setConfiguration(null);

        assertThat(component.getConfiguration()).isSameAs(before);
        assertThat(component.getConfiguration().getConcurrency()).isEqualTo(9);
    }

    @Test
    void firstConfigurationBeanWins() {
        AiGuardrailConfiguration first = new AiGuardrailConfiguration();
        first.setTimeout(5000);
        AiGuardrailConfiguration second = new AiGuardrailConfiguration();
        second.setTimeout(7000);
        second.setOrder(3);
        AiGuardrailComponent component = new AiGuardrailComponent(context);

        component.setConfiguration(first);
        component.setConfiguration(second);

        assertThat(component.getConfiguration().getTimeout()).isEqualTo(5000);
        assertThat(component.getConfiguration().getOrder()).isEqualTo(3);
    }

    private AiGuardrailEndpoint endpoint(String routeId) {
        return (AiGuardrailEndpoint) context.getRoute(routeId).getEndpoint();
    }

    @Test
    void overrideWithCopiesEveryOption() throws Exception {
        AiGuardrailConfiguration other = new AiGuardrailConfiguration();
        for (Field field : options()) {
            set(other, field, valueFor(field));
        }

        AiGuardrailConfiguration config = new AiGuardrailConfiguration();
        config.overrideWith(other);

        for (Field field : options()) {
            assertThat(field.get(config))
                    .as("option %s is not copied by AiGuardrailConfiguration.overrideWith", field.getName())
                    .isEqualTo(field.get(other));
        }
    }

    @Test
    void overrideWithKeepsTheOptionsTheOtherDoesNotSet() throws Exception {
        AiGuardrailConfiguration config = new AiGuardrailConfiguration();
        for (Field field : options()) {
            set(config, field, valueFor(field));
        }
        AiGuardrailConfiguration before = config.copy();

        config.overrideWith(new AiGuardrailConfiguration());

        for (Field field : options()) {
            assertThat(field.get(config))
                    .as("option %s is cleared by an empty configuration in AiGuardrailConfiguration.overrideWith",
                            field.getName())
                    .isEqualTo(field.get(before));
        }
    }

    @Test
    void endpointStartsFromTheComponentConfiguration() {
        AiGuardrailComponent component = context.getComponent(AiGuardrail.SCHEME, AiGuardrailComponent.class);
        AiGuardrailConfiguration componentConfig = new AiGuardrailConfiguration();
        componentConfig.setTimeout(7000);
        componentConfig.setImplicitSuccess(true);
        component.setConfiguration(componentConfig);

        AiGuardrailConfiguration config = ((AiGuardrailEndpoint) context
                .getEndpoint("ai-guardrail:from-component?type=input&tags=component")).getConfiguration();

        assertThat(config.getTimeout()).isEqualTo(7000);
        assertThat(config.isImplicitSuccess()).isTrue();
        assertThat(config.getConcurrency()).isEqualTo(4);
    }

    @Test
    void beanWinsOverTheComponentAlsoWithADefaultValue() {
        AiGuardrailComponent component = context.getComponent(AiGuardrail.SCHEME, AiGuardrailComponent.class);
        AiGuardrailConfiguration componentConfig = new AiGuardrailConfiguration();
        componentConfig.setImplicitSuccess(true);
        componentConfig.setOrder(5);
        componentConfig.setTimeout(7000);
        component.setConfiguration(componentConfig);
        // the bean switches implicitSuccess and order back to their defaults
        AiGuardrailConfiguration bean = new AiGuardrailConfiguration();
        bean.setImplicitSuccess(false);
        bean.setOrder(0);
        bean.setConcurrency(2);
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("configuration", bean);

        AiGuardrailConfiguration config = ((AiGuardrailEndpoint) context
                .getEndpoint("ai-guardrail:bean-over-component?type=input&tags=merge", parameters)).getConfiguration();

        assertThat(config.isImplicitSuccess()).isFalse();
        assertThat(config.getOrder()).isZero();
        assertThat(config.getConcurrency()).isEqualTo(2);
        assertThat(config.getTimeout()).isEqualTo(7000);
    }

    // the options: the @UriParam fields
    private static Field[] options() {
        return Arrays.stream(AiGuardrailConfiguration.class.getDeclaredFields())
                .filter(f -> f.isAnnotationPresent(UriParam.class))
                .peek(f -> f.setAccessible(true))
                .toArray(Field[]::new);
    }

    // sets an option with its setter, as the configurer does
    private static void set(AiGuardrailConfiguration config, Field field, Object value) throws Exception {
        String name = field.getName();
        Method setter = AiGuardrailConfiguration.class.getMethod(
                "set" + Character.toUpperCase(name.charAt(0)) + name.substring(1), field.getType());
        setter.invoke(config, value);
    }

    private static Object valueFor(Field field) {
        Class<?> type = field.getType();
        if (type == String.class) {
            return "value-of-" + field.getName();
        } else if (type == boolean.class) {
            return true;
        } else if (type == int.class) {
            return 7;
        } else if (type == long.class) {
            return 7L;
        } else if (type == AiGuardrailType.class) {
            return AiGuardrailType.output;
        }
        return fail("no test value for option %s of type %s: add one here", field.getName(), type.getName());
    }
}
