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

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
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
        for (RouteModel.Unread object : objects) {
            // process(helper()): the method of the builder runs while the routes are built, and may change any of them
            if (model.dsl() == RouteModel.Dsl.JAVA && object.text() != null
                    && runsBuilderCode(object.text(), fileCode)) {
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
                explain(b.getBean());
                explain(b.getRef());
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
        // the parser writes an object it did not create as ?{its source text}
        String text = object != null ? String.valueOf(object) : null;
        if (text != null && RouteModel.hasUnknownValue(text) && text.startsWith("?{") && text.endsWith("}")) {
            String source = text.substring(2, text.length() - 1);
            if (!runsBuilderCode(source, code)) {
                explained.add(source);
            }
        }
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
     * Whether making an object runs a method of the route builder, or gives it the builder, while it is built:
     * {@code helper()}, {@code new X(this)}, {@code new X(getContext())}. Not: a method the source imports by name, an
     * expression of the DSL ({@code new X(header("a"))}), and the methods of an anonymous class ({@code new Processor()
     * { public void process(Exchange e) { ... } }}), which run when a message comes; the rest of an anonymous class (an
     * initializer, the values of its fields) is judged as the object is. A field of the source read with {@code this.p}
     * runs nothing. A call on a variable or a field ({@code s.get()}) runs its value while the routes are built: it is
     * read when the source declares the variable once, final, with a lambda that only makes an object
     * ({@link #plainVariable}); any other value, a call on a field of a class of the project ({@code Procs.S.get()}), a
     * call of a method the source declares on any object ({@code new Inner().make()}) and a call on a value verify
     * cannot name ({@code ((Supplier) s).get()}) is code of the builder.
     */
    static boolean runsBuilderCode(String source, Code code) {
        return runsBuilderCode(source, code, new HashSet<>(), Set.of());
    }

    /**
     * Whether making an object runs code of the builder, as {@link #runsBuilderCode(String, Code)} says.
     *
     * @param reading    the variables being read, so a value that calls itself is not read again
     * @param parameters the parameters of the lambda whose body the source is
     */
    private static boolean runsBuilderCode(String source, Code sourceCode, Set<String> reading, Set<String> parameters) {
        if (LAMBDA.matcher(source).matches()) {
            return false;
        }
        String code = STRING.matcher(source).replaceAll("\"\"");
        Matcher m = BUILDER_CODE.matcher(code);
        // the bodies of the methods of anonymous classes, which run when they are called
        List<int[]> bodies = new ArrayList<>();
        int from = 0;
        while (from < code.length() && m.find(from)) {
            from = m.end();
            String name = m.group(1);
            if (name == null) {
                // this or super; this.p only reads a field of the source
                Matcher field = THIS_FIELD.matcher(code).region(m.end(), code.length());
                if ("this".equals(m.group()) && field.lookingAt() && sourceCode.declares(field.group(1))) {
                    continue;
                }
                return true;
            }
            if (KEYWORDS.contains(name)) {
                continue;
            }
            int close = closing(code, m.end() - 1, '(', ')');
            int next = skipThrows(code, close + 1);
            if (close > 0 && next < code.length() && code.charAt(next) == '{' && declared(code, m.start())) {
                // a method of an anonymous class: its body runs when it is called, not when the object is made
                from = closing(code, next, '{', '}') + 1;
                if (from <= 0) {
                    return true;
                }
                bodies.add(new int[] { next, from });
            } else if (sourceCode.methods().contains(name)
                    || !(sourceCode.staticImports().contains(name) && !BUILDER_METHODS.contains(name))
                            && !EXPRESSIONS.contains(name)) {
                // a method the source declares, which shadows one imported or of the DSL, or any other of the builder
                return true;
            }
        }
        Matcher call = ANONYMOUS_CALL.matcher(code);
        while (call.find()) {
            if (outside(bodies, call.start())) {
                // new Foo() { ... }.init(): runs a method of the anonymous class while the routes are built
                return true;
            }
        }
        Matcher dotted = DOTTED_CALL.matcher(code);
        while (dotted.find()) {
            if (outside(bodies, dotted.start())
                    && (sourceCode.methods().contains(dotted.group(1)) || onUnnamedValue(code, dotted.start()))) {
                // new Inner().make(): a method of a class of the source, which may run code of the builder; or a call
                // on a cast or an element of an array, whose value verify cannot name
                return true;
            }
        }
        Set<String> names = new HashSet<>(parameters);
        names.addAll(lambdaParameters(code));
        Matcher qualified = QUALIFIED_CALL.matcher(code);
        while (qualified.find()) {
            if (outside(bodies, qualified.start())
                    && callsCode(qualified.group(1).replaceAll("\\s", ""), sourceCode, names, reading)) {
                return true;
            }
        }
        return false;
    }

    private static boolean outside(List<int[]> bodies, int at) {
        return bodies.stream().noneMatch(b -> b[0] <= at && at < b[1]);
    }

    /** {@code .p} after {@code this}, not followed by a call: a field. */
    private static final Pattern THIS_FIELD = Pattern.compile("\\s*\\.\\s*([a-zA-Z_$][\\w$]*)(?![\\w$]|\\s*\\()");
    /** A call of a method on an object, with the name of the method as group 1. */
    private static final Pattern DOTTED_CALL = Pattern.compile("\\.\\s*(?:<[^<>()]*>\\s*)?([a-zA-Z_$][\\w$]*)\\s*\\(");
    /**
     * A call of a method on a name ({@code s.get(}, {@code this.s.get(}, {@code Procs.S.get(},
     * {@code Factory.create(}), with the name as group 1.
     */
    private static final Pattern QUALIFIED_CALL = Pattern.compile(
            "(?<![\\w$.])(?<!new\\s{1,20})((?:this\\s*\\.\\s*)?[a-zA-Z_$][\\w$]*(?:\\s*\\.\\s*[a-zA-Z_$][\\w$]*)*)"
                                                                  + "\\s*\\.\\s*(?:<[^<>()]*>\\s*)?[a-zA-Z_$][\\w$]*\\s*\\(");
    /** The parameters of a lambda: {@code e ->}, {@code (a, b) ->}, {@code (String n) ->}. */
    private static final Pattern LAMBDA_PARAMETERS = Pattern.compile("(?:\\(([^()]*)\\)|([a-zA-Z_$][\\w$]*))\\s*->");
    /** A lambda as a value: its parameters, then its body as group 1. */
    private static final Pattern LAMBDA_VALUE = Pattern.compile(
            "(?:\\([\\w$\\s,<>\\[\\].]*\\)|[a-zA-Z_$][\\w$]*)\\s*->(.*)", Pattern.DOTALL);
    /** An assignment, or an increment or decrement: code that changes a value. */
    private static final Pattern ASSIGNMENT = Pattern.compile("\\+\\+|--|(?<![=!<>])=(?!=)");
    /**
     * The fields of the route builder that the source may use without declaring them: the {@code log} of
     * {@code RouteBuilder}.
     */
    private static final Set<String> BUILDER_FIELDS = builderFields();

    private static Set<String> builderFields() {
        Set<String> names = new HashSet<>();
        for (Class<?> c = RouteBuilder.class;
             c != null && c != Object.class;
             c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!Modifier.isPrivate(f.getModifiers())) {
                    names.add(f.getName());
                }
            }
        }
        return names;
    }

    /** The names of the parameters of the lambdas of the code. */
    private static Set<String> lambdaParameters(String code) {
        Set<String> names = new HashSet<>();
        Matcher m = LAMBDA_PARAMETERS.matcher(code);
        while (m.find()) {
            if (m.group(2) != null) {
                names.add(m.group(2));
            } else {
                for (String parameter : m.group(1).split(",")) {
                    String[] words = parameter.strip().split("\\s+");
                    names.add(words[words.length - 1]);
                }
            }
        }
        return names;
    }

    /**
     * Whether the method called at {@code dot} is called on the value of a parenthesis that is not a call (a cast,
     * {@code ((Supplier) s).get()}) or on an element of an array: a value verify cannot name.
     */
    private static boolean onUnnamedValue(String code, int dot) {
        int i = dot - 1;
        while (i >= 0 && Character.isWhitespace(code.charAt(i))) {
            i--;
        }
        if (i < 0) {
            return false;
        }
        if (code.charAt(i) == ']') {
            return true;
        }
        if (code.charAt(i) != ')') {
            return false;
        }
        int depth = 0;
        for (; i >= 0; i--) {
            char c = code.charAt(i);
            if (c == ')') {
                depth++;
            } else if (c == '(' && --depth == 0) {
                break;
            }
        }
        int before = i - 1;
        while (before >= 0 && Character.isWhitespace(code.charAt(before))) {
            before--;
        }
        // a call, foo(...) or new Foo<T>(...), has a name or type arguments before its parenthesis
        return before < 0 || !(Character.isJavaIdentifierPart(code.charAt(before)) || code.charAt(before) == '>');
    }

    /**
     * Whether a call on {@code name} (the qualifier of the method, without blanks) runs code of the builder while the
     * routes are built. A parameter of a lambda is called when the lambda is, unless the source also has a variable or
     * field of that name. A variable or field of the source is read ({@link #plainVariable}); a field of it
     * ({@code s.f.get()}) is not. A name the source imports with {@code import static}, a field of a class of the
     * project ({@code Procs.S}) and a name verify cannot see hold values of code it does not read. A class
     * ({@code Factory.create(...)}, {@code TimeUnit.SECONDS.toMillis(1)}) runs its own code, as a static factory does.
     */
    private static boolean callsCode(String name, Code code, Set<String> parameters, Set<String> reading) {
        boolean self = name.startsWith("this.");
        String[] segments = (self ? name.substring(5) : name).split("\\.");
        String root = segments[0];
        if (!self && parameters.contains(root)
                && code.declarations(root).stream().allMatch(Code.Declaration::parameter)) {
            return false;
        }
        if (self || code.declares(root)) {
            return segments.length > 1 || !plainVariable(root, code, reading);
        }
        if (code.staticImports().contains(root)) {
            return true;
        }
        // the class is the first name that starts in upper case, after the names of its package
        int type = 0;
        while (type < segments.length && !Character.isUpperCase(segments[type].charAt(0))) {
            type++;
        }
        if (type == segments.length) {
            // the logger of RouteBuilder, or a variable the source does not declare
            return segments.length > 1 || !BUILDER_FIELDS.contains(root);
        }
        for (int i = type + 1; i < segments.length; i++) {
            if (!Character.isUpperCase(segments[i].charAt(0)) || segments[i].chars().noneMatch(Character::isLowerCase)) {
                // a field of a class: of Java or Camel, or of the project, holding code verify does not read
                return !javaOrCamel(String.join(".", Arrays.copyOfRange(segments, 0, type + 1)), code);
            }
        }
        return false;
    }

    /**
     * Whether calling a method on the variable or field {@code name} of the source runs no code of the builder: the
     * source declares it once, {@code final}, and no lambda has a parameter of that name, and its value is a lambda
     * whose body is an expression that only makes an object (a lambda, a method reference, or code that runs nothing of
     * the builder and changes no value), or {@code new X(...)} without a class body, as {@code new X(...).m()} is
     * judged. A block, a method reference as the value, a value of another file and anything else is not read.
     */
    private static boolean plainVariable(String name, Code code, Set<String> reading) {
        List<Code.Declaration> found = code.declarations(name);
        if (found.size() != 1 || !found.get(0).isFinal() || found.get(0).value() == null
                || lambdaParameters(code.names()).contains(name) || reading.contains(name)) {
            return false;
        }
        Set<String> path = new HashSet<>(reading);
        path.add(name);
        String value = found.get(0).value().strip();
        Matcher lambda = LAMBDA_VALUE.matcher(value);
        if (lambda.matches()) {
            String body = lambda.group(1).strip();
            if (body.startsWith("{")) {
                return false;
            }
            return LAMBDA.matcher(body).matches()
                    || !ASSIGNMENT.matcher(STRING.matcher(body).replaceAll("\"\"")).find()
                            && !runsBuilderCode(body, code, path, lambdaParameters(value));
        }
        int open = value.indexOf('(');
        return value.startsWith("new ") && open > 0 && closing(value, open, '(', ')') == value.length() - 1
                && !runsBuilderCode(value, code, path, Set.of());
    }

    /** Whether a class, as the source names it, is of Java or Camel: its code cannot reach the route builder. */
    private static boolean javaOrCamel(String type, Code code) {
        String name = type.contains(".") ? type : code.imports().get(type);
        if (name == null && !code.classes().contains(type)) {
            name = "java.lang." + type;
            try {
                Class.forName(name, false, ClassLoader.getPlatformClassLoader());
            } catch (ClassNotFoundException e) {
                return false;
            }
        }
        return name != null
                && (name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("org.apache.camel."));
    }

    /**
     * Whether a statement that the parser does not read is a field or local of an anonymous class that runs nothing of
     * the builder when it is made: {@code Processor p = new Processor() { ... };}. The base must be an interface of
     * Java or Camel, so no constructor of the project runs and calls one of its methods; the body has methods and
     * fields only, no initializer and no class, and is judged as an object of a route is ({@link #runsBuilderCode}). An
     * anonymous subclass of a class stays a limit.
     */
    static boolean plainAnonymous(String statement, Code code) {
        if (statement == null || code == Code.NONE) {
            return false;
        }
        String text = statement.strip();
        text = text.endsWith(";") ? text.substring(0, text.length() - 1).strip() : text;
        Matcher m = ANONYMOUS_FIELD.matcher(text);
        if (!m.lookingAt()) {
            return false;
        }
        int open = text.indexOf('{', m.end() - 1);
        if (open != m.end() - 1 || closing(text, open, '{', '}') != text.length() - 1
                || !onlyMethodsAndFields(blankStrings(text.substring(open + 1, text.length() - 1)))
                || !anInterface(m.group(1), code)) {
            return false;
        }
        String value = text.substring(text.indexOf('=') + 1);
        return !runsBuilderCode(value, code);
    }

    /** {@code [modifiers] Type name = new Base() {}}, with the base as group 1. */
    private static final Pattern ANONYMOUS_FIELD = Pattern.compile(
            "(?:(?:public|protected|private|static|final|transient|volatile)\\s+)*[\\w$.]+(?:\\s*<[^;=(){}]*>)?"
                                                                   + "(?:\\s*\\[\\s*])*\\s*[a-zA-Z_$][\\w$]*\\s*=\\s*new\\s+"
                                                                   + "([\\w$.]+)\\s*(?:<[^;=(){}]*>)?\\s*\\(\\s*\\)\\s*\\{");

    /** Whether a type, as the source names it, is an interface of Java or Camel. */
    private static boolean anInterface(String type, Code code) {
        if (!javaOrCamel(type, code)) {
            return false;
        }
        String name = type.contains(".") ? type : code.imports().getOrDefault(type, "java.lang." + type);
        try {
            return Class.forName(name, false, RouteReader.class.getClassLoader()).isInterface();
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /**
     * Whether a class body (strings blanked) has only methods and fields: no initializer block, static or not, no
     * class, and no field whose value has a class body or a block.
     */
    private static boolean onlyMethodsAndFields(String body) {
        int i = 0;
        while (i < body.length()) {
            char c = body.charAt(i);
            if (Character.isWhitespace(c) || c == ';') {
                i++;
                continue;
            }
            int depth = 0;
            int j = i;
            boolean value = false;
            for (; j < body.length(); j++) {
                char d = body.charAt(j);
                if (value && (d == '{' || d == '}')) {
                    // a value with a class body or a block, which is not read
                    return false;
                } else if (d == '(' || d == '[') {
                    depth++;
                } else if (d == ')' || d == ']') {
                    depth--;
                } else if (depth == 0 && d == '=') {
                    // the value of a field, up to its semicolon
                    value = true;
                } else if (depth == 0 && d == ';') {
                    break;
                } else if (depth == 0 && d == '{') {
                    // the body of a method, after its parameters and its throws clause
                    if (!METHOD_HEAD.matcher(body.substring(i, j)).matches()) {
                        return false;
                    }
                    j = closing(body, j, '{', '}');
                    if (j < 0) {
                        return false;
                    }
                    break;
                }
            }
            i = j + 1;
        }
        return true;
    }

    private static final Pattern METHOD_HEAD = Pattern.compile(
            "[^{}]*[a-zA-Z_$][\\w$]*\\s*\\([^{}]*\\)\\s*(?:throws\\s+[\\w$.]+(?:\\s*,\\s*[\\w$.]+)*\\s*)?",
            Pattern.DOTALL);

    /** The text with the content of its strings, characters and comments as blanks: the positions stay. */
    static String blank(String content, boolean strings) {
        StringBuilder sb = new StringBuilder(content);
        int i = 0;
        while (i < sb.length()) {
            char c = sb.charAt(i);
            int end;
            if (c == '/' && i + 1 < sb.length() && sb.charAt(i + 1) == '/') {
                end = content.indexOf('\n', i);
                end = end < 0 ? sb.length() : end;
                blank(sb, i, end);
            } else if (c == '/' && i + 1 < sb.length() && sb.charAt(i + 1) == '*') {
                end = content.indexOf("*/", i + 2);
                end = end < 0 ? sb.length() : end + 2;
                blank(sb, i, end);
            } else if (content.startsWith("\"\"\"", i)) {
                end = content.indexOf("\"\"\"", i + 3);
                end = end < 0 ? sb.length() : end + 3;
                if (strings) {
                    blank(sb, i + 3, end - 3);
                }
            } else if (c == '"' || c == '\'') {
                end = i + 1;
                while (end < sb.length() && sb.charAt(end) != c && sb.charAt(end) != '\n') {
                    end += sb.charAt(end) == '\\' ? 2 : 1;
                }
                end = Math.min(end + 1, sb.length());
                if (strings) {
                    blank(sb, i + 1, end - 1);
                }
            } else {
                end = i + 1;
            }
            i = end;
        }
        return sb.toString();
    }

    private static void blank(StringBuilder sb, int from, int to) {
        for (int i = from; i < to; i++) {
            if (sb.charAt(i) != '\n') {
                sb.setCharAt(i, ' ');
            }
        }
    }

    private static String blankStrings(String text) {
        return blank(text, true);
    }

    /**
     * What a Java source has that decides whether an object of its routes runs code of the route builder: the names it
     * imports with {@code import static}, the methods it declares, the classes it imports by name and those it
     * declares, its text without comments ({@code text}) and also without the content of strings ({@code names}), at
     * the same positions.
     */
    record Code(Set<String> staticImports, Set<String> methods, Map<String, String> imports, Set<String> classes,
            String text, String names) {

        static final Code NONE = new Code(Set.of(), Set.of(), Map.of(), Set.of(), "", "");

        /**
         * A declaration of a variable, field or parameter, with its value (null for none), whether it is final, and
         * whether it is a parameter of a method or a lambda ({@code (Exchange e)}), or a variable of a loop.
         */
        record Declaration(boolean isFinal, String value, boolean parameter) {
        }

        static Code of(String content) {
            String text = blank(content, false);
            String names = blank(content, true);
            Set<String> staticImports = new HashSet<>();
            Map<String, String> imports = new HashMap<>();
            Matcher m = IMPORT.matcher(names);
            while (m.find()) {
                String name = m.group(2);
                String simple = name.substring(name.lastIndexOf('.') + 1);
                if (m.group(1) != null) {
                    staticImports.add(simple);
                } else {
                    imports.put(simple, name);
                }
            }
            Set<String> classes = new HashSet<>();
            m = CLASS.matcher(names);
            while (m.find()) {
                classes.add(m.group(1));
            }
            return new Code(staticImports, declaredMethods(content), imports, classes, text, names);
        }

        /** Whether the source declares a variable, field or parameter of that name. */
        boolean declares(String name) {
            return !declarations(name).isEmpty();
        }

        /** The declarations of a variable, field or parameter of that name: {@code [modifiers] Type name}. */
        List<Declaration> declarations(String name) {
            List<Declaration> found = new ArrayList<>();
            Matcher m = Pattern.compile(DECLARATION + Pattern.quote(name) + "\\s*(=(?!=)|[;,):])").matcher(names);
            while (m.find()) {
                if (KEYWORDS.contains(m.group(2)) || NOT_TYPES.contains(m.group(2))
                        || "instanceof".equals(m.group(2))) {
                    continue;
                }
                String value = null;
                if (m.group(3).equals("=")) {
                    int end = valueEnd(m.end());
                    value = end > 0 ? text.substring(m.end(), end) : null;
                }
                found.add(new Declaration(
                        m.group(1).matches("(?s).*\\bfinal\\b.*"), value,
                        !m.group(3).equals(";") && inParentheses(m.start())));
            }
            return found;
        }

        /** Whether the position is in parentheses of the statement it is in, as the parameters of a method are. */
        private boolean inParentheses(int at) {
            int depth = 0;
            for (int i = at - 1; i >= 0; i--) {
                char c = names.charAt(i);
                if (c == ')') {
                    depth++;
                } else if (c == '(' && --depth < 0) {
                    return true;
                } else if (c == ';' || c == '{' || c == '}') {
                    return false;
                }
            }
            return false;
        }

        /** The end of a value at {@code from}: its semicolon, or -1 when a comma or a bracket ends it first. */
        private int valueEnd(int from) {
            int depth = 0;
            for (int i = from; i < names.length(); i++) {
                char c = names.charAt(i);
                if (c == '(' || c == '[' || c == '{') {
                    depth++;
                } else if (c == ')' || c == ']' || c == '}') {
                    if (--depth < 0) {
                        return -1;
                    }
                } else if (depth == 0 && c == ';') {
                    return i;
                } else if (depth == 0 && c == ',') {
                    // more than one variable in the declaration, or type arguments: not read
                    return -1;
                }
            }
            return -1;
        }

        private static final Pattern IMPORT = Pattern.compile("\\bimport\\s+(static\\s+)?([\\w$.]+)\\s*;");
        private static final Pattern CLASS = Pattern.compile("\\b(?:class|interface|enum|record)\\s+([a-zA-Z_$][\\w$]*)");
        /** The modifiers (group 1) and the type (group 2) of a declaration, before its name. */
        private static final String DECLARATION
                = "(?<![\\w$.])((?:(?:@[\\w$.]+|public|protected|private|static|final|transient|volatile)\\s+)*)"
                  + "([\\w$.]+(?:\\s*<[^;=(){}]*>)?(?:\\s*\\[\\s*])*)(?:\\s+|(?<=[>\\]])\\s*)";
    }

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
