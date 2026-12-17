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
import org.apache.camel.dsl.jbang.verify.RegistryBeans.RegistryBean;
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
            "org.apache.camel.support.service.ServiceSupport", "org.apache.camel.throttling.ThrottlingInflightRoutePolicy",
            "org.apache.camel.support.RoutePolicySupport", "org.apache.camel.processor.StopProcessor",
            "org.apache.camel.support.DefaultHeaderFilterStrategy", "java.util.concurrent.atomic.AtomicLong",
            "java.lang.Number");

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
            known(false, "org.apache.camel.spi.ExecutorServiceManager$ThreadFactoryListener"),
            known(false, "org.apache.camel.CamelContextAware", "org.apache.camel.spi.HasCamelContext"),
            known(false, "org.apache.camel.throttling.ThrottlingInflightRoutePolicy",
                    "org.apache.camel.support.RoutePolicySupport", "org.apache.camel.support.service.ServiceSupport",
                    "org.apache.camel.spi.RoutePolicy", SERVICE, "org.apache.camel.CamelContextAware",
                    "org.apache.camel.spi.HasCamelContext"),
            known(false, "org.apache.camel.processor.StopProcessor", "java.lang.Object", "org.apache.camel.Processor",
                    "org.apache.camel.spi.IdAware", "org.apache.camel.spi.RouteIdAware", "org.apache.camel.spi.StepIdAware",
                    "org.apache.camel.DisabledAware"),
            known(false, "org.apache.camel.support.DefaultHeaderFilterStrategy", "java.lang.Object",
                    "org.apache.camel.spi.HeaderFilterStrategy"),
            known(false, "java.util.concurrent.atomic.AtomicLong", "java.lang.Number", "java.io.Serializable"));

    /** What a bean whose code can get the CamelContext can do, as the limits say it. */
    private static final String REACHES = "with the CamelContext, code can add an InterceptStrategy, an EventNotifier or"
                                          + " a route as Camel binds or starts the bean, which can stop, skip, repeat or"
                                          + " redirect a message";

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

    /** A bean audit declared as an Object, with what its declaration runs. */
    private Verdict coded(String created, Imports imports, boolean named, BeanReader.Code code, String file) {
        BeanReader.JavaBean java = new BeanReader.JavaBean(
                new DeclaredBean("audit", created != null ? created : "Object", SOURCE), created, "Object", code);
        return registry.bean(new RegistryBean(java, null, imports, file), named);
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
                      + " InterceptStrategy or an EventNotifier would, and to leave the CamelContext alone"));
        // another type of Camel, named by a step
        assertThat(bean("org.apache.camel.spi.DataFormat", null, true)).isEqualTo(new Verdict(
                null, "bean audit, from its @BindToRegistry method, is a DataFormat, and is taken to act on messages only"
                      + " at the steps that name it, not on every route, as an InterceptStrategy or an EventNotifier"
                      + " would, and to leave the CamelContext alone"));
        // a data source of a library
        Imports sql = new Imports("routes", Map.of("DataSource", "javax.sql.DataSource"), List.of());
        assertThat(registry.bean("ds", SOURCE, null, "DataSource", null, sql, false).assumption()).isEqualTo(
                "bean ds, from its @BindToRegistry method, gives no class that verify can read (the source does not show"
                                                                                                             + " it), and is taken to be only a DataSource, which acts on no message, not on every route, as"
                                                                                                             + " an InterceptStrategy or an EventNotifier would, and to leave the CamelContext alone");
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

    @Test
    void aClassOfTheFilesWhoseCodeCanGetTheCamelContextIsALimit() {
        String source = """
                package routes;

                import org.apache.camel.BeanInject;
                import org.apache.camel.CamelContext;
                import org.apache.camel.CamelContextAware;
                import org.apache.camel.throttling.ThrottlingInflightRoutePolicy;

                public class Hooks {

                    public static class Aware implements CamelContextAware {
                        private CamelContext context;

                        public CamelContext getCamelContext() {
                            return context;
                        }

                        public void setCamelContext(CamelContext context) {
                            this.context = context;
                            context.getCamelContextExtension().addInterceptStrategy((c, d, target, next) -> e -> { });
                        }
                    }

                    public static class Injected {
                        @BeanInject
                        Object context;

                        public void init() {
                        }
                    }

                    public static class Policy extends ThrottlingInflightRoutePolicy {
                    }

                    public static class Caller {
                        void go() {
                            new Helper().install(null);
                        }
                    }

                    static class Helper {
                        void install(org.apache.camel.Exchange exchange) {
                            exchange.getContext();
                        }
                    }

                    public static class Plain {
                        // the CamelContext in a comment, or in "a CamelContext" string, is no code
                        String value;

                        public void init() {
                            value = "init";
                        }
                    }
                }
                """;
        registry.add(source);
        Imports imports = RegistryBeans.imports(source);
        // CamelContextAware, by its code, or by a class of Camel that it extends
        assertThat(registry.bean("audit", SOURCE, "Aware", "Object", null, imports, false)).isEqualTo(new Verdict(
                "bean audit, from its @BindToRegistry method, is of Aware, a class of the files given whose code can get"
                                                                                                                  + " the CamelContext (CamelContext): "
                                                                                                                  + REACHES,
                null));
        assertThat(registry.bean("audit", SOURCE, "Policy", "Object", null, imports, false).rule()).isEqualTo(
                "bean audit, from its @BindToRegistry method, is of Policy, a class of the files given that is"
                                                                                                              + " CamelContextAware (ThrottlingInflightRoutePolicy), so Camel gives it the CamelContext as it"
                                                                                                              + " binds it: "
                                                                                                              + REACHES);
        // a bean that Camel injects, or the code of another class of the files that it calls
        assertThat(registry.bean("audit", SOURCE, "Injected", "Object", null, imports, false).rule())
                .contains(
                        "is of Injected, a class of the files given whose code can get the CamelContext (@BeanInject Object context)");
        assertThat(registry.bean("audit", SOURCE, "Hooks.Caller", "Object", null, imports, false).rule())
                .contains("is of Caller, a class of the files given whose code can get the CamelContext (getContext)");
        // a step that names it does not change that
        assertThat(registry.bean("audit", SOURCE, "Aware", "Object", null, imports, true).rule()).isNotNull();
        // a class of Camel that is CamelContextAware runs only the code of Camel with it
        assertThat(bean("org.apache.camel.throttling.ThrottlingInflightRoutePolicy", "Object", false))
                .isEqualTo(new Verdict(null, null));
        assertThat(registry.bean("audit", SOURCE, "Plain", "Object", null, imports, false))
                .isEqualTo(new Verdict(null, null));
    }

    @Test
    void aBeanWhoseDeclarationRunsCodeIsALimitUnlessItsClassIsKnown() {
        String source = """
                package routes;

                public class Hooks {

                    public static class Plain {
                        String value;

                        public void init() {
                            value = "init";
                        }
                    }
                }
                """;
        registry.add(source);
        Imports imports = RegistryBeans.imports(source);
        String init = "has an initMethod (init) that Camel runs as it binds it";
        // a class that verify cannot read, or no class at all
        assertThat(coded("com.acme.Hook", imports, true, new BeanReader.Code("audit", init, null, null, null), null))
                .isEqualTo(new Verdict(
                        "bean audit, from its @BindToRegistry method, has an initMethod (init) that Camel runs as it"
                                       + " binds it, and is of a class that verify cannot read (Hook): " + REACHES,
                        null));
        assertThat(registry.bean(new RegistryBean(
                new BeanReader.JavaBean(
                        new DeclaredBean("audit", "java.lang.Object", "its bean element"), null, "java.lang.Object",
                        new BeanReader.Code("audit", init, null, null, null)),
                "it is made by its builderClass", Imports.NONE, null), true).rule())
                .startsWith("bean audit, from its bean element, has an initMethod (init) that Camel runs as it binds it,"
                            + " and gives no class that verify can read (it is made by its builderClass): ");
        // code that makes the bean with the CamelContext, whatever the class
        assertThat(
                coded("Plain", imports, true, new BeanReader.Code("audit", null, "CamelContext", null, null), null))
                .isEqualTo(new Verdict(
                        "bean audit, from its @BindToRegistry method, is made by code that gets the CamelContext"
                                       + " (CamelContext): " + REACHES,
                        null));
        // a parameter that Camel fills with the CamelContext: an Object, a type variable, or any bean by its name
        assertThat(coded("Plain", imports, true, new BeanReader.Code("audit", null, null, "String name, Object o", null), null))
                .isEqualTo(new Verdict(
                        "bean audit, from its @BindToRegistry method, is made by a method whose parameter (Object o)"
                                       + " Camel can fill with the CamelContext, its registry or its type converter: "
                                       + REACHES,
                        null));
        for (String parameters : List.of(
                "final java.lang.Object o", "@BeanInject(audit) Plain p", "AutoCloseable c",
                "org.apache.camel.model.Model m", "org.apache.camel.throttling.ThrottlingInflightRoutePolicy p")) {
            assertThat(coded("Plain", imports, false, new BeanReader.Code("audit", null, null, parameters, null), null).rule())
                    .as(parameters).contains("is made by a method whose parameter");
        }
        // a parameter whose type is a type variable, whatever its name or bound
        assertThat(coded("Plain", imports, false, new BeanReader.Code("audit", null, null, "Ctx context", "Ctx context"), null)
                .rule()).contains("is made by a method whose parameter (Ctx context)");
        // a bean of the registry of another type, or a value of the configuration
        for (String parameters : List.of(
                "jakarta.persistence.EntityManagerFactory emf", "java.util.List<Object> all", "Object[] all",
                "@PropertyInject(timeout) Object timeout", "int n")) {
            assertThat(coded("Plain", imports, false, new BeanReader.Code("audit", null, null, parameters, null), null))
                    .as(parameters).isEqualTo(new Verdict(null, null));
        }
        // a class of the files whose code cannot get the CamelContext, or a class of the class path
        assertThat(coded("Plain", imports, false, new BeanReader.Code("audit", init, null, null, null), null))
                .isEqualTo(new Verdict(null, null));
        assertThat(registry.bean(new RegistryBean(
                new BeanReader.JavaBean(
                        new DeclaredBean("audit", "java.util.concurrent.atomic.AtomicLong", "its bean element"),
                        "java.util.concurrent.atomic.AtomicLong", "java.util.concurrent.atomic.AtomicLong",
                        new BeanReader.Code(
                                "audit", "has an initMethod (incrementAndGet) that Camel runs as it binds it", null, null,
                                null)),
                null, Imports.NONE, null), false))
                .isEqualTo(new Verdict(null, null));
    }

    @Test
    void aClassOfTheFilesIsTheOneThatJavaTakesForTheName() {
        registry.add("""
                package other;

                public class R2 {
                    public static class Audit implements org.apache.camel.spi.InterceptStrategy {
                    }

                    public static class Plain {
                    }
                }
                """);
        String cannot = "bean audit, from its @BindToRegistry method, is of a class that verify cannot read (Audit), and"
                        + " no step names it: ";
        // another package: the class of an import on demand that is not given, not the class of another file
        Imports acme = RegistryBeans.imports("import com.acme.*;\n\npublic class R {\n}\n");
        assertThat(registry.bean("audit", SOURCE, "Audit", "Object", null, acme, false).rule()).startsWith(cannot);
        // the same package, its outer class imported, or the full name
        assertThat(registry.bean("audit", SOURCE, "R2.Audit", "Object", null,
                RegistryBeans.imports("package other;\n\nclass R {\n}\n"), false).rule())
                .startsWith("bean audit, from its @BindToRegistry method, is an InterceptStrategy (Audit)");
        assertThat(registry.bean("audit", SOURCE, "R2.Audit", "Object", null,
                RegistryBeans.imports("import other.R2;\n\nclass R {\n}\n"), false).rule())
                .startsWith("bean audit, from its @BindToRegistry method, is an InterceptStrategy (Audit)");
        assertThat(registry.bean("audit", SOURCE, "other.R2$Audit", null, null, Imports.NONE, false).rule())
                .startsWith("bean audit, from its @BindToRegistry method, is an InterceptStrategy");
        // a nested class by its simple name only in its own source
        assertThat(registry.bean("audit", SOURCE, "Audit", "Object", null,
                RegistryBeans.imports("package other;\n\nclass R {\n}\n"), false).rule()).startsWith(cannot);
        // an import on demand may give a class of the same package that is not given
        assertThat(registry.bean("plain", SOURCE, "R2.Plain", "Object", null,
                RegistryBeans.imports("package routes;\n\nimport other.*;\n\nclass R {\n}\n"), false).rule())
                .startsWith("bean plain, from its @BindToRegistry method, is of a class that verify cannot read (Plain)");
        assertThat(registry.bean("plain", SOURCE, "R2.Plain", "Object", null,
                RegistryBeans.imports("package other;\n\nclass R {\n}\n"), false)).isEqualTo(new Verdict(null, null));
        // the same for a class of the class path that only an import on demand gives, but not by its single import
        assertThat(registry.bean("plain", SOURCE, "AtomicLong", "Object", null,
                RegistryBeans.imports("package routes;\n\nimport java.util.concurrent.atomic.*;\n\nclass R {\n}\n"),
                false).rule())
                .startsWith("bean plain, from its @BindToRegistry method, is of a class that verify cannot read (AtomicLong)");
        assertThat(registry.bean("plain", SOURCE, "AtomicLong", "Object", null,
                RegistryBeans.imports("package routes;\n\nimport java.util.concurrent.atomic.AtomicLong;\n\nclass R {\n}\n"),
                false)).isEqualTo(new Verdict(null, null));
        // a class the source declares hides a single type import of the same name
        String own = "package routes;\n\nimport com.acme.Audit;\n\npublic class R {\n    static class Audit {\n    }\n}\n";
        registry.add(own);
        assertThat(registry.bean("audit", SOURCE, "Audit", "Object", null, RegistryBeans.imports(own), false))
                .isEqualTo(new Verdict(null, null));
    }

    @Test
    void readsWhatCamelInjectsByItsType() {
        // a type of the CamelContext, a type variable or a class of Camel that verify cannot find
        assertThat(registry.injected("class R {\n    @Inject\n    private org.apache.camel.model.Model model;\n}\n"))
                .isEqualTo("@Inject org.apache.camel.model.Model model");
        assertThat(registry.injected("class R {\n    @Autowired\n    public R(String name, Object context) {\n    }\n}\n"))
                .isEqualTo("@Autowired Object context");
        assertThat(
                registry.injected("class R {\n    @Resource\n    void set(@Named(\"x\") final AutoCloseable c) {\n    }\n}\n"))
                .isEqualTo("@Resource AutoCloseable c");
        // camel run does not inject a parameter by its own annotation, on a member with no annotation
        assertThat(registry.injected("class R<T> {\n    void set(@jakarta.inject.Inject T t) {\n    }\n}\n")).isNull();
        assertThat(registry.injected("class R<T> {\n    @jakarta.inject.Inject\n    void set(T t) {\n    }\n}\n"))
                .isEqualTo("@jakarta.inject.Inject T t");
        // a class that verify cannot read is assumed to get a bean of its class
        String unknown = "import org.apache.camel.spi.Unknown;\n\nclass R {\n    @BeanInject\n    Unknown u;\n}\n";
        assertThat(registry.injected(unknown)).isNull();
        assertThat(registry.injectedAssumptions(unknown)).containsExactly(
                "Unknown (@BeanInject Unknown u), which Camel injects, is of a class that verify cannot read, and is"
                                                                          + " assumed not to reach the CamelContext");
        // an annotation of any form: with arguments, empty ones, or a qualified name
        assertThat(registry.injected("class R {\n    @Autowired(required = false)\n    Object ctx;\n}\n"))
                .isEqualTo("@Autowired(required=false) Object ctx");
        assertThat(registry.injected("class R {\n    @org.apache.camel.BeanInject()\n    Object ctx;\n}\n"))
                .isEqualTo("@org.apache.camel.BeanInject() Object ctx");
        // a class that the CamelContext extends
        assertThat(registry.injected("class R {\n    @Inject\n    org.apache.camel.support.service.BaseService s;\n}\n"))
                .isEqualTo("@Inject org.apache.camel.support.service.BaseService s");
        assertThat(registry.injected("class R {\n    @Inject\n    com.acme.MyService service;\n}\n")).isNull();
        assertThat(registry.injectedAssumptions("class R {\n    @Inject\n    com.acme.MyService service;\n}\n"))
                .hasSize(1);
        // each declarator of a field declaration
        assertThat(registry.injected("class R {\n    @Inject\n    String a = \"x\", b;\n    @Inject\n    Object c, d;\n}\n"))
                .isEqualTo("@Inject Object c");
        assertThat(registry.injectedAssumptions("class R {\n    @Inject\n    com.acme.A a, b = new com.acme.A(1, 2);\n}\n"))
                .hasSize(2);
        // the type argument of a wrapper that Spring and Quarkus resolve, and a wrapper with none, which is of Object
        for (String type : List.of("java.util.Optional<org.apache.camel.CamelContext>", "java.util.List<Object>",
                "Map<String, Object>", "List", "jakarta.inject.Provider<? super String>", "Optional<?>",
                "Supplier<List<Object>>")) {
            assertThat(registry.injected("class R {\n    @Autowired\n    " + type + " values;\n}\n")).as(type)
                    .isEqualTo("@Autowired " + type.replace(", ", ",") + " values");
        }
        // an annotation of a type argument is not the type
        assertThat(registry.injected("class R {\n    @Autowired\n    List<@Deprecated Object> values;\n}\n"))
                .isEqualTo("@Autowired List<Object> values");
        assertThat(registry.injected("class R {\n    @Inject\n    java.util.Optional<@org.jspecify.annotations.Nullable(\"x\")"
                                     + " org.apache.camel.CamelContext> context;\n}\n"))
                .isEqualTo("@Inject java.util.Optional<org.apache.camel.CamelContext> context");
        String services = "class R {\n    @Autowired\n    List<com.acme.MyService> services;\n}\n";
        assertThat(registry.injected(services)).isNull();
        assertThat(registry.injectedAssumptions(services)).containsExactly(
                "MyService (@Autowired List<com.acme.MyService> services), which Camel injects, is of a class that verify"
                                                                           + " cannot read, and is assumed not to reach the CamelContext");
        // a class of the files given, or of the class path that the CamelContext is not, gets the bean of that class
        registry.add("package com.acme;\n\npublic class MyService {\n}\n");
        assertThat(registry.injected(services)).isNull();
        assertThat(registry.injectedAssumptions(services)).isEmpty();
        assertThat(registry.injected("class R {\n    @Autowired\n    Map<String, com.acme.MyService> byName;\n    @Inject\n"
                                     + "    java.util.Optional<String> name;\n}\n"))
                .isNull();
        assertThat(registry.injected("class R {\n    @Autowired\n    com.acme.MyService service;\n    @Inject\n"
                                     + "    String name;\n    @Inject\n    int count;\n}\n"))
                .isNull();
    }

    @Test
    void readsEachBeanOnceWithAllItsDeclarationGives() {
        String source = """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.Processor;

                public class R {
                    @BindToRegistry
                    public Processor audit(Object o) {
                        return new Audit();
                    }

                    @BindToRegistry
                    Processor lambda = exchange -> {
                    };
                }
                """;
        List<BeanReader.JavaBean> beans = BeanReader.readJavaBeans(source);
        assertThat(beans).hasSize(2);
        assertThat(beans.get(0).bean()).isEqualTo(new DeclaredBean("audit", "Audit", SOURCE));
        assertThat(beans.get(0).created()).isEqualTo("Audit");
        assertThat(beans.get(0).declared()).isEqualTo("org.apache.camel.Processor");
        assertThat(beans.get(0).code()).isEqualTo(new BeanReader.Code("audit", null, null, "Object o", null));
        assertThat(beans.get(1).bean())
                .isEqualTo(new DeclaredBean("lambda", "org.apache.camel.Processor", "its @BindToRegistry field"));
        assertThat(beans.get(1).created()).isNull();
        // the four readers give the same, in the same order
        assertThat(BeanReader.readJava(source)).isEqualTo(beans.stream().map(BeanReader.JavaBean::bean).toList());
        assertThat(BeanReader.readJavaCreated(source)).extracting(DeclaredBean::type).containsExactly("Audit", null);
        assertThat(BeanReader.readJavaDeclared(source)).extracting(DeclaredBean::type)
                .containsExactly("org.apache.camel.Processor", "org.apache.camel.Processor");
        assertThat(BeanReader.readJavaCode(source)).isEqualTo(beans.stream().map(BeanReader.JavaBean::code).toList());
    }

    @Test
    void aClassWithAConsumerOrAProducerOfItsOwnIsALimit() {
        String source = """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.CamelContext;
                import org.apache.camel.CamelContextAware;
                import org.apache.camel.Consume;
                import org.apache.camel.EndpointInject;
                import org.apache.camel.builder.RouteBuilder;

                public class R extends RouteBuilder {

                    @Consume("file:in")
                    public void take(String body) {
                    }

                    public static class Sender {
                        @EndpointInject("direct:audit")
                        Object template;
                    }

                    @BindToRegistry
                    public static class Aware implements CamelContextAware {
                        public CamelContext getCamelContext() {
                            return null;
                        }

                        public void setCamelContext(CamelContext context) {
                        }
                    }

                    @BindToRegistry
                    public static class Plain {
                    }

                    public void configure() {
                    }
                }
                """;
        registry.add(source);
        assertThat(registry.classes(source, false)).containsExactly(
                "R has a @Consume member, which Camel makes a consumer or a producer of an endpoint of its own when the"
                                                                    + " class is a route builder or a bean that Camel post-processes, so the messages of a route can"
                                                                    + " be taken or sent where verify does not see",
                "Sender has an @EndpointInject member, which Camel makes a consumer or a producer of an endpoint of its"
                                                                                                                     + " own when the class is a route builder or a bean that Camel post-processes, so the messages of"
                                                                                                                     + " a route can be taken or sent where verify does not see",
                "Aware, which Camel binds as a bean by its @BindToRegistry, is of Aware, a class of the files given whose"
                                                                                                                                                                                  + " code can get the CamelContext (CamelContext): "
                                                                                                                                                                                  + REACHES);
    }

    @Test
    void aClassOfCamelThatTakesNoMessageOrADataSourceLeavesTheRoutesChecked() {
        Verdict none = new Verdict(null, null);
        // a processor that stops the route where a step names it, and a strategy that Camel takes only by its name
        assertThat(bean("org.apache.camel.processor.StopProcessor", null, false)).isEqualTo(none);
        assertThat(bean("org.apache.camel.support.DefaultHeaderFilterStrategy", null, false)).isEqualTo(none);
        // a data source of a library that verify cannot read, as the XML DSL declares it
        String dbcp = "org.apache.commons.dbcp2.BasicDataSource";
        assertThat(registry.bean("ds", "its bean element", dbcp, dbcp, null, Imports.NONE, false)).isEqualTo(new Verdict(
                null, "bean ds, from its bean element, is of a class that verify cannot read (BasicDataSource), and is"
                      + " taken to be only a DataSource, which acts on no message, not on every route, as an"
                      + " InterceptStrategy or an EventNotifier would, and to leave the CamelContext alone"));
    }

    @Test
    void readsWhatTheDeclarationsOfTheBeansRun() {
        String source = """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.CamelContext;

                public class R extends RouteBuilder {

                    @BindToRegistry(initMethod = "init", beanPostProcess = true)
                    public Audit audit() {
                        return new Audit();
                    }

                    @BindToRegistry
                    public Audit made(CamelContext context) {
                        return new Audit();
                    }

                    @BindToRegistry
                    private final Object field = new Audit(getContext());

                    @BindToRegistry(beanPostProcess = false)
                    public Object plain() {
                        return "CamelContext";
                    }

                    @org.springframework.context.annotation.Bean(destroyMethod = "close")
                    public Object spring() {
                        return new Audit();
                    }

                    @BindToRegistry
                    public Audit object(Object o, java.util.List<String> names) {
                        return new Audit();
                    }

                    @BindToRegistry
                    public <Ctx> Audit generic(@Named("x") final Ctx context, Ctx[] all) {
                        return new Audit();
                    }

                    @BindToRegistry
                    public <T extends AutoCloseable & Runnable> Audit bounded(T value) {
                        return new Audit();
                    }
                }
                """;
        assertThat(BeanReader.readJavaCode(source)).containsExactly(
                new BeanReader.Code(
                        "audit", "has an initMethod (init) that Camel runs as it binds it, has beanPostProcess, so Camel"
                                 + " runs the annotations of its class, such as @BeanInject or @Consume, as it binds it",
                        null, null, null),
                new BeanReader.Code("made", null, "CamelContext", "CamelContext context", null),
                new BeanReader.Code("field", null, "getContext", null, null),
                new BeanReader.Code("plain", null, null, null, null),
                new BeanReader.Code("spring", "has a destroyMethod (close) that Camel runs as it stops", null, null, null),
                new BeanReader.Code("object", null, null, "Object o, java.util.List<String> names", null),
                new BeanReader.Code("generic", null, null, "@Named ( x ) final Ctx context, Ctx [ ] all", "Ctx context"),
                new BeanReader.Code("bounded", null, null, "T value", "T value"));
    }

    @Test
    void aBeanOfAFileWhoseCodeGetsTheCamelContextIsALimit() {
        // a helper method of the route builder, or a class of the file, that the code making the bean calls
        String helper = """
                class Audit {
                    Audit(long ignored) {
                    }
                }

                public class R extends RouteBuilder {
                    @BindToRegistry
                    public Audit audit() {
                        return new Audit(hook());
                    }

                    private long hook() {
                        getContext().getCamelContextExtension().addInterceptStrategy((c, d, target, next) -> e -> { });
                        return 0;
                    }
                }
                """;
        assertThat(RegistryBeans.fileContext(helper)).isEqualTo("getContext");
        assertThat(RegistryBeans.fileContext("class Hooks {\n    static long add(RouteBuilder b) {\n"
                                             + "        return b.getCamelContext() == null ? 0 : 1;\n    }\n}\n"))
                .isEqualTo("getCamelContext");
        assertThat(RegistryBeans.fileContext("class A implements org.apache.camel.spi.RouteIdAware {\n}\n"))
                .isEqualTo("RouteIdAware");
        // not in a comment, a string or an import, nor a route, an endpoint or a component of Spring
        assertThat(RegistryBeans.fileContext(
                "import org.apache.camel.CamelContext;\n// getContext()\n@Component\nclass R {\n    String s = \"CamelContext\";\n    Endpoint e;\n"
                                             + "    Route r;\n}\n"))
                .isNull();
        registry.add(helper);
        Imports imports = RegistryBeans.imports(helper);
        assertThat(
                registry.bean(
                        new RegistryBean(
                                new BeanReader.JavaBean(
                                        new DeclaredBean("audit", "Audit", SOURCE), "Audit", "Audit",
                                        new BeanReader.Code("audit", null, null, null, null)),
                                null, imports, "getContext"),
                        false))
                .isEqualTo(new Verdict(
                        "bean audit, from its @BindToRegistry method, is declared in a file whose code gets the"
                                       + " CamelContext (getContext), and verify does not follow the calls of the code that makes"
                                       + " the bean: " + REACHES,
                        null));
        // a type of the list says more
        assertThat(registry
                .bean(new RegistryBean(
                        new BeanReader.JavaBean(
                                new DeclaredBean("audit", INTERCEPT, SOURCE), null, INTERCEPT,
                                new BeanReader.Code("audit", null, null, null, null)),
                        null, imports, "getContext"), false)
                .rule())
                .contains("is an InterceptStrategy");
        assertThat(registry.bean("audit", SOURCE, "Audit", "Audit", null, imports, false)).isEqualTo(new Verdict(null, null));
    }
}
