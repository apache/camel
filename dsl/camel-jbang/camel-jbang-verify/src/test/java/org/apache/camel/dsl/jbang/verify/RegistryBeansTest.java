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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.dsl.jbang.verify.RegistryBeans.Imports;
import org.apache.camel.dsl.jbang.verify.RegistryBeans.Known;
import org.apache.camel.dsl.jbang.verify.RegistryBeans.Verdict;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The beans that Camel may apply to every route ({@link RegistryBeans}): a bean leaves the routes checked only when
 * verify can tell its class, and the class is known not to be one.
 */
class RegistryBeansTest {

    private static final String SOURCE = "its @BindToRegistry method";
    private static final String INTERCEPT = "org.apache.camel.spi.InterceptStrategy";
    private static final String SERVICE = "org.apache.camel.Service";

    /** The classes, rather than interfaces, of the class path below. */
    private static final Set<String> CLASSES = Set.of(
            "java.lang.Object", "java.lang.String", "org.apache.camel.processor.InterceptSendToEndpointCallback",
            "org.apache.camel.model.ModelLifecycleStrategySupport",
            "org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository",
            "org.apache.camel.support.service.ServiceSupport");

    /** The classes on the class path, as the CLI would find them: the class, then its supertypes. */
    private static final Map<String, Known> CLASS_PATH = Map.ofEntries(
            known(false, INTERCEPT),
            known(false, "org.apache.camel.spi.EndpointStrategy"),
            known(false, "org.apache.camel.processor.InterceptSendToEndpointCallback", "java.lang.Object",
                    "org.apache.camel.spi.EndpointStrategy"),
            known(false, "org.apache.camel.model.ModelLifecycleStrategySupport", "java.lang.Object",
                    "org.apache.camel.model.ModelLifecycleStrategy"),
            known(false, "org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository",
                    "org.apache.camel.support.service.ServiceSupport", "org.apache.camel.spi.IdempotentRepository",
                    SERVICE),
            known(false, "org.apache.camel.spi.DataFormat", SERVICE),
            known(false, "org.apache.camel.Processor"),
            known(true, "java.lang.String", "java.lang.Object", "java.lang.CharSequence"),
            known(false, "java.lang.Runnable"),
            known(false, "java.io.Serializable"),
            known(false, "org.apache.camel.spi.ExecutorServiceManager$ThreadFactoryListener"));

    private final RegistryBeans registry = new RegistryBeans(CLASS_PATH::get);

    /** A class on the class path, by its name: the class, then its supertypes. */
    private static Map.Entry<String, Known> known(boolean exact, String... types) {
        Set<String> interfaces = new LinkedHashSet<>(Arrays.asList(types));
        interfaces.removeAll(CLASSES);
        return Map.entry(types[0], new Known(List.of(types), interfaces, exact));
    }

    private Verdict bean(String created, String declared, boolean named) {
        return registry.bean("audit", SOURCE, created, declared, null, Imports.NONE, named);
    }

    @Test
    void aBeanOfATypeOfTheListIsALimitByItsClassOrItsDeclaredType() {
        // a lambda: the declaration shows no class, its declared type is one
        assertThat(bean(null, INTERCEPT, false)).isEqualTo(new Verdict(
                "bean audit, from its @BindToRegistry method, is an InterceptStrategy, which Camel takes from the"
                                                                       + " registry by its type and applies to every route: it wraps every step of every route, and can skip,"
                                                                       + " repeat or replace it, so a message can be dropped, redirected or sent twice",
                null));
        // a class of Camel is judged by its supertypes, not by its name
        assertThat(bean("org.apache.camel.processor.InterceptSendToEndpointCallback", null, false).rule()).isEqualTo(
                "bean audit, from its @BindToRegistry method, is an EndpointStrategy (InterceptSendToEndpointCallback),"
                                                                                                                     + " which Camel takes from the registry by its type and applies to every route: it can replace any"
                                                                                                                     + " endpoint that the routes use, so a send can be skipped or redirected");
        // a nested type, as the source writes it
        assertThat(bean(null, "org.apache.camel.spi.ExecutorServiceManager.ThreadFactoryListener", false).rule())
                .contains("is a ThreadFactoryListener, which Camel takes");
        // a class that verify cannot find, named as one of the list
        assertThat(bean("com.acme.AuditInterceptStrategy", "Object", false).rule())
                .startsWith("bean audit, from its @BindToRegistry method, is an InterceptStrategy"
                            + " (AuditInterceptStrategy), which Camel takes");
        // a step that names it does not change that
        assertThat(bean(null, INTERCEPT, true).rule()).isNotNull();
    }

    @Test
    void anotherTypeOfCamelIsALimit() {
        assertThat(bean("org.apache.camel.spi.DataFormat", null, false).rule()).isEqualTo(
                "bean audit, from its @BindToRegistry method, is a DataFormat, a type of Camel that verify does not know"
                                                                                          + " to leave the messages alone: Camel takes some beans of the registry by their type and applies them"
                                                                                          + " to every route, such as an InterceptStrategy, an EventNotifier or a LogListener, which can stop,"
                                                                                          + " skip, repeat or redirect a message");
    }

    @Test
    void aBeanWhoseClassVerifyCannotTellIsALimitUnlessAStepNamesIt() {
        // a class of the project that is not in the files given, declared with a type that any bean may have
        for (String declared : Arrays.asList(
                "org.apache.camel.Processor", "java.lang.Runnable", "Object", "org.apache.camel.spi.RoutePolicy", null)) {
            assertThat(bean("com.acme.Hook", declared, false)).as(declared).isEqualTo(new Verdict(
                    "bean audit, from its @BindToRegistry method, is of a class that verify cannot read (Hook), and no"
                                                                                                  + " step names it: Camel takes some beans of the registry by their type and applies them to every"
                                                                                                  + " route, such as an InterceptStrategy, an EventNotifier or a LogListener, which can stop, skip,"
                                                                                                  + " repeat or redirect a message",
                    null));
        }
        // the declaration does not show the class
        assertThat(bean(null, "org.apache.camel.Processor", false).rule()).startsWith(
                "bean audit, from its @BindToRegistry method, gives no class that verify can read (the source does not"
                                                                                      + " show it), and no step names it");
        assertThat(registry.bean("audit", "its bean element", null, "java.lang.String", "it is made by its factoryMethod",
                Imports.NONE, false).rule())
                .startsWith("bean audit, from its bean element, gives no class that verify can read (it is made by its"
                            + " factoryMethod), and no step names it");
        // a step that names it takes it as what it uses
        assertThat(bean("com.acme.Hook", "org.apache.camel.Processor", true)).isEqualTo(new Verdict(
                null, "bean audit, from its @BindToRegistry method, is of a class that verify cannot read (Hook), and is"
                      + " taken to act on messages only at the steps that name it, not on every route, as an"
                      + " InterceptStrategy or an EventNotifier would"));
        // another type of Camel, named by a step
        assertThat(bean("org.apache.camel.spi.DataFormat", null, true)).isEqualTo(new Verdict(
                null, "bean audit, from its @BindToRegistry method, is a DataFormat, and is taken to act on messages only"
                      + " at the steps that name it, not on every route, as an InterceptStrategy or an EventNotifier"
                      + " would"));
        // a data source of a library
        Imports sql = new Imports("routes", Map.of("DataSource", "javax.sql.DataSource"), List.of());
        assertThat(registry.bean("ds", SOURCE, null, "DataSource", null, sql, false).assumption()).isEqualTo(
                "bean ds, from its @BindToRegistry method, gives no class that verify can read (the source does not show"
                                                                                                             + " it), and is taken to be only a DataSource, which acts on no message, not on every route, as"
                                                                                                             + " an InterceptStrategy or an EventNotifier would");
    }

    @Test
    void aBeanOfAClassKnownNotToActOnMessagesLeavesTheRoutesChecked() {
        Verdict none = new Verdict(null, null);
        // a repository class, on the class path or modelled by verify
        assertThat(bean("org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository", "Object", false))
                .isEqualTo(none);
        assertThat(bean("org.apache.camel.processor.idempotent.jpa.JpaMessageIdRepository", null, false))
                .isEqualTo(none);
        assertThat(bean("MemoryIdempotentRepository", null, false)).isEqualTo(none);
        // a final class, a primitive or an array, when the declaration shows no class
        for (String declared : List.of("String", "java.lang.String", "int", "String[]")) {
            assertThat(bean(null, declared, false)).as(declared).isEqualTo(none);
        }
        // a plain class of the sources given
        registry.add("package routes;\n\npublic class Keys {\n}\n");
        Imports routes = new Imports("routes", Map.of(), List.of());
        assertThat(registry.bean("keys", SOURCE, "Keys", "Object", null, routes, false)).isEqualTo(none);
    }

    @Test
    void theClassesOfASourceAreReadByWhatTheyExtendOrImplement() {
        String source = """
                package routes;

                import org.apache.camel.builder.RouteBuilder;
                import org.apache.camel.spi.InterceptStrategy;
                import org.apache.camel.model.*;

                public class R extends RouteBuilder {

                    // class Fake implements InterceptStrategy, in a comment
                    static class Audit implements org.apache.camel.Processor, InterceptStrategy {
                    }

                    static final class Models extends ModelLifecycleStrategySupport {
                        String text = "class X implements InterceptStrategy {";
                    }

                    static class Holder<T extends InterceptStrategy> implements java.util.function.Supplier<T> {
                    }

                    record Pair(String a, String b) implements java.io.Serializable {
                    }

                    interface MyHook extends InterceptStrategy {
                    }

                    static class Child extends Models {
                    }

                    static class Format implements org.apache.camel.spi.DataFormat {
                    }

                    public void configure() {
                    }
                }
                """;
        registry.add(source);
        List<String> classes = new ArrayList<>(registry.classes(source, false));
        assertThat(classes).hasSize(5);
        assertThat(classes.get(0)).isEqualTo(
                "Audit, when it is a bean, is an InterceptStrategy, which Camel takes from the registry by its type and"
                                             + " applies to every route: it wraps every step of every route, and can skip, repeat or replace it, so"
                                             + " a message can be dropped, redirected or sent twice");
        assertThat(classes.get(1)).startsWith("Models, when it is a bean, is a ModelLifecycleStrategy, which Camel takes");
        assertThat(classes.get(2)).startsWith("MyHook, when it is a bean, is an InterceptStrategy, which Camel takes");
        assertThat(classes.get(3)).startsWith("Child, when it is a bean, is a ModelLifecycleStrategy, which Camel");
        assertThat(classes.get(4)).startsWith("Format, when it is a bean, is a DataFormat, a type of Camel that verify");
        // a bean of a class of the source, or declared with an interface of the source, is judged by it
        Imports imports = RegistryBeans.imports(source);
        assertThat(registry.bean("audit", SOURCE, null, "MyHook", null, imports, false).rule())
                .startsWith("bean audit, from its @BindToRegistry method, is an InterceptStrategy (MyHook)");
        assertThat(registry.bean("pair", SOURCE, "Pair", "Object", null, imports, false)).isEqualTo(new Verdict(null, null));
        // a route builder is one only where it is not read as routes
        String builder = "import org.apache.camel.builder.RouteBuilder;\n\npublic class R extends RouteBuilder {\n}\n";
        RegistryBeans other = new RegistryBeans(
                name -> name.equals("org.apache.camel.builder.RouteBuilder")
                        ? new Known(
                                List.of(name, "org.apache.camel.RoutesBuilder"), Set.of("org.apache.camel.RoutesBuilder"),
                                false)
                        : null);
        other.add(builder);
        assertThat(other.classes(builder, false)).isEmpty();
        assertThat(other.classes(builder, true)).containsExactly(
                "R, when it is a bean, is a RouteBuilder, which Camel takes from the registry by its type and applies"
                                                                 + " to every route: it adds routes or route configurations that verify does not read");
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

                    @BindToRegistry
                    private final Object other = Audit.create();
                }
                """;
        assertThat(BeanReader.readJava(source)).containsExactly(
                new DeclaredBean("audit", "Audit", SOURCE),
                new DeclaredBean("lambda", "org.apache.camel.spi.InterceptStrategy", SOURCE),
                new DeclaredBean("field", "Audit", "its @BindToRegistry field"),
                new DeclaredBean("other", "Object", "its @BindToRegistry field"));
        assertThat(BeanReader.readJavaDeclared(source)).containsExactly(
                new DeclaredBean("audit", "org.apache.camel.spi.InterceptStrategy", SOURCE),
                new DeclaredBean("lambda", "org.apache.camel.spi.InterceptStrategy", SOURCE),
                new DeclaredBean("field", "Object", "its @BindToRegistry field"),
                new DeclaredBean("other", "Object", "its @BindToRegistry field"));
        assertThat(BeanReader.readJavaCreated(source)).containsExactly(
                new DeclaredBean("audit", "Audit", SOURCE),
                new DeclaredBean("lambda", null, SOURCE),
                new DeclaredBean("field", "Audit", "its @BindToRegistry field"),
                new DeclaredBean("other", null, "its @BindToRegistry field"));
    }
}
