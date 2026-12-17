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
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The beans of the route files that may act on every route: Camel takes some beans from the registry by their type,
 * with no route naming them, and applies them to every route. The models do not have what such a bean does, so a bean
 * leaves the routes checked only when verify can tell that it is not one.
 * <p>
 * Camel Main looks most of these types up once, while it configures the {@code CamelContext}
 * ({@code DefaultConfigurationConfigurer.afterConfigure}): an {@code InterceptStrategy}, a {@code RoutePolicyFactory},
 * an {@code EventNotifier}, a {@code LogListener}, a {@code LifecycleStrategy}, a {@code ProcessorFactory} and the
 * like. Spring Boot calls the same method with its beans. Camel looks up others as it builds and starts the routes: a
 * {@code CamelConfiguration}, a {@code ComponentCustomizer}, a {@code RouteBuilderLifecycleStrategy}, the
 * {@code OnCamelContextStarted} handlers and the like, and the route builders. Whether a bean of a route file is bound
 * before Camel Main looks the first ones up depends on the runtime and the DSL, so the rule holds however the bean is
 * declared.
 * <p>
 * The rule is an allow-list. A bean leaves the routes checked when its class is known, and is:
 * <ul>
 * <li>a class of the Java sources given, whose supertypes are all allowed, or which has none (a plain object), and
 * whose code cannot get the CamelContext: it is not {@code CamelContextAware}, and neither its code, nor the code of
 * the classes it is nested in, nor the code of the other classes of the sources that it names, uses the CamelContext, a
 * template, the registry, a route, an endpoint or a component, or a bean that Camel injects ({@code CONTEXT});</li>
 * <li>a class on the class path of verify (Camel, the JDK, the libraries of the CLI), looked up without initialising it
 * ({@link Lookup}), none of whose interfaces of Camel is a type of the list, or any other type of Camel than the few of
 * {@code ALLOWED} (the steps a route names, such as a {@code Processor}, the repositories, and the life cycle of a
 * service, which for a class of Camel includes {@code CamelContextAware});</li>
 * <li>a repository class that verify models ({@link RepositoryClasses});</li>
 * <li>or a final class of the JDK, a primitive or an array, when the declaration gives no other class.</li>
 * </ul>
 * A class of the sources is the one that Java takes for the name as the source writes it: a class the source declares,
 * a single type import, a class of the same package, then an import on demand, which may also give a class of the same
 * package that is not given, so that one is a class that verify cannot read.
 * <p>
 * A bean whose class verify cannot tell (a class of the project it does not read, a lambda, a bean made by a builder, a
 * factory or a script) is a limitation rule of every route too, unless a step of the routes names it (then it is taken
 * as what that step uses, and to leave the CamelContext alone), or it is declared as a data source or the like, or is
 * of a class whose name says so ({@code VALUES}): the Assumed line then names it. A bean whose declaration gets the
 * CamelContext, or that has an init or a destroy method or asks for its annotations to be post-processed, is a limit
 * whether a step names it or not, unless its class is known as above. A type that verify cannot resolve is judged by
 * its simple name only to say which type of the list it is.
 * <p>
 * A class with a {@code @Consume}, {@code @Produce} or {@code @EndpointInject} member is a limitation rule of every
 * route, as Camel makes a consumer or a producer of it when it post-processes the class: a route builder, or a bean.
 */
public final class RegistryBeans {

    /**
     * What verify can tell of a class on its class path.
     *
     * @param types      the full names of the class and of all its supertypes, the class first (nested classes with
     *                   {@code $})
     * @param interfaces the full names of the interfaces among them
     * @param exact      whether no other class can have this type: a final class, a primitive or an array
     */
    public record Known(List<String> types, Set<String> interfaces, boolean exact) {
    }

    /**
     * Finds a class on the class path of verify by its full name, without initialising it; null when it is not there.
     */
    @FunctionalInterface
    public interface Lookup {
        Known find(String className);
    }

    /**
     * How a bean leaves the routes: a limitation rule of every route, an assumption of every route, or neither (both
     * null).
     */
    public record Verdict(String rule, String assumption) {
    }

    /**
     * The imports of a Java source, to resolve the names of its classes.
     *
     * @param packageName the package of the source, empty for the default package
     * @param single      the classes of the single type imports, by their simple name
     * @param wildcards   the packages and classes of the imports on demand
     * @param declared    the full names of the classes the source declares, nested ones as well, by their simple name
     */
    public record Imports(
            String packageName, Map<String, String> single, List<String> wildcards, Map<String, String> declared) {
        public static final Imports NONE = new Imports("", Map.of(), List.of());

        public Imports(String packageName, Map<String, String> single, List<String> wildcards) {
            this(packageName, single, wildcards, Map.of());
        }
    }

    private static final String RUNS_CODE = "runs code as the CamelContext starts or stops, which can change or stop"
                                            + " the routes";
    private static final String THREADS = "makes or wraps the threads of the routes, such as those of seda, and can"
                                          + " reject or delay their tasks";
    private static final String PLACEHOLDERS = "gives the values of the property placeholders, so the routes can differ"
                                               + " from those that verify reads";
    private static final String CLASSES = "finds the classes of the components and languages, and can give others";
    private static final String ROUTES = "adds routes or route configurations that verify does not read";
    private static final String MAY_ACT = "Camel takes some beans of the registry by their type and applies them to"
                                          + " every route, such as an InterceptStrategy, an EventNotifier or a"
                                          + " LogListener, which can stop, skip, repeat or redirect a message";
    private static final String NOT_EVERY_ROUTE = "not on every route, as an InterceptStrategy or an EventNotifier"
                                                  + " would, and to leave the CamelContext alone";
    private static final String REACHES = "with the CamelContext, code can add an InterceptStrategy, an EventNotifier"
                                          + " or a route as Camel binds or starts the bean, which can stop, skip,"
                                          + " repeat or redirect a message";
    private static final String CONTEXT_AWARE = "org.apache.camel.CamelContextAware";

    /** The types of the list, by their full name, with what a bean of each can do. */
    private static final Map<String, String> TYPES = ordered(
            "org.apache.camel.spi.InterceptStrategy",
            "wraps every step of every route, and can skip, repeat or replace it, so a message can be dropped,"
                                                      + " redirected or sent twice",
            "org.apache.camel.spi.RoutePolicyFactory",
            "gives every route a route policy, which can stop or suspend the route, and acts on every exchange as it"
                                                       + " starts and completes",
            "org.apache.camel.spi.ProcessorFactory",
            "can replace the processor of any step, so a send can be skipped or redirected",
            "org.apache.camel.spi.EndpointStrategy",
            "can replace any endpoint that the routes use, so a send can be skipped or redirected",
            "org.apache.camel.model.ModelLifecycleStrategy", "can change any route before it is built",
            "org.apache.camel.builder.RouteBuilderLifecycleStrategy", "can change the routes of every route builder",
            "org.apache.camel.spi.LifecycleStrategy",
            "is called as the routes and their consumers are added, and can change or stop them",
            "org.apache.camel.spi.ComponentCustomizer",
            "configures every component, such as file and seda, in ways the models do not read",
            "org.apache.camel.spi.UnitOfWorkFactory",
            "makes the unit of work of every exchange, which runs what is done when the exchange completes, such as"
                                                      + " the commit of a file",
            "org.apache.camel.spi.ExchangeFactory", "makes the exchanges of every consumer",
            "org.apache.camel.spi.EventNotifier",
            "is called with every exchange and route event, and can change the exchange or stop the route",
            "org.apache.camel.spi.ManagementStrategy", "holds the event notifiers, and is called with every event",
            "org.apache.camel.spi.LogListener",
            "is called with the exchange of every log step, and can change it or stop the route",
            "org.apache.camel.spi.CamelContextCustomizer", "can change anything in the CamelContext, its routes as well",
            "org.apache.camel.CamelConfiguration",
            "runs code with the CamelContext at startup, which can change the routes",
            "org.apache.camel.spi.OnCamelContextInitializing", RUNS_CODE,
            "org.apache.camel.spi.OnCamelContextInitialized", RUNS_CODE,
            "org.apache.camel.spi.OnCamelContextStarting", RUNS_CODE,
            "org.apache.camel.spi.OnCamelContextStarted", RUNS_CODE,
            "org.apache.camel.spi.OnCamelContextStopping", RUNS_CODE,
            "org.apache.camel.spi.OnCamelContextStopped", RUNS_CODE,
            "org.apache.camel.main.MainListener",
            "runs code as Camel Main configures and starts Camel, which can change the routes",
            "org.apache.camel.spi.RouteController", "decides when the routes start and stop",
            "org.apache.camel.spi.ShutdownStrategy",
            "decides how the routes stop, and what happens to the exchanges in flight",
            "org.apache.camel.spi.InflightRepository", "counts the exchanges in flight that a graceful stop waits for",
            "org.apache.camel.spi.AsyncProcessorAwaitManager",
            "runs every wait of a step that processes an exchange synchronously, and can give up on it",
            "org.apache.camel.spi.ExecutorServiceManager", THREADS,
            "org.apache.camel.spi.ThreadPoolFactory", THREADS,
            "org.apache.camel.spi.ExecutorServiceManager$ThreadFactoryListener", THREADS,
            "org.apache.camel.spi.ReactiveExecutor", "runs the asynchronous work of every exchange",
            "org.apache.camel.processor.errorhandler.ExceptionPolicyStrategy",
            "picks the onException clause of every failure",
            "org.apache.camel.spi.PropertiesComponent", PLACEHOLDERS,
            "org.apache.camel.spi.PropertiesSource", PLACEHOLDERS,
            "org.apache.camel.spi.ClassResolver", CLASSES,
            "org.apache.camel.spi.FactoryFinderResolver", CLASSES,
            "org.apache.camel.spi.Debugger", "can stop or change an exchange at a breakpoint",
            "org.apache.camel.RoutesBuilder", ROUTES,
            "org.apache.camel.builder.RouteBuilder", ROUTES,
            "org.apache.camel.builder.LambdaRouteBuilder", ROUTES,
            "org.apache.camel.RouteConfigurationsBuilder", ROUTES,
            "org.apache.camel.builder.RouteConfigurationBuilder", ROUTES);

    /** The route builders, which a route file is: as the class of a route file, they are read. */
    private static final Set<String> BUILDERS = Set.of(
            "org.apache.camel.RoutesBuilder", "org.apache.camel.builder.RouteBuilder",
            "org.apache.camel.builder.LambdaRouteBuilder", "org.apache.camel.RouteConfigurationsBuilder",
            "org.apache.camel.builder.RouteConfigurationBuilder");

    /**
     * The base classes of Camel for the types, whose name does not end with the name of the type, to name a type that
     * verify cannot resolve.
     */
    private static final Map<String, String> BASES = Map.of(
            "EventNotifierSupport", "org.apache.camel.spi.EventNotifier",
            "SimpleEventNotifierSupport", "org.apache.camel.spi.EventNotifier",
            "LifecycleStrategySupport", "org.apache.camel.spi.LifecycleStrategy",
            "MainListenerSupport", "org.apache.camel.main.MainListener",
            "ModelLifecycleStrategySupport", "org.apache.camel.model.ModelLifecycleStrategy",
            "ThreadFactoryListener", "org.apache.camel.spi.ExecutorServiceManager$ThreadFactoryListener");

    /**
     * The interfaces of Camel that a bean may have and leave the routes checked: the objects that a step of a route
     * names and that the models take as they say (a processor, a predicate, an aggregation strategy, a repository), a
     * route policy (Camel applies one only to a route that names it, which is a limitation rule of its own), a header
     * filter strategy (an option takes one by its name), the ids and the disabled flag of a processor, and the life
     * cycle of a service. Camel takes none of them from the registry for every route. A class of the files given that
     * is {@code CamelContextAware} is a limit all the same ({@link #judge(String, Imports, int, boolean)}).
     */
    private static final Set<String> ALLOWED = Set.of(
            "org.apache.camel.Processor", "org.apache.camel.AsyncProcessor", "org.apache.camel.Predicate",
            "org.apache.camel.Expression", "org.apache.camel.AggregationStrategy",
            "org.apache.camel.spi.IdempotentRepository", "org.apache.camel.spi.AggregationRepository",
            "org.apache.camel.spi.OptimisticLockingAggregationRepository",
            "org.apache.camel.spi.RecoverableAggregationRepository", "org.apache.camel.spi.StateRepository",
            "org.apache.camel.spi.RoutePolicy", "org.apache.camel.spi.InMemoryStrategy",
            "org.apache.camel.Service", "org.apache.camel.StatefulService", "org.apache.camel.SuspendableService",
            "org.apache.camel.ShutdownableService", "org.apache.camel.StaticService", "org.apache.camel.Suspendable",
            "org.apache.camel.CamelContextAware", "org.apache.camel.spi.HasCamelContext", "org.apache.camel.spi.IdAware",
            "org.apache.camel.spi.HasId", "org.apache.camel.spi.RouteIdAware", "org.apache.camel.spi.StepIdAware",
            "org.apache.camel.spi.HeaderFilterStrategy", "org.apache.camel.DisabledAware", "org.apache.camel.Ordered");

    /**
     * The types of bean that hold a connection to a system outside Camel, and that Camel gives only to the options that
     * name them or to a component that uses them: a bean declared as one, of a class that verify cannot read, is taken
     * as one, and the Assumed line says so.
     */
    private static final Set<String> VALUES = Set.of(
            "javax.sql.DataSource", "jakarta.persistence.EntityManagerFactory",
            "javax.persistence.EntityManagerFactory", "jakarta.jms.ConnectionFactory", "javax.jms.ConnectionFactory");

    /**
     * The ends of the names of the classes of the libraries that are of the {@code VALUES}, such as
     * {@code BasicDataSource} of DBCP or {@code ActiveMQConnectionFactory}: a bean of such a class that verify cannot
     * read is taken as one of them, and the Assumed line says so.
     */
    private static final Map<String, String> VALUE_NAMES = Map.of(
            "DataSource", "javax.sql.DataSource", "EntityManagerFactory", "jakarta.persistence.EntityManagerFactory",
            "ConnectionFactory", "jakarta.jms.ConnectionFactory");

    private static final Set<String> PRIMITIVES = Set.of(
            "boolean", "byte", "char", "short", "int", "long", "float", "double");

    /** The header of a class: its kind, its name, and what follows up to its body. */
    private static final Pattern CLASS = Pattern.compile(
            "\\b(?:class|interface|record|enum)\\s+([A-Za-z_$][\\w$]*)([^{;]*)\\{");
    private static final Pattern SUPERTYPES = Pattern.compile("\\b(?:extends|implements)\\b(.*?)(?=\\bpermits\\b|$)");
    private static final Pattern TYPE_ARGUMENTS = Pattern.compile("<[^<>]*>");
    private static final Pattern NAME = Pattern.compile("[A-Za-z_$][\\w$.]*");
    private static final Pattern PACKAGE = Pattern.compile("\\bpackage\\s+([\\w.]+)\\s*;");
    private static final Pattern IMPORT = Pattern.compile("\\bimport\\s+(static\\s+)?([\\w.]+?)(\\.\\*)?\\s*;");
    /**
     * What gives code the CamelContext: the context itself and what holds it (a route, an endpoint, a component, a
     * template), the registry, the getters of a route builder and of an exchange, and an endpoint that Camel injects
     * ({@code @EndpointInject}, {@code @Produce}). A member injected by {@code @Inject}, {@code @Autowired},
     * {@code @Resource} or {@code @BeanInject} is judged by its type ({@link #injected(String)}).
     */
    private static final Pattern CONTEXT = Pattern.compile(
            "(?i:\\b\\w*camelcontext\\w*\\b)"
                                                           + "|\\b(?:getContext|getRegistry|RuntimeConfiguration|ProducerTemplate|FluentProducerTemplate|ConsumerTemplate|Registry"
                                                           + "|BeanRepository|Injector|ApplicationContext|BeanFactory|Endpoint|Component|Route|Main"
                                                           + "|PluginHelper)\\b"
                                                           + "|@\\s*(?:[\\w.]+\\.)?(?:EndpointInject|Produce)\\b");
    /**
     * What gives the CamelContext to code anywhere in a Java file: narrower than {@code CONTEXT}, as a route file often
     * names a route, an endpoint, or a component of Spring. It has what makes a consumer or a producer of an endpoint
     * by code, and {@code endpoint(...)} of the route builder, also where a route uses it as its endpoint.
     */
    private static final Pattern FILE_CONTEXT = Pattern.compile(
            "(?i:\\b\\w*camelcontext\\w*\\b)"
                                                                + "|\\b(?:getContext|getRegistry|RuntimeConfiguration|ProducerTemplate|FluentProducerTemplate|ConsumerTemplate"
                                                                + "|createConsumer|createProducer|createPollingConsumer|getEndpoint|resolveEndpoint"
                                                                + "|Registry|BeanRepository|TypeConverter|Model|Suspendable|AutoCloseable|Main"
                                                                + "|[A-Z]\\w*Aware)\\b"
                                                                + "|@\\s*(?:[\\w.]+\\.)?(?:EndpointInject|Produce)\\b"
                                                                + "|\\bendpoint(?=\\s*\\()");
    private static final Pattern BEAN_INJECT = Pattern.compile("@\\s*(?:[\\w.]+\\.)?BeanInject\\b");
    /**
     * The classes of the CamelContext that Camel runs, whose superclasses and interfaces are read from the class path:
     * an injector gives the CamelContext to a member of any of them, such as {@code BaseService}.
     */
    /** The wrappers whose type argument Spring and Quarkus inject, by their simple name. */
    private static final Set<String> WRAPPERS = Set.of(
            "Optional", "List", "Set", "Collection", "Iterable", "Map", "Provider", "Instance", "ObjectProvider",
            "ObjectFactory", "Supplier");
    private static final List<String> CONTEXT_CLASSES = List.of(
            "org.apache.camel.impl.DefaultCamelContext", "org.apache.camel.impl.engine.SimpleCamelContext",
            "org.apache.camel.impl.engine.AbstractCamelContext", "org.apache.camel.support.service.BaseService");
    private static final Pattern CONFIG_INJECT = Pattern.compile(
            "@\\s*(?:[\\w.]+\\.)?(?:PropertyInject|BeanConfigInject)\\b");
    private static final Pattern ANNOTATION = Pattern.compile("@\\s*[\\w.]+(?:\\s*\\([^()]*\\))?");
    /** The annotations that make a class a consumer or a producer of endpoints, when Camel post-processes it. */
    private static final Pattern ENDPOINTS = Pattern.compile(
            "@\\s*(?:[\\w.]+\\.)?(Consume|Produce|EndpointInject)\\b");
    private static final Pattern BOUND = Pattern.compile("@\\s*(?:[\\w.]+\\.)?BindToRegistry\\b");
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][\\w$]*");
    private static final Pattern NOT_CODE = Pattern.compile(
            "//[^\\n]*|/\\*.*?\\*/|\"\"\"(\\\\.|[^\\\\])*?\"\"\"|\"(\\\\.|[^\"\\\\\\n])*\"|'(\\\\.|[^'\\\\\\n])*'",
            Pattern.DOTALL);

    private static final int SAFE = 0;
    private static final int UNKNOWN = 1;
    private static final int CAMEL = 2;
    private static final int CODE = 3;
    private static final int LISTED = 4;

    /**
     * What verify tells of a class: its rank, the type of Camel that makes it so, whether it is exact, whether it is a
     * {@code CamelContextAware} class of the class path, and for a class of the files given whose code can get the
     * CamelContext, why.
     */
    private record Judged(int rank, String type, boolean exact, boolean aware, String reason) {
        Judged(int rank, String type, boolean exact) {
            this(rank, type, exact, false, null);
        }

        Judged worst(Judged other) {
            return other.rank > rank ? other : this;
        }
    }

    /**
     * A class of a Java source given: its simple and full names (with dots, nested classes too), the supertypes as
     * written, the imports of its source, its body, and the code that it can run: its body and the code of the classes
     * it is nested in, but for the bodies of their other nested classes.
     */
    private record SourceClass(
            String name, String qualified, List<String> supertypes, Imports imports, String body, String code) {
    }

    /** A class that a source declares: its names, where its header starts, its body, and the class it is nested in. */
    private record Declaration(
            String name, String qualified, String header, int start, int open, int close, int parent) {
    }

    /** A class of the files given that a name stands for, and whether Java surely takes it for that name. */
    private record Owned(List<SourceClass> classes, boolean sure) {
    }

    private final Lookup lookup;
    private final Map<String, List<SourceClass>> sourceClasses = new HashMap<>();
    private final Map<String, List<SourceClass>> bySimpleName = new HashMap<>();

    /**
     * @param lookup finds the classes on the class path of verify
     */
    public RegistryBeans(Lookup lookup) {
        this.lookup = lookup;
    }

    /**
     * The simple names of the types of the list, in order.
     */
    public static Set<String> types() {
        Set<String> names = new LinkedHashSet<>();
        for (String type : TYPES.keySet()) {
            names.add(simpleName(type));
        }
        return names;
    }

    /**
     * What gives code the CamelContext, as written, or null: the CamelContext or what holds it, the registry, the
     * getters of a route builder or an exchange, or an endpoint that Camel injects. An injected member is judged by its
     * type ({@link #injected(String)}).
     */
    public static String context(String code) {
        Matcher context = CONTEXT.matcher(code);
        return context.find() ? context.group().replaceAll("\\s+", "") : null;
    }

    /**
     * What gives the CamelContext to code anywhere in a Java source, outside its comments, strings and imports, as
     * written, or null: the CamelContext, a type of it and what is aware of it, a template, the registry,
     * {@code getContext()}, an endpoint that Camel injects ({@code @EndpointInject}, {@code @Produce}), code that makes
     * a consumer or a producer, or {@code Main}. A member injected by {@code @Inject}, {@code @Autowired},
     * {@code @Resource} or {@code @BeanInject} is judged by its type ({@link #injected(String)}). The code that makes a
     * bean may call any of it, through a helper method of the route builder or a class of the file, so a bean of such a
     * file is a limit unless its type is one by itself.
     */
    public static String fileContext(String source) {
        // an import alone runs nothing
        String code = IMPORT.matcher(NOT_CODE.matcher(source).replaceAll(" ")).replaceAll(" ");
        Matcher context = FILE_CONTEXT.matcher(code);
        return context.find() ? context.group().replaceAll("\\s+", "") : null;
    }

    /**
     * The imports of a Java source.
     */
    public static Imports imports(String source) {
        String code = NOT_CODE.matcher(source).replaceAll(" ");
        Matcher p = PACKAGE.matcher(code);
        String packageName = p.find() ? p.group(1) : "";
        Map<String, String> single = new HashMap<>();
        List<String> wildcards = new ArrayList<>();
        Matcher m = IMPORT.matcher(code);
        while (m.find()) {
            if (m.group(1) != null) {
                continue;
            }
            if (m.group(3) != null) {
                wildcards.add(m.group(2));
            } else {
                single.put(m.group(2).substring(m.group(2).lastIndexOf('.') + 1), m.group(2));
            }
        }
        Map<String, String> declared = new HashMap<>();
        for (Declaration d : declarations(code, packageName)) {
            declared.putIfAbsent(d.name(), d.qualified());
        }
        return new Imports(packageName, single, wildcards, declared);
    }

    /** The classes that a source, without its comments and strings, declares, in the order of the source. */
    private static List<Declaration> declarations(String code, String packageName) {
        List<Declaration> found = new ArrayList<>();
        Matcher m = CLASS.matcher(code);
        while (m.find()) {
            int open = m.end() - 1;
            int parent = -1;
            for (int i = found.size() - 1; i >= 0 && parent < 0; i--) {
                if (found.get(i).open() < m.start() && found.get(i).close() > m.start()) {
                    parent = i;
                }
            }
            String qualified = parent >= 0
                    ? found.get(parent).qualified() + "." + m.group(1)
                    : packageName.isEmpty() ? m.group(1) : packageName + "." + m.group(1);
            int start = Math.max(code.lastIndexOf(';', m.start()),
                    Math.max(code.lastIndexOf('{', m.start()), code.lastIndexOf('}', m.start()))) + 1;
            found.add(new Declaration(m.group(1), qualified, m.group(2), start, open, close(code, open), parent));
        }
        return found;
    }

    /** Where the brace that closes the one at {@code open} is, or the end of the code. */
    private static int close(String code, int open) {
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return i;
            }
        }
        return code.length();
    }

    /** The body of a class without the classes nested in it, their annotations and headers too. */
    private static String direct(String code, List<Declaration> declarations, int index) {
        Declaration d = declarations.get(index);
        StringBuilder direct = new StringBuilder();
        int from = d.open() + 1;
        for (Declaration child : declarations) {
            if (child.parent() == index && child.start() >= from) {
                direct.append(code, from, child.start()).append(' ');
                from = Math.min(child.close() + 1, d.close());
            }
        }
        return direct.append(code, Math.min(from, d.close()), d.close()).toString();
    }

    /**
     * Adds the classes of a Java source given, so a bean of one of them, or a class that extends one, is judged by what
     * it extends and implements.
     */
    public void add(String source) {
        Imports imports = imports(source);
        String code = NOT_CODE.matcher(source).replaceAll(" ");
        List<Declaration> declarations = declarations(code, imports.packageName());
        for (int i = 0; i < declarations.size(); i++) {
            Declaration d = declarations.get(i);
            StringBuilder reach = new StringBuilder(code.substring(d.open() + 1, d.close()));
            for (int p = d.parent(); p >= 0; p = declarations.get(p).parent()) {
                reach.append(' ').append(direct(code, declarations, p));
            }
            SourceClass c = new SourceClass(
                    d.name(), d.qualified(), supertypes(d.header()), imports, code.substring(d.open() + 1, d.close()),
                    reach.toString());
            sourceClasses.computeIfAbsent(d.qualified(), n -> new ArrayList<>()).add(c);
            bySimpleName.computeIfAbsent(d.name(), n -> new ArrayList<>()).add(c);
        }
    }

    /**
     * How a bean that the route files declare leaves the routes.
     *
     * @param name     the name of the bean
     * @param from     where it is declared, as {@link DeclaredBean#source()} gives it
     * @param created  the class of the bean when the declaration shows it ({@code return new X(...)}, the type of a
     *                 bean of the XML DSL that its constructor makes), else null
     * @param declared the type the declaration gives (the return type of a method, the type of a field), or null
     * @param why      why the declaration does not show the class, when created is null and it is known (a builder of
     *                 the XML DSL), or null
     * @param imports  the imports of its source
     * @param named    whether a step of the routes names the bean, such as {@code bean("audit")}
     */
    public Verdict bean(
            String name, String from, String created, String declared, String why, Imports imports, boolean named) {
        BeanReader.Code none = new BeanReader.Code(name, null, null, null, null);
        BeanReader.JavaBean java = new BeanReader.JavaBean(
                new DeclaredBean(name, created != null ? created : declared, from), created, declared, none);
        return bean(new RegistryBean(java, why, imports, null), named);
    }

    /**
     * A bean that the route files declare, as {@link #bean(RegistryBean, boolean)} judges it.
     *
     * @param java        the bean as {@link BeanReader#readJavaBeans(String)} reads it: its name, where it is declared,
     *                    the class its declaration shows ({@code return new X(...)}, the type of a bean of the XML DSL
     *                    that its constructor makes) or null, its declared type, and what its declaration runs: what
     *                    Camel runs of it as it binds it (an init or a destroy method, the post processing of its
     *                    annotations; for the XML DSL, a factory given arguments), what gives the CamelContext to the
     *                    code that makes it, the parameters of the method that makes it, which Camel fills from the
     *                    registry, and one whose type is a type variable, whose erasure may be {@code Object}
     * @param why         why the declaration does not show the class, when it is known (a builder of the XML DSL), or
     *                    null
     * @param imports     the imports of its source
     * @param fileContext what gives the CamelContext to code anywhere in the Java file that declares the bean, as
     *                    {@link #fileContext(String)} reads it, or null: the declaration may call that code, through a
     *                    helper method or a class of the file, which verify does not follow
     */
    public record RegistryBean(BeanReader.JavaBean java, String why, Imports imports, String fileContext) {
    }

    /**
     * How a bean that the route files declare leaves the routes, with what its declaration runs.
     *
     * @param b     the bean
     * @param named whether a step of the routes names the bean, such as {@code bean("audit")}
     * @see         #bean(String, String, String, String, String, Imports, boolean)
     */
    public Verdict bean(RegistryBean b, boolean named) {
        String name = b.java().bean().name();
        String created = b.java().created();
        String declared = b.java().declared();
        Imports imports = b.imports();
        BeanReader.Code code = b.java().code();
        String context = code.context();
        String typeVariable = code.typeVariable();
        String parameters = code.parameters();
        String init = code.init();
        String file = b.fileContext();
        String why = b.why();
        String bean = "bean " + name + ", from " + b.java().bean().source();
        Judged byDeclared = declared == null ? null : judge(declared, imports, 0, true);
        Judged byClass = created == null ? null : judge(created, imports, 0, true);
        // the route builder of a route file that a runtime also binds by an annotation of its class, such as
        // @ApplicationScoped: verify reads its routes
        boolean builder = b.java().bean().source().endsWith(" class") && byClass != null && byClass.rank() == LISTED
                && BUILDERS.contains(byClass.type());
        // a type of the list acts on every route, whether a step names the bean or not
        if (!builder && byDeclared != null && byDeclared.rank() == LISTED) {
            return new Verdict(rule(bean, byDeclared, declared), null);
        }
        if (!builder && byClass != null && byClass.rank() == LISTED) {
            return new Verdict(rule(bean, byClass, created), null);
        }
        if (builder) {
            // Camel injects every route builder whether a runtime binds it or not: its injected members are a rule of
            // the route file (injected)
            return new Verdict(null, null);
        }
        // code that gets the CamelContext runs as the bean is bound, whether a step names the bean or not
        if (context != null) {
            return new Verdict(bean + ", is made by code that gets the CamelContext (" + context + "): " + REACHES, null);
        }
        for (Judged judged : Arrays.asList(byClass, byDeclared)) {
            if (judged != null && judged.rank() == CODE) {
                return new Verdict(bean + ", " + judged.reason() + ": " + REACHES, null);
            }
        }
        String parameter = typeVariable != null
                ? typeVariable : parameters == null ? null : contextParameter(parameters, imports);
        if (parameter != null) {
            return new Verdict(
                    bean + ", is made by a method whose parameter (" + parameter + ") Camel can fill with the"
                               + " CamelContext, its registry or its type converter: " + REACHES,
                    null);
        }
        if (file != null) {
            return new Verdict(
                    bean + ", is declared in a file whose code gets the CamelContext (" + file + "), and verify does"
                               + " not follow the calls of the code that makes the bean: " + REACHES,
                    null);
        }
        if (init != null && (byClass == null || byClass.rank() == UNKNOWN)) {
            return new Verdict(
                    bean + ", " + init + ", and " + what(created, why) + ": "
                               + REACHES,
                    null);
        }
        // another type of Camel: what a step that names it uses, or a limit
        Judged camel = byClass != null && byClass.rank() == CAMEL ? byClass
                : byDeclared != null && byDeclared.rank() == CAMEL ? byDeclared : null;
        if (camel != null) {
            String rule = rule(bean, camel, camel == byClass ? created : declared);
            return named
                    ? new Verdict(
                            null, bean + ", is " + article(simpleName(camel.type())) + " "
                                  + simpleName(camel.type()) + ", and is taken to act on messages only at the"
                                  + " steps that name it, " + NOT_EVERY_ROUTE)
                    : new Verdict(rule, null);
        }
        if (byClass != null && byClass.rank() == SAFE
                || byClass == null && why == null && byDeclared != null && byDeclared.rank() == SAFE
                        && byDeclared.exact()) {
            return new Verdict(null, null);
        }
        String what = what(created, why);
        if (named) {
            return new Verdict(
                    null, bean + ", " + what + ", and is taken to act on messages only at the steps that"
                          + " name it, " + NOT_EVERY_ROUTE);
        }
        String value = declared == null
                ? null : candidates(declared, imports).stream()
                        .filter(VALUES::contains).findFirst().orElse(null);
        if (value == null && created != null) {
            // a class of a library that verify cannot read, such as the BasicDataSource of an XML bean
            for (Map.Entry<String, String> kind : VALUE_NAMES.entrySet()) {
                if (simpleName(created).endsWith(kind.getKey())) {
                    value = kind.getValue();
                }
            }
        }
        if (value != null) {
            return new Verdict(
                    null, bean + ", " + what + ", and is taken to be only " + article(simpleName(value))
                          + " " + simpleName(value) + ", which acts on no message, " + NOT_EVERY_ROUTE);
        }
        return new Verdict(bean + ", " + what + ", and no step names it: " + MAY_ACT, null);
    }

    /**
     * The first parameter of a bean method that Camel may fill with the CamelContext, its registry or its type
     * converter (CamelPostProcessorHelper.bindToRegistryParameterMapping), as written, or null: one of a type that
     * these have, such as {@code Object} or {@code Service}, a type variable, or one with {@code @BeanInject}, which
     * names any bean. A parameter with {@code @PropertyInject} or {@code @BeanConfigInject} gets a value of the
     * configuration, and one of another type a bean of the registry of that type, which is not the CamelContext.
     */
    private String contextParameter(String parameters, Imports imports) {
        Set<String> types = contextTypes();
        int depth = 0;
        int from = 0;
        List<String> split = new ArrayList<>();
        for (int i = 0; i < parameters.length(); i++) {
            char c = parameters.charAt(i);
            depth += c == '<' || c == '(' ? 1 : c == '>' || c == ')' ? -1 : 0;
            if (c == ',' && depth == 0) {
                split.add(parameters.substring(from, i));
                from = i + 1;
            }
        }
        split.add(parameters.substring(from));
        for (String parameter : split) {
            String p = parameter.strip();
            if (BEAN_INJECT.matcher(p).find()) {
                return p;
            }
            if (CONFIG_INJECT.matcher(p).find()) {
                continue;
            }
            String plain = ANNOTATION.matcher(p).replaceAll(" ").replaceAll("\\bfinal\\b", " ").strip();
            int space = plain.lastIndexOf(' ');
            String raw = raw(space < 0 ? plain : plain.substring(0, space));
            if (raw.isEmpty() || raw.endsWith("]") || raw.endsWith("...") || PRIMITIVES.contains(raw)) {
                continue;
            }
            if (raw.matches("[A-Z][A-Z0-9]?") && candidates(raw, imports).stream().noneMatch(n -> lookup.find(n) != null)) {
                // a type variable, which is an Object
                return p;
            }
            if (candidates(raw, imports).stream().anyMatch(types::contains)) {
                return p;
            }
            // a class of Camel that is aware of the CamelContext: Camel gives the bean of the registry of that type
            for (String candidate : candidates(raw, imports)) {
                Known known = lookup.find(candidate);
                if (known != null && (known.types().contains(CONTEXT_AWARE)
                        || known.types().contains("org.apache.camel.spi.HasCamelContext"))) {
                    return p;
                }
            }
            // a type of Camel that verify cannot find, which may be one of the CamelContext
            if (camel(raw, imports) && own(raw, imports) == null
                    && candidates(raw, imports).stream().noneMatch(n -> lookup.find(n) != null)) {
                return p;
            }
        }
        return null;
    }

    /** The limitation rule of a route file with a member that Camel injects with what may be the CamelContext. */
    public static String injectedRule(String injected) {
        return "a member that Camel injects as it configures the route builder (" + injected + ") may get the"
               + " CamelContext: " + REACHES;
    }

    /** Whether a type as written is of Camel by its full name or by a single type import. */
    private static boolean camel(String raw, Imports imports) {
        int dot = raw.indexOf('.');
        String first = dot < 0 ? raw : raw.substring(0, dot);
        String imported = imports.single().get(first);
        return raw.startsWith("org.apache.camel.") || imported != null && imported.startsWith("org.apache.camel.");
    }

    /** What an injected member may get, by its type. */
    private enum Reach {
        /** The bean of its type, which cannot be the CamelContext. */
        BEAN,
        /** The CamelContext, or a bean that gives it. */
        CONTEXT,
        /** A type verify cannot read, which is assumed to get a bean of its type. */
        UNREAD
    }

    /**
     * The first member of a Java source that Camel or the runtime injects ({@code @Inject}, {@code @Autowired},
     * {@code @Resource} or {@code @BeanInject}, with or without arguments, on a field, a method or a constructor) with
     * a type that gets the CamelContext or may, as "@Inject Model model", or null. Camel injects the route builders,
     * and the runtime the classes it binds, by the type of the member ({@link #reach(BeanReader.Injection, Imports)}).
     */
    public String injected(String source) {
        return injected(BeanReader.readJavaInjections(source), imports(source));
    }

    private String injected(List<BeanReader.Injection> injections, Imports imports) {
        for (BeanReader.Injection injection : injections) {
            if (reach(injection, imports) == Reach.CONTEXT) {
                return injection.annotation() + " " + injection.text();
            }
        }
        return null;
    }

    /**
     * The members of a Java source that Camel or the runtime injects with a type that verify cannot read, as
     * assumptions: each is taken to get a bean of its type, which does not reach the CamelContext.
     */
    public List<String> injectedAssumptions(String source) {
        Imports imports = imports(source);
        List<String> assumed = new ArrayList<>();
        for (BeanReader.Injection injection : BeanReader.readJavaInjections(source)) {
            List<String> unread = new ArrayList<>();
            // a type variable is a limit, not an assumption
            if (!injection.variable() && reach(injection.type(), imports, unread) == Reach.UNREAD) {
                assumed.add(unread.get(0) + " (" + injection.annotation() + " " + injection.text()
                            + "), which Camel injects, is of a class that verify cannot read, and is assumed not to"
                            + " reach the CamelContext");
            }
        }
        return assumed;
    }

    /**
     * What a member of this type may get when Camel or the runtime injects it. A primitive or an array, a class of the
     * files given that is not {@code CamelContextAware}, and a class on the class path, found by a name that is sure,
     * that is none of the types of the CamelContext Camel runs (with all its superclasses, such as
     * {@code BaseService}), its registry, its type converter or its templates, and is not {@code CamelContextAware},
     * get the bean of their type. Such a type, a {@code CamelContextAware} class, or a type variable, whose erasure may
     * be {@code Object}, get the CamelContext or may. A class that verify cannot read, or that only an import on demand
     * gives, is unread.
     */
    private Reach reach(BeanReader.Injection injection, Imports imports) {
        if (injection.variable() && !injection.type().strip().endsWith("]")) {
            // a type variable, whose erasure may be Object
            return Reach.CONTEXT;
        }
        return reach(injection.type(), imports, new ArrayList<>());
    }

    /**
     * What a member of this type as written may get, adding the simple name of each class verify cannot read to
     * {@code unread}. Spring and Quarkus resolve the type argument of a wrapper ({@code Optional}, {@code List},
     * {@code Set}, {@code Collection}, {@code Iterable}, the value of a {@code Map}, {@code Provider},
     * {@code Instance}, {@code ObjectProvider}, {@code ObjectFactory}, {@code Supplier}), so that is judged the same
     * way; a wrapper with no type argument, or a wildcard, is of {@code Object}.
     */
    private Reach reach(String type, Imports imports, List<String> unread) {
        String raw = raw(type);
        if (raw.isEmpty() || type.strip().endsWith("]") || PRIMITIVES.contains(raw)) {
            return Reach.BEAN;
        }
        Owned owned = own(raw, imports);
        if (WRAPPERS.contains(simpleName(raw)) && owned == null) {
            List<String> arguments = typeArguments(type);
            if (arguments.isEmpty()) {
                return Reach.CONTEXT;
            }
            Reach worst = Reach.BEAN;
            for (String argument : simpleName(raw).equals("Map") && arguments.size() == 2
                    ? arguments.subList(1, 2) : arguments) {
                String a = argument.strip();
                Reach reached = a.equals("?") || a.startsWith("? super ")
                        ? Reach.CONTEXT : reach(a.startsWith("? extends ") ? a.substring(10) : a, imports, unread);
                worst = worse(worst, reached);
            }
            return worst;
        }
        if (owned != null) {
            if (!owned.sure()) {
                unread.add(simpleName(raw));
                return Reach.UNREAD;
            }
            return judge(raw, imports, 0, false).aware() ? Reach.CONTEXT : Reach.BEAN;
        }
        Set<String> onDemand = onDemand(raw, imports);
        Set<String> exposing = contextExposing();
        if (candidates(raw, imports).stream().anyMatch(exposing::contains)) {
            // a type of the CamelContext, even when the class path of the CLI does not have it
            return Reach.CONTEXT;
        }
        for (String candidate : candidates(raw, imports)) {
            Known known = lookup.find(candidate);
            if (known != null) {
                if (known.types().contains(CONTEXT_AWARE)
                        || known.types().contains("org.apache.camel.spi.HasCamelContext")) {
                    return Reach.CONTEXT;
                }
                if (onDemand.contains(candidate)) {
                    unread.add(simpleName(raw));
                    return Reach.UNREAD;
                }
                return Reach.BEAN;
            }
        }
        if (raw.matches("[A-Z][A-Z0-9]?")) {
            // a type variable that the source does not show, such as one of an outer class
            return Reach.CONTEXT;
        }
        unread.add(simpleName(raw));
        return Reach.UNREAD;
    }

    /** The worse of two: the CamelContext, then a class verify cannot read, then a bean. */
    private static Reach worse(Reach a, Reach b) {
        if (a == Reach.CONTEXT || b == Reach.CONTEXT) {
            return Reach.CONTEXT;
        }
        return a == Reach.UNREAD || b == Reach.UNREAD ? Reach.UNREAD : Reach.BEAN;
    }

    /** The type arguments of a type as written, split at the commas outside brackets; empty when it has none. */
    private static List<String> typeArguments(String type) {
        int open = type.indexOf('<');
        int close = type.lastIndexOf('>');
        List<String> arguments = new ArrayList<>();
        if (open < 0 || close < open) {
            return arguments;
        }
        int depth = 0;
        int from = open + 1;
        for (int i = open + 1; i < close; i++) {
            char c = type.charAt(i);
            depth += c == '<' ? 1 : c == '>' ? -1 : 0;
            if (c == ',' && depth == 0) {
                arguments.add(type.substring(from, i));
                from = i + 1;
            }
        }
        arguments.add(type.substring(from, close));
        return arguments;
    }

    /**
     * The types that Camel may inject the CamelContext, its registry, its type converter or a template as: those of
     * {@link #contextTypes()}, and every superclass and interface of the CamelContext that Camel runs, read from the
     * class path, as an injector tests the class of the CamelContext it has.
     */
    private Set<String> contextExposing() {
        Set<String> types = contextTypes();
        for (String context : CONTEXT_CLASSES) {
            types.add(context);
            Known known = lookup.find(context);
            if (known != null) {
                types.addAll(known.types());
            }
        }
        return types;
    }

    /**
     * The types that the CamelContext, its registry or its type converter have, by their full name: those that
     * {@code CamelPostProcessorHelper.bindToRegistryParameterMapping} gives them to, and those of the CamelContext that
     * Camel runs, which a {@code @BeanInject} gets.
     */
    private Set<String> contextTypes() {
        Set<String> types = new HashSet<>(
                Set.of(
                        "java.lang.Object", "java.lang.AutoCloseable", "org.apache.camel.CamelContextLifecycle",
                        "org.apache.camel.RuntimeConfiguration", "org.apache.camel.CatalogCamelContext",
                        "org.apache.camel.model.ModelCamelContext", "org.apache.camel.model.Model",
                        "org.apache.camel.Suspendable", "org.apache.camel.spi.BeanRepository",
                        "org.apache.camel.ProducerTemplate", "org.apache.camel.FluentProducerTemplate",
                        "org.apache.camel.ConsumerTemplate"));
        for (String type : List.of(
                "org.apache.camel.CamelContext", "org.apache.camel.spi.Registry", "org.apache.camel.TypeConverter")) {
            types.add(type);
            Known known = lookup.find(type);
            if (known != null) {
                types.addAll(known.types());
            }
        }
        return types;
    }

    private static String what(String created, String why) {
        return created != null
                ? "is of a class that verify cannot read (" + simpleName(created) + ")"
                : "gives no class that verify can read (" + (why != null ? why : "the source does not show it") + ")";
    }

    /**
     * The classes of a Java source that Camel may apply to every route when they are beans, by the types they extend or
     * implement, as "Name, when it is a bean, is an InterceptStrategy: ...". The source must be added first
     * ({@link #add}). A route builder, which the class of a route file is, is left out.
     *
     * @param source       the Java source
     * @param routeBuilder whether a class that is a route builder is of the list: false for a route file, whose route
     *                     builders verify reads
     */
    public List<String> classes(String source, boolean routeBuilder) {
        Imports imports = imports(source);
        List<String> found = new ArrayList<>();
        String code = NOT_CODE.matcher(source).replaceAll(" ");
        List<Declaration> declarations = declarations(code, imports.packageName());
        for (int i = 0; i < declarations.size(); i++) {
            Declaration d = declarations.get(i);
            Matcher endpoints = ENDPOINTS.matcher(direct(code, declarations, i));
            if (endpoints.find()) {
                found.add(d.name() + " has " + article(endpoints.group(1)) + " @" + endpoints.group(1)
                          + " member, which Camel makes a consumer or a producer of an endpoint of its own when the"
                          + " class is a route builder or a bean that Camel post-processes, so the messages of a route"
                          + " can be taken or sent where verify does not see");
            }
            if (BOUND.matcher(code.substring(d.start(), d.open())).find()) {
                // a class with @BindToRegistry, which Camel binds as a bean of its own
                Judged judged = judge(d.qualified(), imports, 0, true);
                if (judged.rank() == CODE) {
                    found.add(d.name() + ", which Camel binds as a bean by its @BindToRegistry, " + judged.reason()
                              + ": " + REACHES);
                    continue;
                }
            }
            Judged worst = new Judged(SAFE, null, false);
            boolean builder = false;
            for (String supertype : supertypes(d.header())) {
                Judged judged = judge(supertype, imports, 0, false);
                if (!routeBuilder && judged.rank() == LISTED && BUILDERS.contains(judged.type())) {
                    builder = true;
                } else {
                    worst = worst.worst(judged);
                }
            }
            if ((worst.rank() == CAMEL || worst.rank() == LISTED) && !(builder && BUILDERS.contains(worst.type()))) {
                found.add(d.name() + ", when it is a bean, " + effect(worst, simpleName(worst.type())));
            }
        }
        return found;
    }

    private static String rule(String bean, Judged judged, String written) {
        return bean + ", " + effect(judged, simpleName(written));
    }

    /** What a class of the list, or of another type of Camel, is, and what it can do. */
    private static String effect(Judged judged, String written) {
        String type = simpleName(judged.type());
        String is = "is " + article(type) + " " + type + (type.equals(written) ? "" : " (" + written + ")");
        if (judged.rank() == LISTED) {
            return is + ", which Camel takes from the registry by its type and applies to every route: it "
                   + TYPES.get(judged.type());
        }
        return is + ", a type of Camel that verify does not know to leave the messages alone: " + MAY_ACT;
    }

    /**
     * What verify tells of a type as a source writes it, in a source with these imports.
     *
     * @param code whether the code of a class of the files given is read too, for what gives it the CamelContext
     */
    private Judged judge(String type, Imports imports, int depth, boolean code) {
        String raw = raw(type);
        if (raw.isEmpty()) {
            return new Judged(UNKNOWN, null, false);
        }
        if (raw.endsWith("[]") || PRIMITIVES.contains(raw)) {
            return new Judged(SAFE, null, true);
        }
        Owned own = own(raw, imports);
        if (own != null) {
            // a name that Java may take for a class that is not given, by an import on demand, may be either
            Judged worst = new Judged(own.sure() ? SAFE : UNKNOWN, null, false);
            for (SourceClass c : own.classes()) {
                String reaches = code ? reaches(c, new HashSet<>(Set.of(c.qualified()))) : null;
                if (reaches != null) {
                    worst = worst.worst(new Judged(
                            CODE, null, false, false,
                            "is of " + c.name() + ", a class of the files given whose code can get the CamelContext ("
                                                      + reaches + ")"));
                }
                for (String supertype : c.supertypes()) {
                    // a class of the sources that extends itself, through others, is not followed for good
                    Judged judged = depth > 16
                            ? new Judged(UNKNOWN, null, false)
                            : judge(supertype, c.imports(), depth + 1, code);
                    if (code && judged.aware()) {
                        judged = new Judged(
                                CODE, null, false, false,
                                "is of " + c.name() + ", a class of the files given that is CamelContextAware ("
                                                          + simpleName(supertype)
                                                          + "), so Camel gives it the CamelContext as it binds it");
                    }
                    worst = worst.worst(judged);
                }
            }
            return worst;
        }
        Set<String> onDemand = onDemand(raw, imports);
        for (String candidate : candidates(raw, imports)) {
            Known known = lookup.find(candidate);
            Judged judged = known != null ? judge(known)
                    : candidate.indexOf('.') >= 0 && RepositoryClasses.find(candidate).isPresent()
                            ? new Judged(SAFE, null, false)
                    : null;
            if (judged != null) {
                // as for a class of the files given (own), a class that only an import on demand gives is not sure:
                // a class of the same package that is not given would be taken first
                return judged.rank() == SAFE && onDemand.contains(candidate) ? new Judged(UNKNOWN, null, false) : judged;
            }
        }
        if (raw.indexOf('.') < 0 && RepositoryClasses.find(raw).isPresent()) {
            return new Judged(SAFE, null, false);
        }
        String byName = typeOf(raw);
        return byName != null ? new Judged(LISTED, byName, false) : new Judged(UNKNOWN, null, false);
    }

    private static Judged judge(Known known) {
        // the closest type of the list: a RouteBuilder is one, not only a RoutesBuilder
        for (String type : known.types()) {
            if (TYPES.containsKey(type)) {
                return new Judged(LISTED, type, known.exact());
            }
        }
        for (String type : known.types()) {
            if (known.interfaces().contains(type) && type.startsWith("org.apache.camel.") && !ALLOWED.contains(type)) {
                return new Judged(CAMEL, type, known.exact());
            }
        }
        // a class of Camel that is CamelContextAware runs only the code of Camel with it, but a class of the files
        // given that extends it does not
        return new Judged(SAFE, null, known.exact(), known.types().contains(CONTEXT_AWARE), null);
    }

    /**
     * What gives the code of a class of the files given the CamelContext, as written, or null: in its code, or in the
     * code of the other classes of the files given that its body names.
     */
    private String reaches(SourceClass c, Set<String> seen) {
        String context = context(c.code());
        if (context == null) {
            context = injected(BeanReader.readJavaInjections("class " + c.name() + " {" + c.code() + "}"), c.imports());
        }
        if (context != null) {
            return context;
        }
        Matcher names = IDENTIFIER.matcher(c.body());
        while (names.find()) {
            for (SourceClass other : bySimpleName.getOrDefault(names.group(), List.of())) {
                if (seen.size() < 64 && seen.add(other.qualified())) {
                    String reaches = reaches(other, seen);
                    if (reaches != null) {
                        return reaches;
                    }
                }
            }
        }
        return null;
    }

    /**
     * The classes of the files given that a name stands for, in a source with these imports, as Java resolves it: a
     * class the source declares, a single type import, a class of the same package, then the imports on demand; a
     * qualified name by its first name the same way, else as a full name. Null when it is none of them.
     */
    private Owned own(String raw, Imports imports) {
        String name = raw.replace('$', '.');
        int dot = name.indexOf('.');
        String first = dot < 0 ? name : name.substring(0, dot);
        String rest = dot < 0 ? "" : name.substring(dot);
        String resolved = imports.declared().get(first);
        if (resolved == null) {
            resolved = imports.single().get(first);
        }
        if (resolved == null) {
            String same = imports.packageName().isEmpty() ? first : imports.packageName() + "." + first;
            resolved = sourceClasses.containsKey(same) ? same : null;
        }
        if (resolved != null) {
            List<SourceClass> found = sourceClasses.get(resolved + rest);
            return found == null ? null : new Owned(found, true);
        }
        if (dot >= 0 && sourceClasses.containsKey(name)) {
            return new Owned(sourceClasses.get(name), true);
        }
        for (String wildcard : imports.wildcards()) {
            List<SourceClass> found = sourceClasses.get(wildcard + "." + name);
            if (found != null) {
                // a class of the same package that is not given would be taken first
                return new Owned(found, false);
            }
        }
        return null;
    }

    /** The full names that a class name as written may stand for, in a source with these imports. */
    private static List<String> candidates(String raw, Imports imports) {
        List<String> names = new ArrayList<>();
        int dot = raw.indexOf('.');
        if (dot >= 0) {
            String first = raw.substring(0, dot);
            if (imports.single().containsKey(first)) {
                nested(imports.single().get(first) + raw.substring(dot), names);
            }
            nested(raw, names);
        } else if (imports.single().containsKey(raw)) {
            nested(imports.single().get(raw), names);
        } else {
            if (!imports.packageName().isEmpty()) {
                names.add(imports.packageName() + "." + raw);
            }
            for (String wildcard : imports.wildcards()) {
                nested(wildcard + "." + raw, names);
            }
            names.add("java.lang." + raw);
        }
        return names;
    }

    /** The full names of {@link #candidates(String, Imports)} that only an import on demand gives. */
    private static Set<String> onDemand(String raw, Imports imports) {
        if (raw.indexOf('.') >= 0 || imports.single().containsKey(raw)) {
            return Set.of();
        }
        List<String> names = new ArrayList<>();
        for (String wildcard : imports.wildcards()) {
            nested(wildcard + "." + raw, names);
        }
        return new HashSet<>(names);
    }

    /**
     * A full name, then the same with the last dots as the {@code $} of nested classes ({@code a.B.C}, {@code a.B$C}).
     */
    private static void nested(String name, List<String> names) {
        String n = name;
        names.add(n);
        for (int i = n.lastIndexOf('.'); i > 0; i = n.lastIndexOf('.', i - 1)) {
            if (!Character.isUpperCase(n.charAt(i + 1)) || n.lastIndexOf('.', i - 1) < 0) {
                break;
            }
            n = n.substring(0, i) + "$" + n.substring(i + 1);
            names.add(n);
        }
    }

    /** The type of the list that a simple name is named as: the type, the longest it ends with, or a base of Camel. */
    private static String typeOf(String raw) {
        String simple = simpleName(raw);
        if (BASES.containsKey(simple)) {
            return BASES.get(simple);
        }
        String found = null;
        for (String type : TYPES.keySet()) {
            String name = simpleName(type);
            if (simple.endsWith(name) && (found == null || name.length() > simpleName(found).length())) {
                found = type;
            }
        }
        return found;
    }

    /** The supertypes of a class header, as written, without type arguments. */
    private static List<String> supertypes(String header) {
        // without the type parameters and arguments, so a bound (<T extends X>) is not a supertype
        String h = header;
        for (String before = ""; !before.equals(h);) {
            before = h;
            h = TYPE_ARGUMENTS.matcher(h).replaceAll(" ");
        }
        List<String> names = new ArrayList<>();
        Matcher supertypes = SUPERTYPES.matcher(h);
        if (supertypes.find()) {
            Matcher name = NAME.matcher(supertypes.group(1).replaceAll("\\b(?:extends|implements)\\b", " "));
            while (name.find()) {
                names.add(name.group());
            }
        }
        return names;
    }

    /** A class name as written, without its type arguments or white space. */
    private static String raw(String type) {
        String raw = type.contains("<") ? type.substring(0, type.indexOf('<')) : type;
        return raw.strip();
    }

    /** The simple name of a class: without its package, its outer class, its type arguments or brackets. */
    private static String simpleName(String type) {
        String raw = raw(type).replace("[]", "");
        raw = raw.substring(raw.lastIndexOf('.') + 1);
        return raw.substring(raw.lastIndexOf('$') + 1);
    }

    private static String article(String type) {
        return "AEIOU".indexOf(type.charAt(0)) >= 0 ? "an" : "a";
    }

    private static Map<String, String> ordered(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return Collections.unmodifiableMap(map);
    }
}
