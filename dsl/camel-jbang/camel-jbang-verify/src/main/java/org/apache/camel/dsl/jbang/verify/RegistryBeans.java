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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The types of bean that Camel takes from the registry by their type, with no route naming them, and applies to every
 * route, with what each may do to a message that the models do not have.
 * <p>
 * Camel Main looks most of them up once, while it configures the {@code CamelContext}
 * ({@code DefaultConfigurationConfigurer.afterConfigure}): an {@code InterceptStrategy}, a {@code RoutePolicyFactory},
 * an {@code EventNotifier}, a {@code LifecycleStrategy}, a {@code ProcessorFactory} and the like. Spring Boot calls the
 * same method with its beans. Camel itself looks up the others as it builds and starts the routes: a
 * {@code ComponentCustomizer} as each component is made, a {@code RouteBuilderLifecycleStrategy} as each route builder
 * is configured, the {@code OnCamelContextStarted} handlers and the like as the {@code CamelContext} starts, and the
 * route builders, whose routes it adds. Whether a bean of a route file is bound before Camel Main looks the first ones
 * up depends on the runtime and the DSL ({@code camel run} binds the beans of an XML DSL file before, and those of a
 * {@code @BindToRegistry} method of a Java route builder after), so each of these types is a limitation rule of every
 * route, however the bean is declared.
 * <p>
 * A bean is of one of these types when its class, or the type its declaration gives (the return type of a
 * {@code @BindToRegistry} method, which may return a lambda), is named as one: the type itself, a class whose simple
 * name ends with the name of the type ({@code AuditInterceptStrategy}, {@code DefaultShutdownStrategy}), or a base
 * class of Camel for it ({@code EventNotifierSupport}). A class of Camel, of the JDK or of Jakarta EE that is not named
 * as one is taken not to be one, as Camel names its classes so; the tracers are the exception ({@code Tracer} of
 * camel-tracing is a {@code RoutePolicyFactory}), and they only record what happens. A bean of any other class, or of a
 * type that any bean has ({@code Object}, {@code Service}), or that gives no class, is taken not to be one either, and
 * the Assumed line says so.
 * <p>
 * Not in the list, as they only observe or name what happens, or act only through an option or a step that is a
 * limitation rule of its own: {@code TypeConverters}, {@code LogListener}, {@code Tracer}, {@code BacklogTracer},
 * {@code MessageHistoryFactory}, {@code NodeIdFactory}, {@code UuidGenerator}, {@code StartupStepRecorder},
 * {@code EventFactory}, {@code ManagementObjectNameStrategy}, {@code RuntimeEndpointRegistry},
 * {@code EndpointServiceRegistry}, the health checks and dev consoles, the vault configurations, the
 * {@code ThreadPoolProfile}s, {@code DataFormatCustomizer}, {@code LanguageCustomizer}, {@code CamelClusterService}
 * (which a master consumer or a clustered route policy uses), {@code VariableRepositoryFactory}, and a
 * {@code RoutePolicy}, which Camel applies only to a route that names it ({@code routePolicy}, a limitation rule).
 */
public final class RegistryBeans {

    private static final String RUNS_CODE = "runs code as the CamelContext starts or stops, which may change or stop"
                                            + " the routes";
    private static final String THREADS = "makes the thread pools of the routes, such as those of seda, which may reject"
                                          + " their tasks";
    private static final String PLACEHOLDERS = "gives the values of the property placeholders, which verify reads from"
                                               + " the properties files";
    private static final String CLASSES = "finds the classes of the components and languages by their name, and may give"
                                          + " others";
    private static final String ROUTES = "adds routes or route configurations that verify does not read";

    /** The types, by their simple name, with what a bean of each may do. */
    private static final Map<String, String> TYPES = ordered(
            "InterceptStrategy", "wraps every step of every route, and may skip, repeat or replace it",
            "RoutePolicyFactory", "gives every route a route policy, which may stop or suspend it",
            "ProcessorFactory", "may replace the processor of any step",
            "EndpointStrategy", "may replace any endpoint that the routes use",
            "ModelLifecycleStrategy", "may change any route before it is built",
            "RouteBuilderLifecycleStrategy", "may change the routes of every route builder",
            "LifecycleStrategy", "is called as the routes and their consumers are added, and may change or stop them",
            "ComponentCustomizer", "configures every component, such as file and seda, in ways the models do not read",
            "UnitOfWorkFactory", "makes the unit of work of every exchange, which runs what is done when the exchange"
                                 + " completes, such as the commit of a file",
            "ExchangeFactory", "makes the exchanges of every consumer",
            "EventNotifier", "is told of every exchange and route event, and may act on them",
            "ManagementStrategy", "holds the event notifiers, and is told of every event as they are",
            "CamelContextCustomizer", "may change anything in the CamelContext",
            "OnCamelContextInitializing", RUNS_CODE,
            "OnCamelContextInitialized", RUNS_CODE,
            "OnCamelContextStarting", RUNS_CODE,
            "OnCamelContextStarted", RUNS_CODE,
            "OnCamelContextStopping", RUNS_CODE,
            "OnCamelContextStopped", RUNS_CODE,
            "MainListener", "runs code as Camel Main configures and starts Camel, which may change the routes",
            "RouteController", "decides when the routes start and stop",
            "ShutdownStrategy", "decides how the routes stop, and what happens to the exchanges in flight",
            "InflightRepository", "counts the exchanges in flight that a graceful stop waits for",
            "ExecutorServiceManager", THREADS,
            "ThreadPoolFactory", THREADS,
            "ReactiveExecutor", "runs the asynchronous work of every exchange",
            "PropertiesComponent", PLACEHOLDERS,
            "PropertiesSource", PLACEHOLDERS,
            "ClassResolver", CLASSES,
            "FactoryFinderResolver", CLASSES,
            "Debugger", "may stop or change an exchange at a breakpoint",
            "RoutesBuilder", ROUTES,
            "RouteBuilder", ROUTES,
            "RouteConfigurationsBuilder", ROUTES,
            "RouteConfigurationBuilder", ROUTES);

    /** The route builders, which a route file is: as the class of a route file, they are read. */
    private static final Set<String> BUILDERS = Set.of(
            "RoutesBuilder", "RouteBuilder", "RouteConfigurationsBuilder", "RouteConfigurationBuilder");

    /** The base classes of Camel for the types, whose name does not end with the name of the type. */
    private static final Map<String, String> BASES = Map.of(
            "EventNotifierSupport", "EventNotifier",
            "SimpleEventNotifierSupport", "EventNotifier",
            "LifecycleStrategySupport", "LifecycleStrategy",
            "MainListenerSupport", "MainListener");

    /** The types that any bean may have, such as {@code Object}: a bean of one may be of any type of the list. */
    private static final Set<String> GENERAL = Set.of(
            "Object", "AutoCloseable", "Closeable", "Serializable", "Cloneable", "EventListener", "Service",
            "StaticService", "ShutdownableService", "SuspendableService", "StatefulService", "Ordered",
            "CamelContextAware", "ServiceSupport", "BaseService");

    /** The packages whose classes are judged by their name. */
    private static final List<String> NAMED = List.of("org.apache.camel.", "java.", "javax.", "jakarta.");

    /** The header of a class: its kind, its name, and what follows up to its body. */
    private static final Pattern CLASS = Pattern.compile(
            "\\b(?:class|interface|record|enum)\\s+([A-Za-z_$][\\w$]*)([^{;]*)\\{");
    private static final Pattern SUPERTYPES = Pattern.compile("\\b(?:extends|implements)\\b(.*?)(?=\\bpermits\\b|$)");
    private static final Pattern TYPE_ARGUMENTS = Pattern.compile("<[^<>]*>");
    private static final Pattern NAME = Pattern.compile("[A-Za-z_$][\\w$.]*");
    private static final Pattern NOT_CODE = Pattern.compile(
            "//[^\\n]*|/\\*.*?\\*/|\"\"\"(\\\\.|[^\\\\])*?\"\"\"|\"(\\\\.|[^\"\\\\\\n])*\"|'(\\\\.|[^'\\\\\\n])*'",
            Pattern.DOTALL);

    private RegistryBeans() {
    }

    /**
     * The simple names of the types of the list, in order.
     */
    public static Set<String> types() {
        return TYPES.keySet();
    }

    /**
     * The type of the list that a class or interface is named as, by its simple name: the type, the longest type its
     * name ends with, or the type of a base class of Camel; null when it is none of them.
     *
     * @param type a class as written or as a {@link DeclaredBean} gives it ({@code com.acme.Hooks$Audit},
     *             {@code List<String>}), or null
     */
    public static String typeOf(String type) {
        String simple = simpleName(type);
        if (simple == null) {
            return null;
        }
        if (BASES.containsKey(simple)) {
            return BASES.get(simple);
        }
        String found = null;
        for (String name : TYPES.keySet()) {
            if (simple.endsWith(name) && (found == null || name.length() > found.length())) {
                found = name;
            }
        }
        return found;
    }

    /**
     * The limitation rule of a bean that the route files declare when it is of a type of the list, by its class or by
     * the type its declaration gives; null otherwise.
     *
     * @param bean     the bean, with its class
     * @param declared the type its declaration gives, which may differ from its class (a method that returns a
     *                 {@code new X()} of a subclass), or null
     */
    public static String rule(DeclaredBean bean, String declared) {
        String type = typeOf(bean.type());
        String written = bean.simpleType();
        if (type == null) {
            type = typeOf(declared);
            written = simpleName(declared);
        }
        if (type == null) {
            return null;
        }
        return "bean " + bean.name() + ", from " + bean.source() + ", is " + article(type) + " " + type
               + (type.equals(written) ? "" : " (" + written + ")") + ", which Camel takes from the registry for every"
               + " route: it " + TYPES.get(type) + ", which the models do not have";
    }

    /**
     * The assumption of a bean that the route files declare and that may be of a type of the list as far as verify can
     * tell: it gives no class, or its class is not of Camel, of the JDK or of Jakarta EE, or is a type that any bean
     * has ({@code Object}); null for a bean of the list ({@link #rule}) or a bean known not to be of it.
     *
     * @param bean     the bean, with its class
     * @param declared the type its declaration gives, or null
     */
    public static String assumption(DeclaredBean bean, String declared) {
        if (rule(bean, declared) != null || named(bean.type()) || named(declared)) {
            return null;
        }
        return "bean " + bean.name() + ", from " + bean.source()
               + (bean.type() == null
                       ? ", gives no class" : ", is of a class the model does not know (" + bean.simpleType() + ")")
               + " and is taken not to be of a type that Camel takes from the registry for every route, such as an"
               + " InterceptStrategy, a RoutePolicyFactory or an EventNotifier";
    }

    /**
     * The classes a Java source declares that are of a type of the list, by the types they extend or implement, as
     * "Name is an InterceptStrategy: ...". A route builder, which the class of a route file is, is left out.
     *
     * @param source       the Java source
     * @param routeBuilder whether a class that is a route builder is of the list: false for a route file, whose route
     *                     builders verify reads
     */
    public static List<String> classes(String source, boolean routeBuilder) {
        List<String> found = new ArrayList<>();
        Matcher m = CLASS.matcher(NOT_CODE.matcher(source).replaceAll(" "));
        while (m.find()) {
            // without the type parameters and arguments, so a bound (<T extends X>) is not a supertype
            String header = m.group(2);
            for (String before = ""; !before.equals(header);) {
                before = header;
                header = TYPE_ARGUMENTS.matcher(header).replaceAll(" ");
            }
            Matcher supertypes = SUPERTYPES.matcher(header);
            if (!supertypes.find()) {
                continue;
            }
            Matcher name = NAME.matcher(supertypes.group(1));
            while (name.find()) {
                String type = typeOf(name.group());
                if (type != null && (routeBuilder || !BUILDERS.contains(type))) {
                    found.add(m.group(1) + " is " + article(type) + " " + type + ", which Camel takes from the registry"
                              + " for every route when it is a bean: it " + TYPES.get(type)
                              + ", which the models do not have");
                    break;
                }
            }
        }
        return found;
    }

    /**
     * Whether a type is judged by its name: of Camel, of the JDK or of Jakarta EE (with its package, or a class of
     * {@code java.lang} or a primitive by its simple name), and not a type that any bean has.
     */
    private static boolean named(String type) {
        String simple = simpleName(type);
        if (simple == null || GENERAL.contains(simple)) {
            return false;
        }
        String raw = type.contains("<") ? type.substring(0, type.indexOf('<')).strip() : type.strip();
        return NAMED.stream().anyMatch(raw::startsWith) || RepositoryClasses.platform(raw)
                || RepositoryClasses.find(raw).isPresent();
    }

    /** The simple name of a class as written: without its package, its outer class, its type arguments or brackets. */
    private static String simpleName(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        String raw = type.contains("<") ? type.substring(0, type.indexOf('<')) : type;
        raw = raw.replace("[]", "").strip();
        raw = raw.substring(raw.lastIndexOf('.') + 1);
        raw = raw.substring(raw.lastIndexOf('$') + 1);
        return raw.isEmpty() ? null : raw;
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
