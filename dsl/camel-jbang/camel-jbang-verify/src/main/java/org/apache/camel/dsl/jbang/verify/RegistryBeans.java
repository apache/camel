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
import java.util.HashMap;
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
 * <li>a class of the Java sources given, whose supertypes are all allowed, or which has none (a plain object);</li>
 * <li>a class on the class path of verify (Camel, the JDK, the libraries of the CLI), looked up without initialising it
 * ({@link Lookup}), none of whose interfaces of Camel is a type of the list, or any other type of Camel than the few of
 * {@code ALLOWED} (the steps a route names, such as a {@code Processor}, the repositories, and the life cycle of a
 * service);</li>
 * <li>a repository class that verify models ({@link RepositoryClasses});</li>
 * <li>or a final class of the JDK, a primitive or an array, when the declaration gives no other class.</li>
 * </ul>
 * A bean whose class verify cannot tell (a class of the project it does not read, a lambda, a bean made by a builder, a
 * factory or a script) is a limitation rule of every route too, unless a step of the routes names it (then it is taken
 * as what that step uses), or it is declared as a data source or the like ({@code VALUES}): the Assumed line then names
 * it. A type that verify cannot resolve is judged by its simple name only to say which type of the list it is.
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

    /** The imports of a Java source, to resolve the names of its classes. */
    public record Imports(String packageName, Map<String, String> single, List<String> wildcards) {
        public static final Imports NONE = new Imports("", Map.of(), List.of());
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
                                                  + " would";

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
     * route policy (Camel applies one only to a route that names it, which is a limitation rule of its own), and the
     * life cycle of a service. Camel takes none of them from the registry for every route.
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
            "org.apache.camel.spi.HasId", "org.apache.camel.Ordered");

    /**
     * The types of bean that hold a connection to a system outside Camel, and that Camel gives only to the options that
     * name them or to a component that uses them: a bean declared as one, of a class that verify cannot read, is taken
     * as one, and the Assumed line says so.
     */
    private static final Set<String> VALUES = Set.of(
            "javax.sql.DataSource", "jakarta.persistence.EntityManagerFactory",
            "javax.persistence.EntityManagerFactory", "jakarta.jms.ConnectionFactory", "javax.jms.ConnectionFactory");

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
    private static final Pattern NOT_CODE = Pattern.compile(
            "//[^\\n]*|/\\*.*?\\*/|\"\"\"(\\\\.|[^\\\\])*?\"\"\"|\"(\\\\.|[^\"\\\\\\n])*\"|'(\\\\.|[^'\\\\\\n])*'",
            Pattern.DOTALL);

    private static final int SAFE = 0;
    private static final int UNKNOWN = 1;
    private static final int CAMEL = 2;
    private static final int LISTED = 3;

    /** What verify tells of a class: its rank, the type of Camel that makes it so, and whether it is exact. */
    private record Judged(int rank, String type, boolean exact) {
        Judged worst(Judged other) {
            return other.rank > rank ? other : this;
        }
    }

    /** A class of a Java source given: its name, the supertypes as written, and the imports of its source. */
    private record SourceClass(String name, String packageName, List<String> supertypes, Imports imports) {
    }

    private final Lookup lookup;
    private final Map<String, List<SourceClass>> sourceClasses = new HashMap<>();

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
        return new Imports(packageName, single, wildcards);
    }

    /**
     * Adds the classes of a Java source given, so a bean of one of them, or a class that extends one, is judged by what
     * it extends and implements.
     */
    public void add(String source) {
        Imports imports = imports(source);
        Matcher m = CLASS.matcher(NOT_CODE.matcher(source).replaceAll(" "));
        while (m.find()) {
            sourceClasses.computeIfAbsent(m.group(1), n -> new ArrayList<>())
                    .add(new SourceClass(m.group(1), imports.packageName(), supertypes(m.group(2)), imports));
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
        String bean = "bean " + name + ", from " + from;
        Judged byDeclared = declared == null ? null : judge(declared, imports, 0);
        Judged byClass = created == null ? null : judge(created, imports, 0);
        // a type of the list acts on every route, whether a step names the bean or not
        if (byDeclared != null && byDeclared.rank() == LISTED) {
            return new Verdict(rule(bean, byDeclared, declared), null);
        }
        if (byClass != null && byClass.rank() == LISTED) {
            return new Verdict(rule(bean, byClass, created), null);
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
        String what = created != null
                ? "is of a class that verify cannot read (" + simpleName(created) + ")"
                : "gives no class that verify can read (" + (why != null ? why : "the source does not show it") + ")";
        if (named) {
            return new Verdict(
                    null, bean + ", " + what + ", and is taken to act on messages only at the steps that"
                          + " name it, " + NOT_EVERY_ROUTE);
        }
        String value = declared == null
                ? null : candidates(declared, imports).stream()
                        .filter(VALUES::contains).findFirst().orElse(null);
        if (value != null) {
            return new Verdict(
                    null, bean + ", " + what + ", and is taken to be only " + article(simpleName(value))
                          + " " + simpleName(value) + ", which acts on no message, " + NOT_EVERY_ROUTE);
        }
        return new Verdict(bean + ", " + what + ", and no step names it: " + MAY_ACT, null);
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
        Matcher m = CLASS.matcher(NOT_CODE.matcher(source).replaceAll(" "));
        while (m.find()) {
            Judged worst = new Judged(SAFE, null, false);
            boolean builder = false;
            for (String supertype : supertypes(m.group(2))) {
                Judged judged = judge(supertype, imports, 0);
                if (!routeBuilder && judged.rank() == LISTED && BUILDERS.contains(judged.type())) {
                    builder = true;
                } else {
                    worst = worst.worst(judged);
                }
            }
            if (worst.rank() >= CAMEL && !(builder && BUILDERS.contains(worst.type()))) {
                found.add(m.group(1) + ", when it is a bean, " + effect(worst, simpleName(worst.type())));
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

    /** What verify tells of a type as a source writes it, in a source with these imports. */
    private Judged judge(String type, Imports imports, int depth) {
        String raw = raw(type);
        if (raw.isEmpty()) {
            return new Judged(UNKNOWN, null, false);
        }
        if (raw.endsWith("[]") || PRIMITIVES.contains(raw)) {
            return new Judged(SAFE, null, true);
        }
        List<SourceClass> own = own(raw, imports);
        if (!own.isEmpty()) {
            Judged worst = new Judged(SAFE, null, false);
            for (SourceClass c : own) {
                for (String supertype : c.supertypes()) {
                    // a class of the sources that extends itself, through others, is not followed for good
                    worst = worst.worst(depth > 16
                            ? new Judged(UNKNOWN, null, false)
                            : judge(supertype, c.imports(), depth + 1));
                }
            }
            return worst;
        }
        for (String candidate : candidates(raw, imports)) {
            Known known = lookup.find(candidate);
            if (known != null) {
                return judge(known);
            }
            if (candidate.indexOf('.') >= 0 && RepositoryClasses.find(candidate).isPresent()) {
                return new Judged(SAFE, null, false);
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
        return new Judged(SAFE, null, known.exact());
    }

    /** The classes of the sources given that a name may be, in a source with these imports. */
    private List<SourceClass> own(String raw, Imports imports) {
        String simple = simpleName(raw);
        List<SourceClass> found = new ArrayList<>();
        for (SourceClass c : sourceClasses.getOrDefault(simple, List.of())) {
            boolean qualified = raw.indexOf('.') >= 0;
            String imported = imports.single().get(simple);
            if (qualified
                    ? raw.startsWith(c.packageName() + ".") || raw.indexOf('.') == raw.lastIndexOf('.')
                    : imported == null || imported.equals(c.packageName() + "." + simple)) {
                found.add(c);
            }
        }
        return found;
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
