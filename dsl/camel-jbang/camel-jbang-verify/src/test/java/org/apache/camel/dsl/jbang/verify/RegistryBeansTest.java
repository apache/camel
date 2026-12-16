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
package org.apache.camel.dsl.jbang.verify;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The beans that Camel takes from the registry for every route ({@link RegistryBeans}): by the name of their class or
 * of their declared type, and the classes of a source that extend or implement one.
 */
class RegistryBeansTest {

    private static final String SOURCE = "its @BindToRegistry method";

    @Test
    void aClassIsOfTheTypeItIsNamedAs() {
        assertThat(RegistryBeans.typeOf("org.apache.camel.spi.InterceptStrategy")).isEqualTo("InterceptStrategy");
        assertThat(RegistryBeans.typeOf("com.acme.AuditInterceptStrategy")).isEqualTo("InterceptStrategy");
        assertThat(RegistryBeans.typeOf("com.acme.Hooks$AuditEventNotifier")).isEqualTo("EventNotifier");
        assertThat(RegistryBeans.typeOf("org.apache.camel.impl.engine.DefaultShutdownStrategy"))
                .isEqualTo("ShutdownStrategy");
        // the longest name it ends with
        assertThat(RegistryBeans.typeOf("RouteBuilderLifecycleStrategy")).isEqualTo("RouteBuilderLifecycleStrategy");
        assertThat(RegistryBeans.typeOf("ModelLifecycleStrategy")).isEqualTo("ModelLifecycleStrategy");
        assertThat(RegistryBeans.typeOf("org.apache.camel.builder.endpoint.EndpointRouteBuilder"))
                .isEqualTo("RouteBuilder");
        // a base class of Camel, whose name does not end with the type
        assertThat(RegistryBeans.typeOf("org.apache.camel.support.EventNotifierSupport")).isEqualTo("EventNotifier");
        assertThat(RegistryBeans.typeOf("LifecycleStrategySupport")).isEqualTo("LifecycleStrategy");
        // none of them
        assertThat(RegistryBeans.typeOf("org.apache.camel.spi.RoutePolicy")).isNull();
        assertThat(RegistryBeans.typeOf("org.apache.camel.spi.TypeConverters")).isNull();
        assertThat(RegistryBeans.typeOf("org.apache.camel.spi.LogListener")).isNull();
        assertThat(RegistryBeans.typeOf("java.util.List<InterceptStrategy>")).isNull();
        assertThat(RegistryBeans.typeOf(null)).isNull();
    }

    @Test
    void aBeanOfATypeOfTheListIsARuleByItsClassOrItsDeclaredType() {
        DeclaredBean lambda = new DeclaredBean("audit", "org.apache.camel.spi.InterceptStrategy", SOURCE);
        assertThat(RegistryBeans.rule(lambda, "org.apache.camel.spi.InterceptStrategy")).isEqualTo(
                "bean audit, from its @BindToRegistry method, is an InterceptStrategy, which Camel takes from the"
                                                                                                   + " registry for every route: it wraps every step of every route, and may skip, repeat or replace"
                                                                                                   + " it, which the models do not have");
        // a method that returns new Audit() of a class the model does not know, declared as a RoutePolicyFactory
        DeclaredBean audit = new DeclaredBean("audit", "com.acme.Audit", SOURCE);
        assertThat(RegistryBeans.rule(audit, "org.apache.camel.spi.RoutePolicyFactory"))
                .startsWith("bean audit, from its @BindToRegistry method, is a RoutePolicyFactory, which Camel");
        assertThat(RegistryBeans.assumption(audit, "org.apache.camel.spi.RoutePolicyFactory")).isNull();
        DeclaredBean named = BeanReader.xmlBean("audit", "com.acme.AuditInterceptStrategy");
        assertThat(RegistryBeans.rule(named, null))
                .startsWith("bean audit, from its bean element, is an InterceptStrategy (AuditInterceptStrategy), which");
    }

    @Test
    void aBeanWhoseClassVerifyDoesNotKnowIsAnAssumption() {
        DeclaredBean audit = new DeclaredBean("audit", "com.acme.Audit", SOURCE);
        assertThat(RegistryBeans.rule(audit, "com.acme.Audit")).isNull();
        assertThat(RegistryBeans.assumption(audit, "com.acme.Audit")).isEqualTo(
                "bean audit, from its @BindToRegistry method, is of a class the model does not know (Audit) and is taken"
                                                                                + " not to be of a type that Camel takes from the registry for every route, such as an"
                                                                                + " InterceptStrategy, a RoutePolicyFactory or an EventNotifier");
        assertThat(RegistryBeans.assumption(BeanReader.xmlBean("script", null), null))
                .startsWith("bean script, from its bean element, gives no class and is taken not to be");
        // a type that any bean has says nothing
        assertThat(RegistryBeans.assumption(new DeclaredBean("any", "Object", SOURCE), "Object")).isNotNull();
        assertThat(RegistryBeans.assumption(
                new DeclaredBean("service", "org.apache.camel.Service", SOURCE), "org.apache.camel.Service")).isNotNull();
        // a class of Camel, of the JDK or of Jakarta EE is judged by its name
        for (String type : List.of(
                "org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository", "String", "int",
                "java.util.List<String>", "jakarta.persistence.EntityManagerFactory", "String[]",
                "MemoryIdempotentRepository", "org.apache.camel.spi.RoutePolicy")) {
            assertThat(RegistryBeans.assumption(new DeclaredBean("b", type, SOURCE), type)).as(type).isNull();
        }
        // new MemoryIdempotentRepository() returned as an Object: the class is known
        assertThat(RegistryBeans.assumption(new DeclaredBean(
                "keys", "org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository", SOURCE), "Object"))
                .isNull();
    }

    @Test
    void theClassesOfASourceAreReadByWhatTheyExtendOrImplement() {
        String source = """
                import org.apache.camel.builder.RouteBuilder;
                import org.apache.camel.spi.InterceptStrategy;
                import org.apache.camel.support.EventNotifierSupport;

                public class R extends RouteBuilder {

                    // class Fake implements InterceptStrategy, in a comment
                    static class Audit implements org.apache.camel.Processor, InterceptStrategy {
                    }

                    static final class Events extends EventNotifierSupport {
                        String text = "class X implements InterceptStrategy {";
                    }

                    static class Holder<T extends InterceptStrategy> implements java.util.function.Supplier<T> {
                    }

                    record Pair(String a, String b) implements java.io.Serializable {
                    }

                    public void configure() {
                    }
                }
                """;
        assertThat(RegistryBeans.classes(source, false)).containsExactly(
                "Audit is an InterceptStrategy, which Camel takes from the registry for every route when it is a bean:"
                                                                         + " it wraps every step of every route, and may skip, repeat or replace it, which the"
                                                                         + " models do not have",
                "Events is an EventNotifier, which Camel takes from the registry for every route when it is a bean: it"
                                                                                                  + " is told of every exchange and route event, and may act on them, which the models do not have");
        // a route builder is one only where it is not read as routes
        assertThat(RegistryBeans.classes("public class R extends RouteBuilder {\n}\n", false)).isEmpty();
        assertThat(RegistryBeans.classes("public class R extends RouteBuilder {\n}\n", true))
                .containsExactly("R is a RouteBuilder, which Camel takes from the registry for every route when it is a"
                                 + " bean: it adds routes or route configurations that verify does not read, which the"
                                 + " models do not have");
    }

    @Test
    void readsTheDeclaredTypesOfTheBeans() {
        String source = """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.spi.InterceptStrategy;

                public class R extends RouteBuilder {

                    @BindToRegistry
                    public InterceptStrategy audit() {
                        return new Audit();
                    }

                    @BindToRegistry
                    public InterceptStrategy lambda() {
                        return (context, definition, target, next) -> target;
                    }

                    @BindToRegistry
                    private final Object field = new Audit();
                }
                """;
        assertThat(BeanReader.readJava(source)).containsExactly(
                new DeclaredBean("audit", "Audit", SOURCE),
                new DeclaredBean("lambda", "org.apache.camel.spi.InterceptStrategy", SOURCE),
                new DeclaredBean("field", "Audit", "its @BindToRegistry field"));
        assertThat(BeanReader.readJavaDeclared(source)).containsExactly(
                new DeclaredBean("audit", "org.apache.camel.spi.InterceptStrategy", SOURCE),
                new DeclaredBean("lambda", "org.apache.camel.spi.InterceptStrategy", SOURCE),
                new DeclaredBean("field", "Object", "its @BindToRegistry field"));
    }
}
