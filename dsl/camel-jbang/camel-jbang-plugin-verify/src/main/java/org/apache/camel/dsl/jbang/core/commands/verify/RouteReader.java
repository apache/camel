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
package org.apache.camel.dsl.jbang.core.commands.verify;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.assist.RouteModel;
import org.apache.camel.dsl.jbang.verify.AggregatorModel;
import org.apache.camel.dsl.jbang.verify.BeanReader;
import org.apache.camel.dsl.jbang.verify.ConsumerModel;
import org.apache.camel.dsl.jbang.verify.DeclaredBean;
import org.apache.camel.dsl.jbang.verify.DirectCallModel;
import org.apache.camel.dsl.jbang.verify.DirectConsumerModel;
import org.apache.camel.dsl.jbang.verify.ExternalConsumerModel;
import org.apache.camel.dsl.jbang.verify.FileConsumerModel;
import org.apache.camel.dsl.jbang.verify.FilterModel;
import org.apache.camel.dsl.jbang.verify.IdempotentConsumerModel;
import org.apache.camel.dsl.jbang.verify.LocalStep;
import org.apache.camel.dsl.jbang.verify.RemoteSend;
import org.apache.camel.dsl.jbang.verify.RepositoryClasses;
import org.apache.camel.dsl.jbang.verify.SedaConsumerModel;
import org.apache.camel.dsl.jbang.verify.SedaProducerModel;
import org.apache.camel.dsl.jbang.verify.SplitModel;
import org.apache.camel.dsl.jbang.verify.Step;
import org.apache.camel.dsl.jbang.verify.VerifyIntegration;
import org.apache.camel.dsl.jbang.verify.VerifyRoute;
import org.apache.camel.model.AggregateDefinition;
import org.apache.camel.model.BeanDefinition;
import org.apache.camel.model.ConvertBodyDefinition;
import org.apache.camel.model.DataFormatDefinition;
import org.apache.camel.model.DelayDefinition;
import org.apache.camel.model.ExpressionNode;
import org.apache.camel.model.ExpressionSubElementDefinition;
import org.apache.camel.model.FilterDefinition;
import org.apache.camel.model.IdempotentConsumerDefinition;
import org.apache.camel.model.LogDefinition;
import org.apache.camel.model.MarshalDefinition;
import org.apache.camel.model.ProcessDefinition;
import org.apache.camel.model.ProcessorDefinition;
import org.apache.camel.model.RemoveHeaderDefinition;
import org.apache.camel.model.RemoveHeadersDefinition;
import org.apache.camel.model.RemovePropertiesDefinition;
import org.apache.camel.model.RemovePropertyDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.SetBodyDefinition;
import org.apache.camel.model.SetHeaderDefinition;
import org.apache.camel.model.SetPropertyDefinition;
import org.apache.camel.model.SplitDefinition;
import org.apache.camel.model.ToDefinition;
import org.apache.camel.model.ToDynamicDefinition;
import org.apache.camel.model.TransformDefinition;
import org.apache.camel.model.UnmarshalDefinition;
import org.apache.camel.model.WireTapDefinition;
import org.apache.camel.model.language.ExpressionDefinition;
import org.apache.camel.util.URISupport;

/**
 * Reads the routes of Java and XML DSL sources, as {@link RouteModel} reads them for {@code camel validate}, into the
 * models of the verify module: the file consumer, the idempotent consumer, the aggregator, seda, filter, split and
 * direct, a send to a component without a model as a remote send, and the steps that only change the message as local
 * steps. A step that no model covers is a step outside the model, so the routes that have it are not checked. The bean
 * classes are read where the sources declare the beans ({@link BeanReader}), and the property placeholders are resolved
 * from the properties given.
 * <p/>
 * The routes become one integration per route that reads messages from outside (a file consumer, or a consumer without
 * a model), with every route it reaches through {@code direct} and {@code seda}, so each is checked with its own
 * bounds.
 */
final class RouteReader {

    /**
     * The routes of one input, with the prefix of the names of its messages: {@code f} for files, {@code r} for the
     * requests of a consumer that replies, {@code m} for other messages.
     */
    record Group(String input, VerifyIntegration integration, String prefix) {
    }

    /**
     * What was read: the integrations to check, and the routes that are not checked, with why.
     */
    record Read(List<Group> groups, List<String> skipped) {
    }

    /**
     * The components whose producers only change the message, or call a bean of the project: they run in the exchange,
     * as a local step does, so their options are not read.
     */
    private static final Set<String> LOCAL = Set.of(
            "log", "bean", "class", "dataformat", "language", "xslt", "xslt-saxon", "validator", "jslt", "jolt",
            "json-validator", "velocity", "freemarker", "mustache", "string-template", "xquery", "xj", "mock");
    private static final Set<String> BEANS = Set.of("bean", "class");
    private static final String THROW_ON_FAILURE = "throwExceptionOnFailure";

    /** The consumers that reply to their client by default. */
    private static final Set<String> REPLIES = Set.of(
            "platform-http", "jetty", "undertow", "servlet", "netty-http", "rest", "cxf", "cxfrs", "spring-ws",
            "coap", "vertx-http");

    /**
     * The options of the seda component that are the defaults of the options of each seda endpoint, by the option of
     * the endpoint, for a consumer and for a producer.
     */
    private static final Map<String, String> SEDA_CONSUMER_DEFAULTS = ordered(
            "size", "queueSize", "concurrentConsumers", "concurrentConsumers", "queueFactory", "defaultQueueFactory");
    private static final Map<String, String> SEDA_PRODUCER_DEFAULTS = ordered(
            "size", "queueSize", "blockWhenFull", "defaultBlockWhenFull", "discardWhenFull", "defaultDiscardWhenFull",
            "offerTimeout", "defaultOfferTimeout", "queueFactory", "defaultQueueFactory");

    /**
     * The options of the file consumer that its model reads, and those that only choose which files are read and when
     * (the files of the bounds are the ones read): any other option of the endpoint is a limitation rule.
     */
    private static final Set<String> FILE_OPTIONS = Set.of(
            "noop", "delete", "idempotent", "idempotentEager", "idempotentKey", "idempotentRepository", "move",
            "moveFailed", "preMove", "readLock", "readLockDeleteOrphanLockFiles", "readLockMarkerFile",
            "include", "exclude", "includeExt", "excludeExt", "antInclude", "antExclude", "recursive", "minDepth",
            "maxDepth", "delay", "initialDelay", "useFixedDelay", "timeUnit", "charset", "sortBy", "shuffle",
            "readLockTimeout", "readLockCheckInterval", "readLockMinLength", "readLockMinAge", "readLockLoggingLevel",
            "autoCreate", "startingDirectoryMustExist", "directoryMustExist", "fileName", "runLoggingLevel", "greedy",
            "maxMessagesPerPoll", "bufferSize", "probeContentType");
    /** The options of a seda consumer that its model reads, or that only say how long a poll of the queue waits. */
    private static final Set<String> SEDA_CONSUMER_OPTIONS = Set.of(
            "size", "concurrentConsumers", "purgeWhenStopping", "multipleConsumers", "virtualThreadPerTask",
            "queueFactory", "queue", "pollTimeout", "limitConcurrentConsumers");
    /** The options of a seda producer that its model reads, or that only start it later. */
    private static final Set<String> SEDA_PRODUCER_OPTIONS = Set.of(
            "size", "timeout", "offerTimeout", "blockWhenFull", "discardWhenFull", "waitForTaskToComplete",
            "failIfNoConsumers", "discardIfNoConsumers", "queueFactory", "queue", "exchangePattern",
            "lazyStartProducer");
    /** The options of a send to direct that change nothing the direct model has. */
    private static final Set<String> DIRECT_PRODUCER_OPTIONS = Set.of("synchronous", "lazyStartProducer");
    /**
     * The options of a send to direct that act when no route consumes the endpoint (it waits for one, then fails or
     * drops the message), with their defaults: the direct model has a call fail at once when the route is not there, so
     * any other value is a limitation rule.
     */
    private static final Map<String, String> DIRECT_PRODUCER_DEFAULTS = Map.of(
            "block", "true", "timeout", "30000", "failIfNoConsumers", "true");
    /**
     * The components that hand the message to routes of the same Camel or change them: a kamelet (the route of its
     * template), an endpoint looked up in the registry ({@code ref}), the control bus (it starts and stops routes), the
     * dynamic router, and the components that keep messages in memory, which a route may read, as seda does
     * ({@code stub}, {@code browse}, {@code disruptor}, ...). The remote send and external consumer models do not have
     * them. {@code mock} and {@code dataset} only keep or check the messages in tests, and no route reads from them, so
     * they stay a local step and a remote send.
     */
    private static final Set<String> INSIDE = Set.of(
            "kamelet", "ref", "controlbus", "dynamic-router", "dynamic-router-control", "stub", "dataset-test", "browse",
            "disruptor", "disruptor-vm", "spring-event", "reactive-streams", "vertx");
    /**
     * The options of a send that decide whether a failed call fails the exchange, with the value that does: any other
     * value, on the URI or as an option of the component ({@code camel.component.http.throwExceptionOnFailure}), is a
     * limitation rule, as the remote send model has a failed call fail the exchange.
     */
    private static final Map<String, String> FAILURE_OPTIONS = Map.of(
            THROW_ON_FAILURE, "true", "okStatusCodeRange", "200-299");
    /** A scheme as Camel reads it from a URI: a literal, not an expression or a placeholder. */
    private static final Pattern SCHEME = Pattern.compile("[a-zA-Z][a-zA-Z0-9+.-]*");

    /**
     * The settings that may configure Camel and that verify does not treat as limits: the options of the components
     * ({@code camel.component.}, which the models read where they act: file, seda, direct and the failure options), but
     * for the properties component, which says where the properties come from; the name and description of the
     * application; and the settings of Camel Main that stop the application after a while, at their default (0, which
     * stops nothing). Any other key that names Camel ({@code camel.main.}, {@code camel.beans.}, {@code camel.server.},
     * {@code quarkus.camel.}, {@code camel.springboot.}, ...) and any key of a profile ({@code %dev.}) is a limitation
     * rule of every route, as it may change which routes run, what runs around them, or how they stop.
     */
    private static final Set<String> MAIN_SETTINGS = Set.of("name", "description");
    private static final Set<String> MAIN_DEFAULTS = Set.of(
            "durationmaxmessages", "durationmaxseconds", "durationmaxidleseconds");

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([^{}]+)}}");
    /**
     * The functions of the properties component, {@code {{env:NAME}}} and the like, which read what is outside the
     * route files: they are not resolved, so a model that needs the value makes it a rule.
     */
    private static final Set<String> FUNCTIONS = Set.of(
            "env", "sys", "sysenv", "bean", "ref", "service", "service.host", "service.port", "base64", "vault",
            "aws", "azure", "gcp", "hashicorp", "kubernetes", "kubernetes-secret", "kubernetes-configmap", "secret",
            "configmap", "cyberark", "ibm", "spring-config", "spring");
    private static final Pattern HEADER_NULL = Pattern.compile(
            "\\$\\{header\\.([\\w.-]+)} (==|!=) null|header\\{([\\w.-]+)} is (not )?null");

    private final Map<String, String> properties;
    private final CamelCatalog catalog;
    private final List<DeclaredBean> beans = new ArrayList<>();
    private final List<Source> sources = new ArrayList<>();
    private final List<String> skipped = new ArrayList<>();
    private boolean routeConfigurations;
    private final List<String> notRead = new ArrayList<>();
    /** The texts of the objects of the route being read that a model takes as they are, such as a strategy. */
    private final Set<String> explained = new LinkedHashSet<>();
    /** The code of each Java source that decides whether an object of its routes runs code of the route builder. */
    private final Map<String, Code> javaCode = new HashMap<>();
    /** The code of the source of the route being read. */
    private Code code = Code.NONE;
    /** The names of the sources added, which are unique. */
    private final Set<String> names = new HashSet<>();
    /** The URIs that the routes send to, by their URI without the options. */
    private final Map<String, Set<String>> uris = new LinkedHashMap<>();
    private final Map<String, Set<String>> componentOptions = new HashMap<>();
    /**
     * The statements of the route builders that are not routes and were not read, such as a helper class given the
     * builder or a setting of the CamelContext, by the file: they may change the routes of every file.
     */
    private final List<String> notRoutes = new ArrayList<>();

    /**
     * A route of a source, with what its route builder gives all its routes, and the objects of the source the parser
     * did not create (an {@code Unread} that is not an error), with the line the route starts at and the line of the
     * next route of the source, so each object is the one of a route.
     */
    private record Source(String file, RouteDefinition route, List<String> builderWide, List<RouteModel.Unread> objects,
            List<RouteModel.Unread> outside, int line, int nextLine) {
    }

    /** A route as the models have it, with the names of the direct and seda endpoints it sends to. */
    private record ModelRoute(VerifyRoute route, Set<String> sends, String prefix) {
    }

    RouteReader(Map<String, String> properties, CamelCatalog catalog) {
        this.properties = properties;
        this.catalog = catalog;
    }

    /**
     * Adds a source, by the name printed for it, and its content. The name keys what is kept of each source (its static
     * imports, its methods), so it must be unique: the path of the file relative to the directory given, not its bare
     * file name, which two files in different packages may share.
     *
     * @return false when it is not a Java or XML DSL source
     */
    boolean add(String fileName, String content, Map<String, Supplier<String>> javaSources) {
        if (!names.add(fileName)) {
            throw new IllegalArgumentException(fileName + ": two sources with the same name");
        }
        RouteModel model = RouteModel.read(fileName, content, catalog, javaSources);
        if (model == null) {
            return false;
        }
        for (RouteModel.Unread unread : model.unread()) {
            if (unread.error()) {
                throw new IllegalArgumentException(
                        fileName + (unread.line() > 0 ? ":" + unread.line() : "") + ": "
                                                   + unread.reason());
            }
        }
        Code fileCode = Code.NONE;
        if (model.dsl() == RouteModel.Dsl.JAVA) {
            beans.addAll(BeanReader.readJava(content));
            fileCode = Code.of(content);
            javaCode.put(fileName, fileCode);
            String system = systemProperties(content);
            if (system != null) {
                // a system property overrides application.properties for the placeholders that Camel resolves later
                notRoutes.add(fileName + ": " + system + ": code that may change the system properties, which the"
                              + " placeholders of the routes and the settings of Camel read");
            }
        } else {
            for (RouteModel.Bean bean : model.beans()) {
                beans.add(BeanReader.xmlBean(bean.name(), bean.type()));
            }
        }
        routeConfigurations |= !model.routeConfigurations().isEmpty();
        for (RouteModel.Unread statement : model.notRoutes()) {
            // a field or local of an anonymous class of an interface: making it runs only what its body has
            if (!plainAnonymous(statement.text(), fileCode)) {
                notRoutes.add(fileName + ": " + shortened(unreadText(statement)) + ": " + statement.reason());
            }
        }
        if (model.hasTemplates() && model.routes().stream().noneMatch(r -> Boolean.TRUE.equals(r.isTemplate()))) {
            skipped.add(fileName + ": routes made from route templates are not read by verify yet");
        }
        if (!model.rests().isEmpty()) {
            skipped.add(fileName + ": the rest DSL is not read by verify yet");
        }
        List<RouteModel.Unread> objects = model.unread().stream().filter(u -> !u.error()).toList();
        Set<String> beanObjects = new HashSet<>();
        model.routes().forEach(r -> beanObjects(r.getOutputs(), beanObjects));
        for (RouteModel.Unread object : objects) {
            // process(helper()): the method of the builder runs while the routes are built, and may change any of them
            if (model.dsl() == RouteModel.Dsl.JAVA && object.text() != null
                    && runsBuilderCode(object.text(), fileCode, beanObjects.contains(object.text()))) {
                notRoutes.add(fileName + ": " + shortened(unreadText(object)) + ": code of the route builder that runs"
                              + " while the routes are built, which verify does not read");
            }
        }
        List<RouteDefinition> routes = model.routes();
        int[] lines = new int[routes.size()];
        int[] next = new int[routes.size()];
        for (int i = 0; i < routes.size(); i++) {
            lines[i] = Math.max(0, routes.get(i).getLineNumber());
            next[i] = i + 1 < routes.size() && routes.get(i + 1).getLineNumber() > lines[i]
                    ? routes.get(i + 1).getLineNumber() : Integer.MAX_VALUE;
        }
        // what the parser did not read outside every route, such as a call of a helper method of the route builder
        // that sets an error handler, may apply to all the routes of the source
        List<RouteModel.Unread> outside = new ArrayList<>();
        for (RouteModel.Unread object : objects) {
            boolean in = false;
            for (int i = 0; i < routes.size(); i++) {
                in |= object.line() >= lines[i] && object.line() < next[i];
            }
            if (!in) {
                outside.add(object);
            }
        }
        for (int i = 0; i < routes.size(); i++) {
            RouteDefinition route = routes.get(i);
            if (Boolean.TRUE.equals(route.isTemplate())) {
                skipped.add(fileName + ": the route template " + from(route)
                            + " is checked only where a templated route gives its parameters");
            } else {
                sources.add(new Source(fileName, route, model.builderWide(), objects, outside, lines[i], next[i]));
            }
        }
        return true;
    }

    /**
     * A file that verify does not read, such as YAML routes: it is not checked, and as it may change the routes of the
     * other files too (a route configuration, a setting of a component), none of the routes is checked.
     *
     * @param why why it is not read, and what it may change
     */
    void notRead(String fileName, String why) {
        skipped.add(fileName + ": " + why);
        notRead.add(fileName + ": " + why);
    }

    /**
     * The integrations of the sources added.
     */
    Read read() {
        for (Source source : sources) {
            collect(source.route().getOutputs());
        }
        List<ModelRoute> routes = new ArrayList<>();
        for (int i = 0; i < sources.size(); i++) {
            routes.add(route(sources.get(i), i + 1));
        }
        // two routes may consume one endpoint: both are kept, so the model says that Camel does not start them
        Map<String, List<ModelRoute>> byEndpoint = new LinkedHashMap<>();
        for (ModelRoute r : routes) {
            String endpoint = endpointOf(r.route().input());
            if (endpoint != null) {
                byEndpoint.computeIfAbsent(endpoint, e -> new ArrayList<>()).add(r);
            }
        }
        List<Group> groups = new ArrayList<>();
        Set<ModelRoute> reached = new LinkedHashSet<>();
        for (int i = 0; i < routes.size(); i++) {
            ModelRoute r = routes.get(i);
            if (r.prefix() == null) {
                continue;
            }
            Set<ModelRoute> group = new LinkedHashSet<>();
            reach(r, byEndpoint, group);
            reached.addAll(group);
            List<VerifyRoute> list = group.stream().map(ModelRoute::route).toList();
            groups.add(new Group(
                    sources.get(i).file() + ": " + r.route().input().text(),
                    VerifyIntegration.of(list.toArray(VerifyRoute[]::new)), r.prefix()));
        }
        for (int i = 0; i < routes.size(); i++) {
            if (!reached.contains(routes.get(i))) {
                skipped.add(sources.get(i).file() + ": the route of " + routes.get(i).route().input().text()
                            + ": no route that reads messages from outside sends to it");
            }
        }
        return new Read(groups, List.copyOf(skipped));
    }

    private void collect(List<ProcessorDefinition<?>> outputs) {
        for (ProcessorDefinition<?> p : outputs) {
            String uri = p instanceof ToDefinition to ? to.getEndpointUri()
                    : p instanceof ToDynamicDefinition to ? to.getUri() : null;
            if (uri != null) {
                String resolved = resolve(uri);
                uris.computeIfAbsent(Endpoint.of(resolved).base(), b -> new LinkedHashSet<>()).add(resolved);
            }
            collect(p.getOutputs());
        }
    }

    private static void reach(ModelRoute r, Map<String, List<ModelRoute>> byEndpoint, Set<ModelRoute> group) {
        if (!group.add(r)) {
            return;
        }
        for (String send : r.sends()) {
            for (ModelRoute target : byEndpoint.getOrDefault(send, List.of())) {
                reach(target, byEndpoint, group);
            }
        }
    }

    private static String endpointOf(ConsumerModel input) {
        if (input instanceof DirectConsumerModel || input instanceof SedaConsumerModel) {
            String text = input.text();
            int query = text.indexOf('?');
            return query > 0 ? text.substring(0, query) : text;
        }
        return null;
    }

    private ModelRoute route(Source source, int index) {
        RouteDefinition route = source.route();
        String uri = resolve(from(route));
        Set<String> sends = new LinkedHashSet<>();
        List<Step> steps = new ArrayList<>();
        if (routeConfigurations) {
            steps.add(LocalStep.rule("routeConfiguration: the onException, onCompletion and interceptors of a route"
                                     + " configuration are not in the models yet"));
        }
        for (String file : notRead) {
            steps.add(LocalStep.rule(file));
        }
        for (String setting : settingRules()) {
            steps.add(LocalStep.rule(setting));
        }
        for (String statement : notRoutes) {
            steps.add(LocalStep.rule(statement + "; it may change the routes, of its file or, through the CamelContext,"
                                     + " of all files"));
        }
        steps.addAll(routeRules(route));
        for (String wide : source.builderWide()) {
            steps.add(LocalStep.rule(wide + " of the route builder: it applies to all its routes, and error handling"
                                     + " and interceptors are not in the models yet"));
        }
        if (route.isErrorHandlerFactorySet() || route.getErrorHandlerRef() != null || route.getErrorHandler() != null) {
            steps.add(LocalStep.rule("errorHandler of the route or its builder: the models have the default error"
                                     + " handler only"));
        }
        if (route.getRouteConfigurationId() != null) {
            steps.add(LocalStep.rule("routeConfigurationId=" + route.getRouteConfigurationId() + ": the onException,"
                                     + " onCompletion and interceptors of a route configuration are not in the models"
                                     + " yet"));
        }
        explained.clear();
        code = javaCode.getOrDefault(source.file(), Code.NONE);
        steps.addAll(steps(route.getOutputs(), index, sends));
        // a class of the project that an object of the route makes or calls, whose code verify does not read
        explained.stream().flatMap(object -> code.unreadClasses(object).stream()).distinct()
                .map(type -> LocalStep.assumption(type + ": its constructor or static methods may run while the routes"
                                                  + " are built, and are taken, with the objects they return, as changing no system property or other"
                                                  + " static state that the routes read"))
                .forEach(steps::add);
        for (RouteModel.Unread object : source.outside()) {
            steps.add(LocalStep.rule(unreadText(object) + ": " + object.reason() + ", outside the routes, which"
                                     + " verify cannot read, and which may apply to all the routes of the source"));
        }
        // an object of the route that the parser did not create, and that no model takes as it is
        for (RouteModel.Unread object : source.objects()) {
            if (object.line() >= source.line() && object.line() < source.nextLine() && object.text() != null
                    && !explained.contains(object.text())) {
                steps.add(LocalStep.rule(object.text() + ": " + object.reason() + ", which verify cannot read"));
            }
        }
        Endpoint from = Endpoint.of(uri);
        if (!literalScheme(uri)) {
            steps.add(LocalStep.rule("from(" + URISupport.sanitizeUri(uri) + "): the scheme is not a literal, such as a"
                                     + " property placeholder that does not resolve, so the model of the input is not"
                                     + " known"));
        }
        List<String> rules = new ArrayList<>(componentRules(from.scheme()));
        rules.addAll(beanRules(from.scheme()));
        if (INSIDE.contains(from.scheme())) {
            rules.add(inside(from.scheme()));
        } else if (unknown(from.scheme())) {
            rules.add(UNKNOWN);
        }
        ConsumerModel input;
        String prefix = null;
        switch (from.scheme()) {
            case "file" -> {
                rules.addAll(unknownOptions(from, FILE_OPTIONS));
                FileConsumerModel file = new FileConsumerModel(from.path());
                for (Map.Entry<String, String> option : from.options().entrySet()) {
                    if ("idempotentRepository".equals(option.getKey())) {
                        file = file.idempotentRepository(
                                RepositoryClasses.repository(option.getValue(), beans, from.text()));
                    } else {
                        file = file.option(option.getKey(), option.getValue());
                    }
                }
                input = file;
                prefix = "f";
            }
            case "seda" -> {
                rules.addAll(unknownOptions(from, SEDA_CONSUMER_OPTIONS));
                SedaConsumerModel seda = new SedaConsumerModel(from.path());
                for (Map.Entry<String, String> option : sedaOptions(from, SEDA_CONSUMER_DEFAULTS).entrySet()) {
                    seda = seda.option(option.getKey(), option.getValue());
                }
                input = seda;
            }
            case "direct" -> {
                rules.addAll(unknownOptions(from, Set.of()));
                input = new DirectConsumerModel(from.path());
            }
            default -> {
                // a consumer without a model: its options are not read, as the model commits nothing and keeps nothing,
                // which the Assumed line of the report says
                // the report prints the URI, so the values of options such as password are masked as Camel logs them
                ExternalConsumerModel external = new ExternalConsumerModel(URISupport.sanitizeUri(uri));
                if (replies(from)) {
                    external = external.inOut();
                    prefix = "r";
                } else {
                    prefix = "m";
                }
                input = external;
            }
        }
        for (String rule : rules) {
            steps.add(LocalStep.rule("from(" + URISupport.sanitizeUri(uri) + "): " + rule));
        }
        return new ModelRoute(VerifyRoute.of(input, steps.toArray(Step[]::new)), sends, prefix);
    }

    private static String from(RouteDefinition route) {
        return route.getInput() != null ? route.getInput().getEndpointUri() : "";
    }

    /**
     * Whether a consumer without a model replies to its client: with {@code exchangePattern=InOut} on its URI, a TCP
     * server of mina or netty unless {@code sync=false}, and the HTTP and other request-reply servers.
     */
    private static boolean replies(Endpoint from) {
        String pattern = from.options().get("exchangePattern");
        if (pattern != null) {
            return "InOut".equalsIgnoreCase(pattern);
        }
        if ("mina".equals(from.scheme()) || "netty".equals(from.scheme())) {
            return !"false".equalsIgnoreCase(from.options().get("sync"));
        }
        return REPLIES.contains(from.scheme());
    }

    private List<Step> steps(List<ProcessorDefinition<?>> outputs, int route, Set<String> sends) {
        List<Step> steps = new ArrayList<>();
        for (ProcessorDefinition<?> p : outputs) {
            steps.add(step(p, route, sends));
        }
        return steps;
    }

    private Step step(ProcessorDefinition<?> p, int route, Set<String> sends) {
        if (p.getDisabled() != null && !"false".equalsIgnoreCase(resolve(p.getDisabled()))) {
            return LocalStep.outside(p.getShortName(), "disabled=" + p.getDisabled() + ": a step that may not run,"
                                                       + " which the models do not have");
        }
        if (variable(p) != null) {
            return LocalStep.outside(p.getShortName(), variable(p) + ": the message the step sends or receives is a"
                                                       + " variable, which the models do not have");
        }
        if (p instanceof ExpressionNode node && node.getExpression() != null
                && RouteModel.hasUnknownValue(node.getExpression().getExpression())) {
            return LocalStep.outside(p.getShortName(), "an expression the source computes, which verify cannot read");
        }
        // the options of the local steps (a logger, a header name, a data format) only change the message or what is
        // logged
        return switch (p) {
            case LogDefinition l -> {
                explain(l.getLoggerBean());
                yield LocalStep.log();
            }
            case SetHeaderDefinition h -> LocalStep.setHeader(resolve(h.getName()));
            case TransformDefinition t -> new LocalStep("transform(" + expression(t.getExpression()) + ")");
            case SetBodyDefinition b -> new LocalStep("setBody(" + expression(b.getExpression()) + ")");
            case SetPropertyDefinition sp -> new LocalStep("setProperty(" + sp.getName() + ")");
            case MarshalDefinition m -> new LocalStep("marshal(" + dataFormat(m.getDataFormatType()) + ")");
            case UnmarshalDefinition u -> new LocalStep("unmarshal(" + dataFormat(u.getDataFormatType()) + ")");
            case RemoveHeaderDefinition r -> new LocalStep(r.getShortName());
            case RemoveHeadersDefinition r -> new LocalStep(r.getShortName());
            case RemovePropertyDefinition r -> new LocalStep(r.getShortName());
            case RemovePropertiesDefinition r -> new LocalStep(r.getShortName());
            case ConvertBodyDefinition c -> new LocalStep(c.getShortName());
            // an asynchronous delay goes on on another thread, but the exchange completes only after it, as the model
            // has it
            case DelayDefinition d -> new LocalStep(d.getShortName());
            case ProcessDefinition pr -> {
                // a processor of the project is taken as local, and the report says so
                explain(pr.getProcessor());
                explain(pr.getRef());
                yield LocalStep.bean("process(" + source(pr.getRef() != null ? pr.getRef() : "") + ")");
            }
            case BeanDefinition b -> {
                explain(b.getBean(), true);
                explain(b.getRef(), true);
                explain(b.getBeanType(), true);
                yield LocalStep.bean("bean(" + source(b.getRef() != null ? b.getRef() : b.getBeanType()) + ")");
            }
            case ToDefinition to -> send(resolve(to.getEndpointUri()), to.getPattern(), sends);
            // before ToDynamicDefinition, which it extends: a wire tap is not a send that the route waits for
            case WireTapDefinition<?> w -> LocalStep.outside("wireTap(" + name(resolve(w.getUri())) + ")",
                    "a wire tap sends a copy of the message on another thread, which the models do not have yet");
            case ToDynamicDefinition to -> dynamic(to, resolve(to.getUri()));
            case FilterDefinition f -> filter(f, route, sends);
            case SplitDefinition s -> split(s, route, sends);
            case IdempotentConsumerDefinition i -> idempotent(i, route, sends);
            case AggregateDefinition a -> aggregate(a, route, sends);
            default -> LocalStep.outside(p.getShortName(), "no model of verify covers it yet");
        };
    }

    private Step send(String uri, String pattern, Set<String> sends) {
        if (RouteModel.hasUnknownValue(uri)) {
            return LocalStep.outside("to", "an endpoint URI the source computes, which verify cannot read");
        }
        if (!literalScheme(uri)) {
            return LocalStep.outside("to(" + URISupport.sanitizeUri(uri) + ")", "the scheme is not a literal, such as a"
                                                                                + " property placeholder that does not"
                                                                                + " resolve, so the model of the send is"
                                                                                + " not known");
        }
        Endpoint to = Endpoint.of(uri);
        List<String> rules = new ArrayList<>(componentRules(to.scheme()));
        rules.addAll(beanRules(to.scheme()));
        if ("seda".equals(to.scheme())) {
            rules.addAll(unknownOptions(to, SEDA_PRODUCER_OPTIONS));
        } else if ("direct".equals(to.scheme())) {
            rules.addAll(unknownOptions(to, DIRECT_PRODUCER_OPTIONS, DIRECT_PRODUCER_DEFAULTS));
        } else if (INSIDE.contains(to.scheme())) {
            rules.add(inside(to.scheme()));
        } else if (unknown(to.scheme())) {
            rules.add(UNKNOWN);
        }
        if (!rules.isEmpty()) {
            return LocalStep.outside(name(uri), String.join("; ", rules));
        }
        switch (to.scheme()) {
            case "seda" -> {
                sends.add("seda:" + to.path());
                SedaProducerModel seda = new SedaProducerModel(to.path());
                Map<String, String> options = sedaOptions(to, SEDA_PRODUCER_DEFAULTS);
                // the pattern on the URI wins over the one of the to, as in SendProcessor
                String mep = options.containsKey("exchangePattern") ? options.remove("exchangePattern") : pattern;
                for (Map.Entry<String, String> option : options.entrySet()) {
                    seda = seda.option(option.getKey(), option.getValue());
                }
                if ("InOut".equalsIgnoreCase(mep)) {
                    seda = seda.inOut();
                } else if ("InOnly".equalsIgnoreCase(mep)) {
                    seda = seda.inOnly();
                } else if (mep != null) {
                    return LocalStep.outside(seda.text(), "the exchange pattern " + mep + " is not InOut or InOnly");
                }
                return seda;
            }
            case "direct" -> {
                sends.add("direct:" + to.path());
                return new DirectCallModel(to.path());
            }
            default -> {
                if (BEANS.contains(to.scheme())) {
                    return LocalStep.bean(uri);
                }
                if (LOCAL.contains(to.scheme())) {
                    return new LocalStep(uri);
                }
                String failure = failureRule(to);
                return failure != null ? LocalStep.outside(name(uri), failure) : new RemoteSend(name(uri));
            }
        }
    }

    /**
     * The name of a remote system in the report: its URI without the options, and with the options when another send of
     * the routes has the same URI without them, so the two are told apart; the values of options such as a password and
     * the password in the user info are masked, as Camel logs them.
     */
    private String name(String uri) {
        Endpoint to = Endpoint.of(uri);
        Set<String> same = uris.getOrDefault(to.base(), Set.of());
        return URISupport.sanitizeUri(same.size() > 1 ? uri : to.base());
    }

    /**
     * An object of the route that a model takes as it is, so the parser not creating it is no limit. One made by a
     * method of the route builder ({@code process(helper())}), or given the builder, is not: that code runs while the
     * routes are built, and may change them.
     */
    private void explain(Object object) {
        explain(object, false);
    }

    /** As {@link #explain(Object)}, for the object of {@code bean(...)} when {@code bean}. */
    private void explain(Object object, boolean bean) {
        String source = unknownSource(object);
        if (source != null && !runsBuilderCode(source, code, bean)) {
            explained.add(source);
        }
    }

    /** The source text of an object that the parser did not create, which it writes as ?{its source text}; or null. */
    private static String unknownSource(Object object) {
        String text = object != null ? String.valueOf(object) : null;
        return text != null && RouteModel.hasUnknownValue(text) && text.startsWith("?{") && text.endsWith("}")
                ? text.substring(2, text.length() - 1) : null;
    }

    /** The source texts of the objects of the bean(...) steps that the parser did not create. */
    private static void beanObjects(List<ProcessorDefinition<?>> outputs, Set<String> into) {
        for (ProcessorDefinition<?> output : outputs) {
            if (output instanceof BeanDefinition b) {
                // the parser has bean(object) as the bean, or as the reference to it when it is a ?{text} string
                for (Object object : new Object[] { b.getBean(), b.getRef(), b.getBeanType() }) {
                    String source = unknownSource(object);
                    if (source != null) {
                        into.add(source);
                    }
                }
            }
            beanObjects(output.getOutputs(), into);
        }
    }

    /**
     * What in a Java source may change the system properties, or reach them by reflection, or null. The source is read
     * as tokens, without comments and literals, and apart from the reading of the routes: {@code System} with {@code .}
     * or {@code ::} and a member that is not one of a few reads ({@code System.out}, {@code System.getProperty}),
     * {@code System.class}, an {@code import static} of System, a name of the packages that reflect or run code by name
     * ({@code java.beans}, {@code javax.management}, {@code javax.script}), in an import or in full, and the names of
     * reflection. The setProperty of the DSL is no such name, and neither is a properties method on anything but
     * System, such as {@code exchange.getProperties()}.
     */
    static String systemProperties(String source) {
        List<String> tokens = tokens(source);
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            if ("System".equals(token) && i + 2 < tokens.size()
                    && (".".equals(tokens.get(i + 1)) || "::".equals(tokens.get(i + 1)))
                    && !SYSTEM_READS.contains(tokens.get(i + 2))) {
                return token + tokens.get(i + 1) + tokens.get(i + 2);
            }
            if ("import".equals(token) && i + 1 < tokens.size() && "static".equals(tokens.get(i + 1))) {
                for (int j = i + 2; j < tokens.size() && !";".equals(tokens.get(j)); j++) {
                    if ("System".equals(tokens.get(j))) {
                        return "import static " + String.join("", tokens.subList(i + 2, j + 1));
                    }
                }
            }
            if (SYSTEM_WRITES.contains(token)) {
                return token;
            }
            if (i == 0 || !".".equals(tokens.get(i - 1))) {
                // a qualified name, as in an import or in full: java.beans.Expression
                StringBuilder name = new StringBuilder(token);
                for (int j = i + 1; j + 1 < tokens.size() && ".".equals(tokens.get(j)); j += 2) {
                    name.append('.').append(tokens.get(j + 1));
                    if (REFLECTING_PACKAGES.contains(name.toString())) {
                        return name.toString();
                    }
                }
            }
        }
        return null;
    }

    /** The members of System that only read. */
    private static final Set<String> SYSTEM_READS = Set.of(
            "out", "err", "in", "lineSeparator", "currentTimeMillis", "nanoTime", "getProperty", "getenv",
            "identityHashCode", "arraycopy");
    /** The names that reach the system properties, or anything, by reflection or by running code given as text. */
    private static final Set<String> SYSTEM_WRITES = Set.of(
            "reflect", "MethodHandles", "MethodHandle", "VarHandle", "Unsafe", "setAccessible", "forName", "loadClass",
            "getMethod", "getMethods", "getDeclaredMethod", "getDeclaredMethods", "getField", "getFields",
            "getDeclaredField", "getDeclaredFields", "getConstructor", "getConstructors", "getDeclaredConstructor",
            "getDeclaredConstructors", "ScriptEngine", "ScriptEngineManager", "JShell", "XMLDecoder");
    /** The packages of the JDK that reflect, or run code, by a name or a text given at run time. */
    private static final Set<String> REFLECTING_PACKAGES = Set.of(
            "java.beans", "java.lang.invoke", "java.lang.reflect", "javax.management", "javax.script", "jdk.jshell",
            "sun.misc", "jdk.internal", "sun.reflect");

    /**
     * The tokens of a Java source, after its unicode escapes: names, numbers, {@code ::} and single characters other
     * than blanks; comments, strings, text blocks and chars are left out.
     */
    static List<String> tokens(String source) {
        String text = unicodeEscapes(source);
        List<String> tokens = new ArrayList<>();
        int i = 0;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (text.startsWith("//", i)) {
                int end = text.indexOf('\n', i);
                i = end < 0 ? n : end + 1;
            } else if (text.startsWith("/*", i)) {
                int end = text.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
            } else if (text.startsWith("\"\"\"", i)) {
                int j = i + 3;
                while (j < n && !text.startsWith("\"\"\"", j)) {
                    j += text.charAt(j) == '\\' ? 2 : 1;
                }
                i = Math.min(n, j + 3);
            } else if (c == '"' || c == '\'') {
                int j = i + 1;
                while (j < n && text.charAt(j) != c && text.charAt(j) != '\n') {
                    j += text.charAt(j) == '\\' ? 2 : 1;
                }
                i = Math.min(n, j + 1);
            } else if (Character.isJavaIdentifierStart(c) || Character.isDigit(c)) {
                int j = i + 1;
                while (j < n && Character.isJavaIdentifierPart(text.charAt(j))) {
                    j++;
                }
                tokens.add(text.substring(i, j));
                i = j;
            } else if (text.startsWith("::", i)) {
                tokens.add("::");
                i += 2;
            } else {
                tokens.add(String.valueOf(c));
                i++;
            }
        }
        return tokens;
    }

    /** The source with its unicode escapes ({@code \\u0053}) replaced, as the Java compiler does before all else. */
    private static String unicodeEscapes(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '\\') {
                int slashes = 1;
                while (i + slashes < source.length() && source.charAt(i + slashes) == '\\') {
                    slashes++;
                }
                if (slashes > 1) {
                    // an even run of backslashes escapes itself
                    int pairs = slashes - slashes % 2;
                    out.append(source, i, i + pairs);
                    i += pairs - 1;
                    continue;
                }
                int u = i + 1;
                while (u < source.length() && source.charAt(u) == 'u') {
                    u++;
                }
                if (u > i + 1 && u + 4 <= source.length() && source.substring(u, u + 4).matches("[0-9a-fA-F]{4}")) {
                    out.append((char) Integer.parseInt(source.substring(u, u + 4), 16));
                    i = u + 3;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    /** A lambda or a method reference, whose code runs only when a message comes. */
    private static final Pattern LAMBDA = Pattern.compile(
            "\\s*(\\(?[\\w$\\s,]*\\)?\\s*->.*|[\\w$.]+::[\\w$]+\\s*)", Pattern.DOTALL);
    /**
     * A call of a method of the builder ({@code helper(}, not {@code new X(} or {@code Factory.create(}), as group 1,
     * or this.
     */
    private static final Pattern BUILDER_CODE = Pattern.compile(
            "(?<![\\w$.])(?<!new\\s{1,20})([a-zA-Z_$][\\w$]*)\\s*\\(|\\bthis\\b|\\bsuper\\b");
    private static final Pattern STRING = Pattern.compile("\"(\\\\.|[^\"\\\\])*\"|'(\\\\.|[^'\\\\])*'");

    /** The calls of the builder that only make an expression, as the Java parser has them. */
    private static final Set<String> EXPRESSIONS = Set.of(
            "simple", "constant", "header", "body", "bodyAs", "exchangeProperty", "variable", "xpath", "jsonpath",
            "method", "language");
    /** The keywords that a parenthesis follows, which are not calls. */
    private static final Set<String> KEYWORDS = Set.of(
            "if", "for", "while", "switch", "catch", "synchronized", "return", "throw", "try", "assert");
    /** The words before a name that is called, not declared. */
    private static final Set<String> NOT_TYPES = Set.of("new", "return", "throw", "else", "case", "yield");
    /** A call of a method on an anonymous class as it is made: {@code new Foo() { ... }.init()}. */
    private static final Pattern ANONYMOUS_CALL = Pattern.compile("}\\s*\\.\\s*[\\w$]+\\s*(<[^>]*>\\s*)?\\(");
    private static final Pattern COMMENT = Pattern.compile("//[^\\n]*|/\\*.*?\\*/", Pattern.DOTALL);
    /**
     * The methods a route builder has from RouteBuilder and its superclasses: a call of one in a route builder is that
     * method, not one of the same name the source imports with {@code import static}.
     */
    private static final Set<String> BUILDER_METHODS = builderMethods();

    private static Set<String> builderMethods() {
        Set<String> names = new HashSet<>();
        for (Class<?> c = RouteBuilder.class;
             c != null && c != Object.class;
             c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                names.add(m.getName());
            }
        }
        for (Method m : Object.class.getDeclaredMethods()) {
            names.add(m.getName());
        }
        return names;
    }

    /** The names of the methods a Java source declares: {@code String helper() {}. */
    static Set<String> declaredMethods(String content) {
        String code = STRING.matcher(COMMENT.matcher(content).replaceAll(" ")).replaceAll("\"\"");
        Set<String> names = new HashSet<>();
        Matcher m = BUILDER_CODE.matcher(code);
        while (m.find()) {
            String name = m.group(1);
            if (name == null || KEYWORDS.contains(name) || NOT_TYPES.contains(name)) {
                continue;
            }
            int close = closing(code, m.end() - 1, '(', ')');
            int next = skipThrows(code, close + 1);
            if (close > 0 && next < code.length() && code.charAt(next) == '{' && declared(code, m.start())) {
                names.add(name);
            }
        }
        return names;
    }

    /**
     * Whether making an object may run code of the route builder, or give it the builder, while it is built. It reads a
     * short list, and anything else is code of the builder. The object as a whole may be a lambda, a method reference
     * or a name ({@code process(p)}, {@code process(this.p)}), or a call with literals on a lambda of the source that
     * only makes an object ({@code process(s.get())}, {@link Code#makesObject}). Else every call and every name in it,
     * but in the methods of an anonymous class (which run when a message comes) and the parameters of a lambda in its
     * body, must be one of: a call of a method the source imports by name or of an expression of the DSL;
     * {@code new X(...)}; a class or a static method of a class ({@code Factory.create(...)}); a constant of a class
     * that verify loads from Java or Camel ({@code TimeUnit.SECONDS}); a {@code final} field or local of a literal; the
     * logger of {@code RouteBuilder}; a call on what a call or {@code new} returns. None may call a method of the name
     * of one the source declares.
     */
    static boolean runsBuilderCode(String source, Code code) {
        return runsBuilderCode(source, code, false);
    }

    /** As {@link #runsBuilderCode(String, Code)}, for the object of {@code bean(...)} when {@code bean}. */
    static boolean runsBuilderCode(String source, Code code, boolean bean) {
        String object = source.strip();
        if (bean) {
            return runsAsBean(object, code);
        }
        Matcher name = WHOLE_NAME.matcher(object);
        if (LAMBDA.matcher(object).matches()
                || name.matches() && (name.group(1) == null || !code.declarations(name.group(1)).isEmpty())) {
            // a name is a value, which runs nothing: p, Procs.P, and this.p when the source declares p
            return false;
        }
        Matcher whole = WHOLE_CALL.matcher(STRING.matcher(object).replaceAll("\"\""));
        if (whole.matches()) {
            // process(s.get()): it runs the lambda s, which is read when it only makes an object
            return !code.makesObject(whole.group(1)) || !code.literals(whole.group(2));
        }
        String text = STRING.matcher(object).replaceAll("\"\"");
        // the methods of anonymous classes, from their name to the end of their body, which run when they are called
        List<int[]> skipped = new ArrayList<>();
        Matcher m = BUILDER_CODE.matcher(text);
        while (m.find()) {
            int close = m.group(1) != null ? closing(text, m.end() - 1, '(', ')') : -1;
            int next = skipThrows(text, close + 1);
            if (close > 0 && next < text.length() && text.charAt(next) == '{' && declared(text, m.start())) {
                int end = closing(text, next, '{', '}');
                if (end < 0) {
                    return true;
                }
                skipped.add(new int[] { m.start(), end + 1 });
                m.region(end + 1, text.length());
            }
        }
        List<Lambda> lambdas = Lambda.all(text);
        name = NAME_CHAIN.matcher(text);
        while (name.find()) {
            int at = name.start();
            if (in(skipped, at) || lambdas.stream().anyMatch(l -> l.start() <= at && at < l.arrow())) {
                continue;
            }
            if (NOT_A_NAME.matcher(text).region(0, at).find()) {
                // new X(...): X may be a class of the source whose superclass calls its methods as it is made, and
                // new X() { ... } of a class whose constructor may
                if (!code.plainNew(name.group(), text, name.end())) {
                    return true;
                }
                continue;
            }
            String[] chain = name.group().replaceAll("\\s|<[^<>]*>", "").split("\\.");
            if (KEYWORDS.contains(chain[0]) || NOT_TYPES.contains(chain[0]) || JAVA_WORDS.contains(chain[0])) {
                continue;
            }
            boolean call = text.startsWith("(", name.end());
            if (call ? !callReads(chain, at, code, lambdas) : !nameReads(chain, at, code, lambdas)) {
                return true;
            }
        }
        // a call of a method of a class of the source, or of an anonymous class as it is made: new Foo() { }.init()
        Matcher dotted = DOTTED_CALL.matcher(text);
        while (dotted.find()) {
            if (!in(skipped, dotted.start()) && (code.methods().contains(dotted.group(2)) || dotted.group(1) != null)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the object of {@code bean(...)} runs code of the route builder while it is built. Java takes a lambda, a
     * method reference or a {@code Supplier} for {@code bean(Supplier)}, which calls {@code get()} at once, so the
     * object is read as its {@code get()}: a name only when it is a lambda of the source that makes a
     * {@code new X(...)}, a lambda by its body, a method reference never, and else {@code (object).get()}. It is the
     * only method of the DSL with a {@code Supplier} that calls it at once but {@code routePolicy(Supplier)}, and a
     * route policy is a limit.
     */
    private static boolean runsAsBean(String object, Code code) {
        Matcher name = WHOLE_NAME.matcher(object);
        if (name.matches()) {
            String variable = name.group(1) != null ? name.group(1) : object;
            return variable.contains(".") || !code.makesObject(variable, false);
        }
        if (LAMBDA.matcher(object).matches()) {
            String body = object.contains("::") ? "{" : object.substring(object.indexOf("->") + 2).strip();
            return body.startsWith("{") || runsBuilderCode(body, code);
        }
        return runsBuilderCode("(" + object + ").get()", code);
    }

    /** Whether a call by its name and what it is called on (the last of the chain is the method) runs nothing. */
    private static boolean callReads(String[] chain, int at, Code code, List<Lambda> lambdas) {
        String method = chain[chain.length - 1];
        if (chain.length == 1) {
            // a method of the builder, unless it is one the source imports by name or an expression of the DSL
            return !code.methods().contains(method)
                    && (code.staticImports().contains(method) && !BUILDER_METHODS.contains(method)
                            || EXPRESSIONS.contains(method));
        }
        if (code.methods().contains(method)) {
            return false;
        }
        String[] on = Arrays.copyOf(chain, chain.length - 1);
        return on.length == 1 && (Lambda.parameter(lambdas, on[0], at) || code.builderField(on[0]))
                || code.ofClass(on);
    }

    /** Whether a name that is not called reads nothing of the builder. */
    private static boolean nameReads(String[] chain, int at, Code code, List<Lambda> lambdas) {
        if ("this".equals(chain[0])) {
            return chain.length == 2 && code.constant(chain[1]);
        }
        return chain.length == 1 && (Lambda.parameter(lambdas, chain[0], at) || code.constant(chain[0])
                || code.builderField(chain[0]))
                || "class".equals(chain[chain.length - 1]) || code.ofClass(chain);
    }

    private static boolean in(List<int[]> ranges, int at) {
        return ranges.stream().anyMatch(r -> r[0] <= at && at < r[1]);
    }

    /** The whole object is a call on a name, with literals: {@code s.get()}, {@code this.f.apply("a")}. */
    private static final Pattern WHOLE_CALL = Pattern.compile(
            "(?:this\\s*\\.\\s*)?([a-zA-Z_$][\\w$]*)\\s*\\.\\s*[a-zA-Z_$][\\w$]*\\s*\\(([^()]*)\\)");
    /** The whole object is a name: {@code p}, {@code Procs.P}, or {@code this.p} with p as group 1. */
    private static final Pattern WHOLE_NAME = Pattern.compile(
            "this\\s*\\.\\s*([\\w$]+)|(?!(?:this|super)\\b)[\\w$]+(?:\\s*\\.\\s*(?!(?:this|super)\\b)[\\w$]+)*");
    /** A name and the names after it with dots: {@code s}, {@code this.s.get}, {@code java.util.List}. */
    private static final Pattern NAME_CHAIN = Pattern.compile(
            "(?<![\\w$.@])(?<!::)[a-zA-Z_$][\\w$]*(?:\\s*\\.\\s*(?:<[^<>()]*>\\s*)?[a-zA-Z_$][\\w$]*)*");
    /** Before a name that is not one to judge: the class of a {@code new}. */
    private static final Pattern NOT_A_NAME = Pattern.compile("\\bnew\\s+$");
    /** A call of a method on a value, after the end of an anonymous class as group 1, with its name as group 2. */
    private static final Pattern DOTTED_CALL = Pattern.compile(
            "(}\\s*)?\\.\\s*(?:<[^<>()]*>\\s*)?([a-zA-Z_$][\\w$]*)\\s*\\(");
    /** The words of Java that are not names, but those of {@link #KEYWORDS} and {@link #NOT_TYPES}. */
    private static final Set<String> JAVA_WORDS = Set.of(
            "null", "true", "false", "instanceof", "public", "protected", "private", "static", "final", "void", "int",
            "long", "short", "byte", "char", "boolean", "float", "double", "var", "default", "abstract");
    /** A literal: a string (its content blanked), a character, a number, a boolean or null. */
    private static final Pattern LITERAL = Pattern.compile(
            "\"[^\"\\n]*\"|'(\\\\.|[^'\\\\])*'|[-+]?\\.?\\d[\\w.]*|true|false|null");

    /**
     * A lambda of an object: from its parameters to the end of its body, the position of its arrow, and the names of
     * its parameters, which name them only in the lambda.
     */
    private record Lambda(int start, int arrow, int end, Set<String> parameters) {

        static List<Lambda> all(String text) {
            List<Lambda> all = new ArrayList<>();
            for (int arrow = text.indexOf("->"); arrow > 0; arrow = text.indexOf("->", arrow + 2)) {
                int i = arrow - 1;
                while (i > 0 && Character.isWhitespace(text.charAt(i))) {
                    i--;
                }
                int start = i;
                if (text.charAt(i) == ')') {
                    while (start > 0 && text.charAt(start) != '(') {
                        start--;
                    }
                } else {
                    while (start > 0 && Character.isJavaIdentifierPart(text.charAt(start - 1))) {
                        start--;
                    }
                }
                Set<String> names = new HashSet<>();
                for (String parameter : text.substring(start, i + 1).replaceAll("[()]", "").split(",")) {
                    String[] words = parameter.strip().split("\\s+");
                    names.add(words[words.length - 1]);
                }
                int end = arrow + 2;
                int depth = 0;
                for (; end < text.length(); end++) {
                    char c = text.charAt(end);
                    if ("([{".indexOf(c) >= 0) {
                        depth++;
                    } else if (")]}".indexOf(c) >= 0 && --depth < 0 || depth == 0 && (c == ',' || c == ';')) {
                        break;
                    }
                }
                all.add(new Lambda(start, arrow + 2, end, names));
            }
            return all;
        }

        /** Whether the name at the position is a parameter of a lambda it is in. */
        static boolean parameter(List<Lambda> lambdas, String name, int at) {
            return lambdas.stream().anyMatch(l -> l.arrow() <= at && at < l.end() && l.parameters().contains(name));
        }
    }

    /**
     * Whether a statement that the parser does not read is a field or local of an anonymous class that runs nothing of
     * the builder when it is made: {@code Processor p = new Processor() { ... };}. The base must be an interface that
     * verify loads from Java or Camel, so no constructor of the project runs, and the body has only methods and fields
     * of literal values. Anything else, such as an anonymous subclass of a class, stays a limit.
     */
    static boolean plainAnonymous(String statement, Code code) {
        if (statement == null || code == Code.NONE) {
            return false;
        }
        String text = STRING.matcher(statement.strip()).replaceAll("\"\"");
        text = text.endsWith(";") ? text.substring(0, text.length() - 1).strip() : text;
        Matcher m = ANONYMOUS_FIELD.matcher(text);
        if (!m.lookingAt() || closing(text, m.end() - 1, '{', '}') != text.length() - 1
                || !code.loadsInterface(m.group(1))) {
            return false;
        }
        String body = text.substring(m.end(), text.length() - 1);
        int i = 0;
        while (i < body.length()) {
            int end = i;
            while (end < body.length() && "{;".indexOf(body.charAt(end)) < 0) {
                end++;
            }
            String member = body.substring(i, end).strip();
            if (end == body.length()) {
                return member.isEmpty();
            }
            if (body.charAt(end) == ';') {
                if (!member.isEmpty() && !ANONYMOUS_MEMBER_FIELD.matcher(member).matches()) {
                    return false;
                }
                i = end + 1;
            } else {
                if (!ANONYMOUS_MEMBER_METHOD.matcher(member).matches() || TYPE_WORD.matcher(member).find()) {
                    return false;
                }
                i = closing(body, end, '{', '}') + 1;
                if (i <= 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /** {@code [modifiers] Type name = new Base() {}}, with the base as group 1. */
    private static final Pattern ANONYMOUS_FIELD = Pattern.compile(
            "(?:(?:private|protected|public|static|final|transient|volatile)\\s+)*[\\w$.]+(?:\\s*<[^;=(){}]*>)?\\s*"
                                                                   + "[a-zA-Z_$][\\w$]*\\s*=\\s*new\\s+([\\w$.]+)"
                                                                   + "\\s*(?:<[^;=(){}]*>)?\\s*\\(\\s*\\)\\s*\\{");
    private static final String MODIFIERS = "(?:(?:@[\\w$.]+|public|protected|private|static|final|transient|volatile"
                                            + "|synchronized|default)\\s+)*";
    /** A method of an anonymous class, without its body. */
    private static final Pattern ANONYMOUS_MEMBER_METHOD = Pattern.compile(
            MODIFIERS + "[^(){};=]+\\s+[a-zA-Z_$][\\w$]*\\s*\\([^(){};=]*\\)\\s*(?:throws\\s+[\\w$.,\\s]+)?");
    /** A field of an anonymous class of a literal value, or none. */
    private static final Pattern ANONYMOUS_MEMBER_FIELD = Pattern.compile(
            MODIFIERS + "[\\w$.<>\\[\\],?\\s]+\\s[a-zA-Z_$][\\w$]*(?:\\s*=\\s*(?:" + LITERAL.pattern() + "))?");
    private static final Pattern TYPE_WORD = Pattern.compile("\\b(class|interface|enum|record)\\b");

    /**
     * What a Java source has that decides whether an object of its routes runs code of the route builder: the names it
     * imports with {@code import static} (and whether it imports any with {@code *}), the methods it declares, the
     * classes it imports by name and those it declares, and its text with the content of its strings and its comments
     * blanked, at their positions.
     */
    record Code(Set<String> staticImports, boolean staticWildcard, Set<String> methods, Map<String, String> imports,
            Set<String> classes, Set<String> subclasses, String text) {

        static final Code NONE = new Code(Set.of(), false, Set.of(), Map.of(), Set.of(), Set.of(), "");

        static Code of(String content) {
            String text = blank(content);
            Set<String> staticImports = new HashSet<>();
            Map<String, String> imports = new HashMap<>();
            boolean wildcard = false;
            Matcher m = IMPORT.matcher(text);
            while (m.find()) {
                String name = m.group(2);
                String simple = name.substring(name.lastIndexOf('.') + 1);
                wildcard |= m.group(1) != null && "*".equals(simple);
                if (m.group(1) != null) {
                    staticImports.add(simple);
                } else {
                    imports.put(simple, name);
                }
            }
            Set<String> classes = new HashSet<>();
            m = TYPE_WORD_NAME.matcher(text);
            while (m.find()) {
                classes.add(m.group(1));
            }
            Set<String> subclasses = new HashSet<>();
            m = SUBCLASS.matcher(text);
            while (m.find()) {
                subclasses.add(m.group(1));
            }
            return new Code(staticImports, wildcard, declaredMethods(content), imports, classes, subclasses, text);
        }

        /**
         * The value of the one declaration of a variable or field of that name in the source, when it is {@code final}
         * and no other declaration, parameter or pattern variable has the name; else null.
         */
        String finalValue(String name) {
            List<Integer> found = declarations(name);
            if (found.size() != 1) {
                return null;
            }
            int end = found.get(0);
            if (end < 0) {
                return null;
            }
            int statement = Math.max(Math.max(text.lastIndexOf(';', end), text.lastIndexOf('{', end)),
                    text.lastIndexOf('}', end));
            Matcher value = VALUE.matcher(text).region(end, text.length());
            return value.lookingAt() && FINAL.matcher(text.substring(statement + 1, end)).find()
                    ? value.group(1).strip() : null;
        }

        /**
         * Where the declarations of a variable, field, parameter or pattern variable of that name end
         * ({@code Type name}, {@code instanceof Type name}), with one more for each lambda that has a parameter of that
         * name.
         */
        List<Integer> declarations(String name) {
            List<Integer> found = new ArrayList<>();
            Matcher m = Pattern.compile("(?<=[\\w$>\\]])\\s+" + Pattern.quote(name) + "(?![\\w$])(?!\\s*[(<\\[.\\w$])")
                    .matcher(text);
            while (m.find()) {
                int word = m.start();
                while (word > 0 && Character.isJavaIdentifierPart(text.charAt(word - 1))) {
                    word--;
                }
                if (!NOT_DECLARING.contains(text.substring(word, m.start()))) {
                    found.add(m.end());
                }
            }
            // a parameter of a lambda: s -> ..., (a, s) -> ...
            String quoted = Pattern.quote(name);
            m = Pattern.compile("(?<![\\w$.])" + quoted + "\\s*->|\\([^()]*(?<![\\w$.])" + quoted + "\\s*\\)\\s*->")
                    .matcher(text);
            while (m.find()) {
                found.add(-1);
            }
            return found;
        }

        /** Whether the name is the logger of RouteBuilder, which the source does not declare. */
        boolean builderField(String name) {
            return "log".equals(name) && declarations(name).isEmpty();
        }

        /** Whether the name is a {@code final} field or local of a literal. */
        boolean constant(String name) {
            String value = finalValue(name);
            return value != null && LITERAL.matcher(value).matches();
        }

        /**
         * Whether calling a method on the variable or field runs only the making of an object: it is a {@code final}
         * lambda of the source ({@link #finalValue}) of at most one parameter, whose body is a lambda
         * ({@code () -> e -> ...}) or {@code new X(...)} of literals and the parameter ({@code n -> new X(n, "a")}).
         */
        boolean makesObject(String name) {
            return makesObject(name, true);
        }

        /** As {@link #makesObject(String)}, with a body that is a lambda only when {@code lambda}. */
        boolean makesObject(String name, boolean lambda) {
            String value = finalValue(name);
            Matcher m = value != null ? MAKES_OBJECT.matcher(value) : null;
            if (m == null || !m.matches()) {
                return false;
            }
            if (m.group(2) != null) {
                return lambda;
            }
            String parameter = m.group(1);
            return !subclasses.contains(m.group(3).substring(m.group(3).lastIndexOf('.') + 1))
                    && Arrays.stream(m.group(4).split(",")).map(String::strip)
                            .allMatch(a -> a.isEmpty() || a.equals(parameter) || LITERAL.matcher(a).matches());
        }

        /**
         * Whether {@code new X(...)}, with the class ending at {@code end} in the text, makes no class of the source
         * that extends another, and no anonymous class but of an interface that verify loads from Java or Camel, or an
         * empty one of a class it loads: a superclass, as its constructor runs, may call a method that the class
         * overrides.
         */
        boolean plainNew(String type, String text, int end) {
            String name = type.replaceAll("\\s|<[^<>]*>", "");
            if (subclasses.contains(name.substring(name.lastIndexOf('.') + 1))) {
                return false;
            }
            Matcher arguments = NEW_ARGUMENTS.matcher(text).region(end, text.length());
            int close = arguments.lookingAt() ? closing(text, arguments.end() - 1, '(', ')') : -1;
            Matcher body = close < 0 ? null : ANONYMOUS_BODY.matcher(text).region(close + 1, text.length());
            if (body == null || !body.lookingAt()) {
                return true;
            }
            String resolved = name.contains(".") ? name : imports.getOrDefault(name, "java.lang." + name);
            return loadsInterface(name) || body.group(1) != null && loads(resolved);
        }

        /** Whether the arguments of a call are literals only. */
        boolean literals(String arguments) {
            return Arrays.stream(arguments.split(",")).map(String::strip)
                    .allMatch(a -> a.isEmpty() || LITERAL.matcher(a).matches());
        }

        /**
         * Whether a chain of names starts with a class: a class or a static method of it ({@code Factory.create},
         * {@code java.util.UUID.randomUUID}), or a constant of a class that verify loads from Java or Camel
         * ({@code TimeUnit.SECONDS.toMillis}). A name the source imports with {@code import static} is not a class, and
         * with {@code import static ...*} only a class imported by name, declared or of {@code java.lang} is one.
         */
        boolean ofClass(String[] chain) {
            int type = 0;
            while (type < chain.length && !Character.isUpperCase(chain[type].charAt(0))) {
                type++;
            }
            if (type == chain.length || type == 0 && (staticImports.contains(chain[0])
                    || !declarations(chain[0]).isEmpty()
                    || staticWildcard && !imports.containsKey(chain[0]) && !classes.contains(chain[0])
                            && !loads("java.lang." + chain[0]))) {
                return false;
            }
            String name = type > 0
                    ? String.join(".", Arrays.copyOf(chain, type + 1))
                    : imports.getOrDefault(chain[0], "java.lang." + chain[0]);
            for (int i = type + 1; i < chain.length; i++) {
                if (!Character.isUpperCase(chain[i].charAt(0)) || chain[i].chars().noneMatch(Character::isLowerCase)) {
                    // a member of the class that is not a class: a constant
                    return loads(name);
                }
                name += "$" + chain[i];
            }
            return true;
        }

        /**
         * The classes that an object makes ({@code new X(...)}) or calls a static method of ({@code X.create(...)}), as
         * the source names them, that verify does not load from Java or Camel and the source does not declare; also in
         * the value of a lambda of the source that the object calls ({@code s.get()}, {@code bean(s)}).
         */
        Set<String> unreadClasses(String object) {
            String text = STRING.matcher(object).replaceAll("\"\"");
            Matcher used = Pattern.compile("(?<![\\w$.])(?:this\\s*\\.\\s*)?([a-zA-Z_$][\\w$]*)").matcher(text);
            StringBuilder values = new StringBuilder(text);
            while (used.find()) {
                if (makesObject(used.group(1))) {
                    values.append(' ').append(finalValue(used.group(1)));
                }
            }
            Set<String> names = new LinkedHashSet<>();
            Matcher m = CLASS_USE.matcher(values);
            while (m.find()) {
                String name = (m.group(1) != null ? m.group(1) : m.group(2)).replaceAll("\\s", "");
                String simple = name.substring(name.lastIndexOf('.') + 1);
                if (!classes.contains(simple)
                        && !loads(name.contains(".") ? name : imports.getOrDefault(name, "java.lang." + name))) {
                    names.add(name);
                }
            }
            return names;
        }

        /** Whether a type, as the source names it, is an interface that verify loads from Java or Camel. */
        boolean loadsInterface(String type) {
            String name = type.contains(".") ? type : imports.getOrDefault(type, "java.lang." + type);
            return loads(name) && load(name).isInterface();
        }

        private static boolean loads(String name) {
            return (name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("org.apache.camel."))
                    && load(name) != null;
        }

        private static Class<?> load(String name) {
            try {
                return Class.forName(name, false, RouteReader.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError e) {
                return null;
            }
        }

        private static final Pattern IMPORT = Pattern.compile("\\bimport\\s+(static\\s+)?([\\w$.]+(?:\\.\\*)?)\\s*;");
        private static final Pattern TYPE_WORD_NAME
                = Pattern.compile("\\b(?:class|interface|enum|record)\\s+([\\w$]+)");
        private static final Pattern FINAL = Pattern.compile("\\bfinal\\b");
        /** A class of the source that extends another, as group 1. */
        private static final Pattern SUBCLASS = Pattern.compile("\\bclass\\s+([\\w$]+)[^{;]*?\\bextends\\b");
        /** {@code new X} with X as group 1, or a static call {@code X.m(} with X as group 2. */
        private static final Pattern CLASS_USE = Pattern.compile(
                "\\bnew\\s+([\\w$.]+)|(?<![\\w$.])((?:[a-z][\\w$]*\\s*\\.\\s*)*[A-Z][\\w$]*)\\s*\\.\\s*[a-zA-Z_$][\\w$]*\\s*\\(");
        /** The body of an anonymous class, with group 1 when it is empty. */
        private static final Pattern ANONYMOUS_BODY = Pattern.compile("\\s*\\{(\\s*})?");
        /** The type arguments of a new and its opening parenthesis. */
        private static final Pattern NEW_ARGUMENTS = Pattern.compile("\\s*(?:<[^(){}]*>)?\\s*\\(");
        private static final Pattern VALUE = Pattern.compile("\\s*=(?!=)([^;]*);");
        /** The words before a name that do not declare it. */
        private static final Set<String> NOT_DECLARING = Set.of(
                "return", "new", "throw", "else", "case", "yield", "assert", "import", "package", "extends",
                "implements", "class", "interface", "enum", "record", "instanceof", "throws");
        /**
         * A lambda of at most one parameter (group 1) whose body is a lambda (group 2) or new X(arguments, group 3).
         */
        private static final Pattern MAKES_OBJECT = Pattern.compile(
                "(?:\\(\\s*\\)|\\(?\\s*(?:[\\w$.<>\\[\\]]+\\s+)?([a-zA-Z_$][\\w$]*)\\s*\\)?)\\s*->\\s*(?:"
                                                                    + "(\\(?[\\w$\\s,]*\\)?\\s*->.*)"
                                                                    + "|new\\s+([\\w$.]+)\\s*(?:<[^<>(){}]*>)?"
                                                                    + "\\s*\\(([^(){}]*)\\))",
                Pattern.DOTALL);
    }

    /** The text with its strings and characters as {@code ""} and its comments as blanks. */
    static String blank(String content) {
        return TEXT_OR_COMMENT.matcher(content).replaceAll(m -> m.group().startsWith("/") ? " " : "\"\"");
    }

    private static final Pattern TEXT_OR_COMMENT = Pattern.compile(
            "\"\"\"[\\s\\S]*?\"\"\"|\"(\\\\.|[^\"\\\\\\n])*\"|'(\\\\.|[^'\\\\])*'|//[^\\n]*|/\\*[\\s\\S]*?\\*/");

    /** The position of the bracket that closes the one at {@code open}; -1 when there is none. */
    private static int closing(String code, int open, char left, char right) {
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == left) {
                depth++;
            } else if (c == right && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    /** The position after the blanks and the throws clause at {@code at}. */
    private static int skipThrows(String code, int at) {
        Matcher m = THROWS.matcher(code);
        return at >= 0 && m.find(at) && m.start() == at ? m.end() : Math.max(at, 0);
    }

    private static final Pattern THROWS = Pattern.compile("\\s*(throws\\s+[\\w.$]+(\\s*,\\s*[\\w.$]+)*\\s*)?");

    /** Whether the name at {@code at} follows a type, as the name of a method being declared does. */
    private static boolean declared(String code, int at) {
        int i = at - 1;
        while (i >= 0 && Character.isWhitespace(code.charAt(i))) {
            i--;
        }
        if (i < 0 || !(Character.isJavaIdentifierPart(code.charAt(i)) || code.charAt(i) == '>'
                || code.charAt(i) == ']')) {
            return false;
        }
        // not new Foo() { }: the word before is a type, not new or return
        int end = i + 1;
        while (i >= 0 && Character.isJavaIdentifierPart(code.charAt(i))) {
            i--;
        }
        return !NOT_TYPES.contains(code.substring(i + 1, end));
    }

    private Step dynamic(ToDynamicDefinition d, String uri) {
        Endpoint to = Endpoint.of(uri);
        String text = "toD(" + URISupport.sanitizeUri(uri) + ")";
        if (!literalScheme(uri) || "seda".equals(to.scheme()) || "direct".equals(to.scheme())
                || INSIDE.contains(to.scheme()) || RouteModel.hasUnknownValue(uri)) {
            return LocalStep.outside(text, "a route or component that the message decides at runtime is not in the"
                                           + " models");
        }
        if (d.getIgnoreInvalidEndpoint() != null && !"false".equalsIgnoreCase(resolve(d.getIgnoreInvalidEndpoint()))) {
            return LocalStep.outside(text, "ignoreInvalidEndpoint=" + d.getIgnoreInvalidEndpoint() + ": a send to an"
                                           + " endpoint that cannot be made is skipped, which the models do not have");
        }
        if (d.getAllowedSchemes() != null) {
            return LocalStep.outside(text, "allowedSchemes=" + d.getAllowedSchemes() + ": a scheme it does not allow"
                                           + " fails the exchange, which the models do not have");
        }
        // cacheSize, autoStartComponents, allowOptimisedComponents and the pattern only say how the endpoint is made
        if (LOCAL.contains(to.scheme())) {
            return new LocalStep(text);
        }
        List<String> rules = new ArrayList<>(beanRules(to.scheme()));
        if (unknown(to.scheme())) {
            rules.add(UNKNOWN);
        }
        if (!rules.isEmpty()) {
            return LocalStep.outside(text, String.join("; ", rules));
        }
        String failure = failureRule(to);
        return failure != null ? LocalStep.outside(name(uri), failure) : new RemoteSend(name(uri));
    }

    private Step filter(FilterDefinition f, int route, Set<String> sends) {
        String predicate = expression(f.getExpression());
        Step[] block = steps(f.getOutputs(), route, sends).toArray(Step[]::new);
        Matcher m = HEADER_NULL.matcher(predicate);
        if (m.matches()) {
            String header = m.group(1) != null ? m.group(1) : m.group(3);
            boolean absent = m.group(1) != null ? "==".equals(m.group(2)) : m.group(4) == null;
            return absent ? FilterModel.headerAbsent(header, block) : FilterModel.headerPresent(header, block);
        }
        return FilterModel.on(predicate, block);
    }

    private Step split(SplitDefinition s, int route, Set<String> sends) {
        SplitModel split = new SplitModel(
                expression(s.getExpression()),
                steps(s.getOutputs(), route, sends).toArray(Step[]::new));
        Map<String, String> options = new LinkedHashMap<>();
        options.put("parallelProcessing", s.getParallelProcessing());
        options.put("streaming", s.getStreaming());
        options.put("stopOnException", s.getStopOnException());
        options.put("shareUnitOfWork", s.getShareUnitOfWork());
        options.put("aggregationStrategy", s.getAggregationStrategy());
        options.put("timeout", s.getTimeout());
        options.put("executorService", s.getExecutorService());
        options.put("onPrepare", s.getOnPrepare());
        options.put("group", s.getGroup());
        options.put("errorThreshold", s.getErrorThreshold());
        options.put("maxFailedRecords", s.getMaxFailedRecords());
        options.put("resumeStrategy", s.getResumeStrategy());
        options.put("watermarkKey", s.getWatermarkKey());
        options.put("watermarkExpression", s.getWatermarkExpression());
        // delimiter only says how the records are made, which the bounds give; parallelAggregate, synchronous and the
        // method of the strategy act only with options above, which are limits
        // the same options given as objects, such as split(body(), new MyStrategy())
        options.putIfAbsent("aggregationStrategy", object(s.getAggregationStrategyBean()));
        options.putIfAbsent("executorService", s.getExecutorServiceRef());
        options.putIfAbsent("executorService", object(s.getExecutorServiceBean()));
        options.putIfAbsent("onPrepare", object(s.getOnPrepareProcessor()));
        options.putIfAbsent("resumeStrategy", object(s.getResumeStrategyBean()));
        for (Map.Entry<String, String> option : options.entrySet()) {
            if (option.getValue() != null) {
                split = split.option(option.getKey(), resolve(option.getValue()));
            }
        }
        return split;
    }

    private Step idempotent(IdempotentConsumerDefinition i, int route, Set<String> sends) {
        String key = expression(i.getExpression());
        String text = "idempotentConsumer(" + key + ")";
        String repository = repository(i.getIdempotentRepository(), i.getIdempotentRepositoryBean());
        if (repository == null) {
            return LocalStep.outside(text, "no idempotentRepository, so the route does not start");
        }
        IdempotentConsumerModel consumer = new IdempotentConsumerModel(
                key,
                RepositoryClasses.repository(repository, beans, text + " of route " + route),
                steps(i.getOutputs(), route, sends).toArray(Step[]::new));
        Map<String, String> options = new LinkedHashMap<>();
        options.put("eager", i.getEager());
        options.put("skipDuplicate", i.getSkipDuplicate());
        options.put("removeOnFailure", i.getRemoveOnFailure());
        options.put("completionEager", i.getCompletionEager());
        for (Map.Entry<String, String> option : options.entrySet()) {
            if (option.getValue() != null) {
                consumer = consumer.option(option.getKey(), resolve(option.getValue()));
            }
        }
        return consumer;
    }

    private Step aggregate(AggregateDefinition a, int route, Set<String> sends) {
        String correlation = expression(a.getCorrelationExpression());
        AggregatorModel aggregator = new AggregatorModel(
                correlation,
                steps(a.getOutputs(), route, sends).toArray(Step[]::new));
        Map<String, String> options = new LinkedHashMap<>();
        options.put("completionSize", a.getCompletionSize());
        options.put("completionInterval", a.getCompletionInterval());
        options.put("completionTimeout", a.getCompletionTimeout());
        options.put("completionPredicate", expression(a.getCompletionPredicate()));
        options.put("completionSizeExpression", a.getCompletionSizeExpression() != null ? "true" : null);
        options.put("completionTimeoutExpression", a.getCompletionTimeoutExpression() != null ? "true" : null);
        options.put("completionFromBatchConsumer", a.getCompletionFromBatchConsumer());
        options.put("completionOnNewCorrelationGroup", a.getCompletionOnNewCorrelationGroup());
        options.put("eagerCheckCompletion", a.getEagerCheckCompletion());
        options.put("completeAllOnStop", a.getCompleteAllOnStop());
        options.put("forceCompletionOnStop", a.getForceCompletionOnStop());
        options.put("discardOnCompletionTimeout", a.getDiscardOnCompletionTimeout());
        options.put("discardOnAggregationFailure", a.getDiscardOnAggregationFailure());
        options.put("closeCorrelationKeyOnCompletion", a.getCloseCorrelationKeyOnCompletion());
        options.put("parallelProcessing", a.getParallelProcessing());
        options.put("executorService", a.getExecutorService());
        options.put("optimisticLocking", a.getOptimisticLocking());
        options.put("aggregateController", a.getAggregateController());
        // the same options given as objects; the aggregation strategy is an assumption of the model in either form (its
        // method too); the timeout checker and the retry of optimistic locking only say how those run
        options.putIfAbsent("executorService", a.getExecutorServiceRef());
        options.putIfAbsent("executorService", object(a.getExecutorServiceBean()));
        options.putIfAbsent("aggregateController", object(a.getAggregateControllerBean()));
        explain(a.getAggregationStrategyBean());
        if (a.getIgnoreInvalidCorrelationKeys() != null
                && !"false".equalsIgnoreCase(resolve(a.getIgnoreInvalidCorrelationKeys()))) {
            return LocalStep.outside(aggregator.text(), "ignoreInvalidCorrelationKeys: a message without a correlation"
                                                        + " key is dropped, which the aggregator model does not have");
        }
        for (Map.Entry<String, String> option : options.entrySet()) {
            if (option.getValue() != null) {
                aggregator = aggregator.option(option.getKey(), resolve(option.getValue()));
            }
        }
        String repository = repository(a.getAggregationRepository(), a.getAggregationRepositoryBean());
        if (repository != null) {
            aggregator = aggregator.repository(RepositoryClasses.repository(
                    repository, beans, aggregator.text() + " of route " + route));
        }
        return aggregator;
    }

    /**
     * The rule of a remote send that may not fail the exchange when the call fails: an option of
     * {@link #FAILURE_OPTIONS} set on the URI, or as an option of the component in the properties, to another value
     * (false, a range with failure codes, a placeholder that does not resolve). An option the catalog says the
     * component does not have is ignored by Camel; for a component the catalog does not know, any such setting is a
     * rule. Null when none is set otherwise.
     */
    private String failureRule(Endpoint to) {
        Set<String> known = componentOptions(to.scheme());
        for (Map.Entry<String, String> option : FAILURE_OPTIONS.entrySet()) {
            String name = option.getKey();
            String value = to.options().get(name);
            String where = name;
            if (value == null) {
                value = property("camel.component." + to.scheme() + "." + name);
                where = "camel.component." + to.scheme() + "." + name;
            }
            // on the URI whatever the catalog says, as a component may hand its options on (rest to http); as an option
            // of the component only where the catalog lists it
            if (value == null || option.getValue().equalsIgnoreCase(value.strip())
                    || where.startsWith("camel.component.") && known != null && !known.contains(name)) {
                continue;
            }
            return where + "=" + value + ": a failed call may not fail the exchange, which the remote send model does not"
                   + " have";
        }
        return null;
    }

    /**
     * The names of the options of a component and its endpoints, by the catalog; null when the catalog does not know
     * it.
     */
    private Set<String> componentOptions(String scheme) {
        return componentOptions.computeIfAbsent(scheme, s -> {
            String json = catalog.componentJSonSchema(s);
            if (json == null) {
                return null;
            }
            Set<String> names = new LinkedHashSet<>();
            Matcher m = OPTION_NAME.matcher(json);
            while (m.find()) {
                names.add(m.group(1));
            }
            return names;
        });
    }

    private static final Pattern OPTION_NAME = Pattern.compile("\"(\\w+)\":\\s*\\{\\s*\"index\"");

    /**
     * The rules of the options of a component that its model reads from the endpoint only: an option set in the
     * properties ({@code camel.component.file.bridgeErrorHandler}) for file, seda and direct, other than the defaults
     * of seda endpoints that the seda model reads. A remote send reads the failure options only
     * ({@link #failureRule(Endpoint)}): its other options say how to reach the remote system.
     */
    private List<String> componentRules(String scheme) {
        if (!Set.of("file", "seda", "direct").contains(scheme)) {
            return List.of();
        }
        List<String> rules = new ArrayList<>();
        String prefix = "camel.component." + scheme + ".";
        // the defaults of the seda endpoints, read for a consumer or a producer as each has them
        Set<String> read = new HashSet<>();
        if ("seda".equals(scheme)) {
            read.addAll(SEDA_CONSUMER_DEFAULTS.values());
            read.addAll(SEDA_PRODUCER_DEFAULTS.values());
        }
        for (String key : properties.keySet()) {
            String option = key.startsWith(prefix) ? key.substring(prefix.length()) : null;
            if (option != null && !read.contains(camelCase(option))) {
                rules.add(key + "=" + properties.get(key) + ": an option of the " + scheme
                          + " component, which the models do not read");
            }
        }
        return rules;
    }

    /** The settings of Camel given that verify does not read, and that may change which routes run or how. */
    private List<String> settingRules() {
        List<String> rules = new ArrayList<>();
        for (Map.Entry<String, String> setting : properties.entrySet()) {
            String key = setting.getKey();
            if (!key.startsWith("%") && !key.toLowerCase(Locale.ROOT).contains("camel")
                    || readSetting(key, setting.getValue())) {
                continue;
            }
            // the key only: the value may be a secret, such as one of a vault
            rules.add(key + ": a setting of Camel that verify does not read, which may change which routes run, what"
                      + " runs around them, or how they stop");
        }
        return rules;
    }

    /** Whether a setting is one of those verify reads or that change nothing the models have. */
    private static boolean readSetting(String key, String value) {
        if (key.equals(VerifyCommand.ENCODING) && !VerifyCommand.placeholder(value)) {
            // the properties files are read in it
            return true;
        }
        if (key.startsWith("camel.component.")) {
            // the properties component in any case of its name, which Camel Main finds as well
            return !key.toLowerCase(Locale.ROOT).startsWith("camel.component.properties.");
        }
        if (key.startsWith("camel.main.")) {
            String name = camelCase(key.substring("camel.main.".length()));
            return MAIN_SETTINGS.contains(name)
                    || MAIN_DEFAULTS.contains(name.toLowerCase(Locale.ROOT)) && "0".equals(value.strip());
        }
        return false;
    }

    /** {@code queue-size} as {@code queueSize}, as Camel Main binds relaxed names. */
    private static String camelCase(String name) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '-' && i + 1 < name.length()) {
                sb.append(Character.toUpperCase(name.charAt(++i)));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * The rule of a bean that the route files declare with the name of a scheme the routes use: Camel takes a component
     * from the registry by its name first, so the bean may be the component itself, configured in ways the models do
     * not read.
     */
    private List<String> beanRules(String scheme) {
        List<String> rules = new ArrayList<>();
        for (DeclaredBean bean : beans) {
            if (scheme.equals(bean.name())) {
                rules.add("the bean " + bean.name() + (bean.type() != null ? " (" + bean.type() + ")" : "")
                          + " has the name of the component, so it may be the component, configured in ways the"
                          + " models do not read");
            }
        }
        // a bean of Camel Main in the properties: camel.beans.http = #class:...
        String bean = "camel.beans." + scheme;
        if (properties.keySet().stream().anyMatch(k -> k.equals(bean) || k.startsWith(bean + "."))) {
            rules.add(bean + ": a bean with the name of the component, so it may be the component, configured in"
                      + " ways the models do not read");
        }
        return rules;
    }

    /** The rules of the options of an endpoint that its model does not read, and that are not known to be harmless. */
    private static List<String> unknownOptions(Endpoint endpoint, Set<String> known) {
        return unknownOptions(endpoint, known, Map.of());
    }

    /** As above, where an option of {@code defaults} is no rule when it has its default value. */
    private static List<String> unknownOptions(Endpoint endpoint, Set<String> known, Map<String, String> defaults) {
        List<String> rules = new ArrayList<>();
        for (Map.Entry<String, String> option : endpoint.options().entrySet()) {
            String value = defaults.get(option.getKey());
            if (value != null && !value.equalsIgnoreCase(String.valueOf(option.getValue()).trim())) {
                rules.add(option.getKey() + "=" + option.getValue() + ": the " + endpoint.scheme() + " model has the"
                          + " default " + value + " only");
            } else if (value == null && !known.contains(option.getKey())) {
                rules.add(option.getKey() + ": an option the " + endpoint.scheme() + " model does not read");
            }
        }
        return rules;
    }

    private static final String UNKNOWN = "a component the catalog does not know, so verify does not know what it does";

    /** Whether the catalog does not know a component (the file, seda and direct models know theirs). */
    private boolean unknown(String scheme) {
        return !Set.of("file", "seda", "direct").contains(scheme) && componentOptions(scheme) == null;
    }

    /** The rule of a component that hands the message to routes of the same Camel ({@link #INSIDE}). */
    private static String inside(String scheme) {
        return switch (scheme) {
            case "kamelet" -> "a kamelet runs the route of its template, which verify does not read";
            case "ref" -> "an endpoint looked up in the registry, whose component verify does not know";
            case "controlbus" -> "the control bus starts, stops or changes routes, which the models do not have";
            default -> "the " + scheme + " component hands messages between routes of the same Camel, which the"
                       + " models do not have";
        };
    }

    /** Whether the scheme of a URI is a literal, as written or once the placeholders are resolved. */
    private static boolean literalScheme(String uri) {
        int colon = uri.indexOf(':');
        return colon > 0 && SCHEME.matcher(uri.substring(0, colon)).matches();
    }

    /** The variable a send sends or receives, as {@code variableSend=x}; null for none. */
    private static String variable(ProcessorDefinition<?> send) {
        String sendVar = send instanceof ToDefinition to ? to.getVariableSend()
                : send instanceof ToDynamicDefinition d ? d.getVariableSend() : null;
        String receive = send instanceof ToDefinition to ? to.getVariableReceive()
                : send instanceof ToDynamicDefinition d ? d.getVariableReceive() : null;
        return sendVar != null ? "variableSend=" + sendVar : receive != null ? "variableReceive=" + receive : null;
    }

    /**
     * The rules of the options of a route that change whether it runs, or how it stops: autoStartup, a precondition,
     * route policies, how its consumer stops, a contract on its input or output, a variable its consumer receives in
     * place of the body. Its other options (id, group, stream caching, tracing, message history, log mask, delayer,
     * startup order, properties) only describe or observe it.
     */
    private List<Step> routeRules(RouteDefinition route) {
        List<Step> rules = new ArrayList<>();
        if (route.getAutoStartup() != null && !"true".equalsIgnoreCase(resolve(route.getAutoStartup()))) {
            rules.add(LocalStep.rule("autoStartup=" + route.getAutoStartup() + ": the route may not start, which the"
                                     + " models do not have"));
        }
        if (route.getPrecondition() != null) {
            rules.add(LocalStep.rule("precondition: the route may not be there, which the models do not have"));
        }
        if (route.getRoutePolicyRef() != null || route.getRoutePolicies() != null && !route.getRoutePolicies().isEmpty()) {
            rules.add(LocalStep.rule("routePolicy: a route policy may stop or suspend the route, which the models do"
                                     + " not have"));
        }
        if (route.getShutdownRoute() != null || route.getShutdownRunningTask() != null) {
            rules.add(LocalStep.rule("shutdownRoute and shutdownRunningTask: how the route stops is not in the models"));
        }
        if (route.getInputType() != null || route.getOutputType() != null) {
            rules.add(LocalStep.rule("inputType and outputType: a contract that may fail the exchange, which the models"
                                     + " do not have"));
        }
        if (route.getInput() != null && route.getInput().getVariableReceive() != null) {
            rules.add(LocalStep.rule("variableReceive=" + route.getInput().getVariableReceive() + ": the message the"
                                     + " input receives is a variable, which the models do not have"));
        }
        return rules;
    }

    /** A text of the source on one line, cut after 100 characters. */
    private static String shortened(String text) {
        String line = text.replaceAll("\\s+", " ");
        return line.length() > 100 ? line.substring(0, 100) + " ..." : line;
    }

    private static String unreadText(RouteModel.Unread unread) {
        String text = unread.text() != null ? unread.text().strip() : "line " + unread.line();
        return unread.line() > 0 ? text + " (line " + unread.line() + ")" : text;
    }

    /** A value as the source writes it: an object the parser did not create without its ?{} marks. */
    private static String source(String value) {
        return value != null && value.startsWith("?{") && value.endsWith("}")
                ? value.substring(2, value.length() - 1) : value;
    }

    /** An option given as an object, which the models do not read: its source text, or null. */
    private String object(Object object) {
        if (object == null) {
            return null;
        }
        explain(object);
        String text = String.valueOf(object);
        return RouteModel.hasUnknownValue(text) ? text.substring(2, text.length() - 1) : object.getClass().getName();
    }

    /**
     * The reference of a repository, by its name ({@code myRepo}, {@code #class:...}), or given as an object: an object
     * the parser did not create ({@code ?{new X()}}, as the reference or as the object), or one it did. Null for no
     * repository.
     */
    private String repository(String reference, Object object) {
        if (reference != null && !RouteModel.hasUnknownValue(reference)) {
            return resolve(reference);
        }
        return classOf(reference != null ? reference : object);
    }

    /**
     * A repository given as an object, as a {@code #class:} reference to its class, so the list of classes of the model
     * decides whether a crash empties it: {@code new X(...)} or a known static factory, with the class as the source
     * writes it (com.acme.MemoryIdempotentRepository is not the one of Camel), or the class of an object the parser
     * could create. Anything else, such as a variable, is a bean the route files do not declare.
     */
    private String classOf(Object object) {
        if (object == null) {
            return null;
        }
        explain(object);
        String text = String.valueOf(object);
        if (RouteModel.hasUnknownValue(text)) {
            String type = BeanReader.classOf(source(text));
            return type != null ? "#class:" + type : source(text);
        }
        return "#class:" + object.getClass().getName();
    }

    /**
     * An expression as the steps print it: a simple expression as written, {@code constant(x)} for a constant, and the
     * header tests of the Java DSL as simple predicates.
     */
    private String expression(ExpressionDefinition e) {
        if (e == null) {
            return null;
        }
        String language = e.getLanguage();
        String text = e.getExpression() != null ? resolve(e.getExpression().strip()) : String.valueOf(e);
        if (language == null || language.isEmpty() || "simple".equals(language)) {
            Matcher m = HEADER_NULL.matcher(text);
            if (m.matches() && m.group(3) != null) {
                return "${header." + m.group(3) + "} " + (m.group(4) == null ? "==" : "!=") + " null";
            }
            return text;
        }
        if ("header".equals(language)) {
            return "${header." + text + "}";
        }
        return language + "(" + text + ")";
    }

    private String expression(ExpressionSubElementDefinition e) {
        return e != null ? expression(e.getExpressionType()) : null;
    }

    private static String dataFormat(DataFormatDefinition format) {
        if (format == null) {
            return "";
        }
        return format.getDataFormatName() != null ? format.getDataFormatName() : format.getShortName();
    }

    /**
     * The options of a seda endpoint, with the defaults of the seda component from the properties
     * ({@code camel.component.seda.queueSize} and the like) where the endpoint does not set them.
     */
    private Map<String, String> sedaOptions(Endpoint seda, Map<String, String> defaults) {
        Map<String, String> options = new LinkedHashMap<>(seda.options());
        for (Map.Entry<String, String> d : defaults.entrySet()) {
            String value = property("camel.component.seda." + d.getValue());
            if (value != null && !options.containsKey(d.getKey())) {
                options.put(d.getKey(), value);
            }
        }
        return options;
    }

    private static Map<String, String> ordered(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return map;
    }

    private String property(String key) {
        String value = properties.get(key);
        if (value == null) {
            // the relaxed names of Camel Main: camel.component.seda.queue-size
            value = properties.get(key.replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase(Locale.ROOT));
        }
        return value != null ? resolve(value.strip()) : null;
    }

    /**
     * The text with the property placeholders resolved from the properties, or their default; a placeholder that does
     * not resolve stays, so the model makes it an assumption or a limitation rule.
     */
    String resolve(String text) {
        if (text == null || !text.contains("{{")) {
            return text;
        }
        StringBuilder sb = new StringBuilder();
        String current = text;
        // a value may hold another placeholder
        for (int depth = 0; depth < 10; depth++) {
            Matcher m = PLACEHOLDER.matcher(current);
            sb.setLength(0);
            boolean changed = false;
            while (m.find()) {
                String value = placeholder(m.group(1).strip());
                if (value != null) {
                    changed = true;
                }
                m.appendReplacement(sb, Matcher.quoteReplacement(value != null ? value : m.group()));
            }
            m.appendTail(sb);
            current = sb.toString();
            if (!changed) {
                break;
            }
        }
        return current;
    }

    /**
     * The value of a placeholder: {@code key}, {@code key:default}, or {@code ?key} (optional) when the key is set;
     * null for a function such as {@code env:NAME}, or a key that is not set and has no default.
     */
    private String placeholder(String body) {
        if (body.startsWith("?")) {
            return properties.get(body.substring(1).strip());
        }
        int colon = body.indexOf(':');
        if (colon < 0) {
            return properties.get(body);
        }
        String key = body.substring(0, colon).strip();
        if (FUNCTIONS.contains(key.toLowerCase(Locale.ROOT))) {
            return null;
        }
        String value = properties.get(key);
        return value != null ? value : body.substring(colon + 1);
    }

    /**
     * An endpoint URI: its scheme, its path and its options, in order; its text, and its text without the options,
     * which names a remote system well enough for the story.
     */
    private record Endpoint(String scheme, String path, Map<String, String> options, String text, String base) {

        static Endpoint of(String uri) {
            int colon = uri.indexOf(':');
            String scheme = colon > 0 ? uri.substring(0, colon).toLowerCase(Locale.ROOT) : "";
            String rest = colon > 0 ? uri.substring(colon + 1) : uri;
            if (rest.startsWith("//")) {
                rest = rest.substring(2);
            }
            int q = rest.indexOf('?');
            String path = q >= 0 ? rest.substring(0, q) : rest;
            Map<String, String> options = new LinkedHashMap<>();
            if (q >= 0) {
                for (String pair : rest.substring(q + 1).split("&")) {
                    if (pair.isEmpty()) {
                        continue;
                    }
                    int eq = pair.indexOf('=');
                    options.put(eq >= 0 ? pair.substring(0, eq) : pair, eq >= 0 ? pair.substring(eq + 1) : "");
                }
            }
            int query = uri.indexOf('?');
            return new Endpoint(scheme, path, options, uri, query >= 0 ? uri.substring(0, query) : uri);
        }
    }
}
