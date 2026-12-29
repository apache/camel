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
package org.apache.camel.builder;

import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.CamelContext;
import org.apache.camel.CamelContextAware;
import org.apache.camel.Component;
import org.apache.camel.Endpoint;
import org.apache.camel.ErrorHandlerFactory;
import org.apache.camel.Ordered;
import org.apache.camel.Route;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.model.BeanFactoryDefinition;
import org.apache.camel.model.FromDefinition;
import org.apache.camel.model.InterceptDefinition;
import org.apache.camel.model.InterceptFromDefinition;
import org.apache.camel.model.InterceptSendToEndpointDefinition;
import org.apache.camel.model.Model;
import org.apache.camel.model.OnCompletionDefinition;
import org.apache.camel.model.OnExceptionDefinition;
import org.apache.camel.model.RouteConfigurationDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.RouteTemplateDefinition;
import org.apache.camel.model.RouteTemplatesDefinition;
import org.apache.camel.model.RoutesDefinition;
import org.apache.camel.model.TemplatedRouteDefinition;
import org.apache.camel.model.TemplatedRoutesDefinition;
import org.apache.camel.model.errorhandler.RefErrorHandlerDefinition;
import org.apache.camel.model.rest.RestConfigurationDefinition;
import org.apache.camel.model.rest.RestDefinition;
import org.apache.camel.model.rest.RestsDefinition;
import org.apache.camel.spi.DataFormat;
import org.apache.camel.spi.Language;
import org.apache.camel.spi.OnCamelContextEvent;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.ResourceAware;
import org.apache.camel.spi.RestConfiguration;
import org.apache.camel.spi.SupervisingRouteController;
import org.apache.camel.spi.annotations.Dataformat;
import org.apache.camel.support.LifecycleStrategySupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.function.ThrowingBiConsumer;
import org.apache.camel.util.function.ThrowingConsumer;
import org.apache.camel.util.function.VoidFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A <a href="http://camel.apache.org/dsl.html">Java DSL</a> which is used to build {@link Route} instances in a
 * {@link CamelContext} for smart routing.
 */
public abstract class RouteBuilder extends BuilderSupport implements RoutesBuilder, ModelRoutesBuilder, Ordered, ResourceAware {
    protected Logger log = LoggerFactory.getLogger(getClass());

    private Resource resource;
    private ErrorHandlerFactory contextErrorHandlerFactory;
    private final AtomicBoolean initialized = new AtomicBoolean();
    private final List<RouteBuilderLifecycleStrategy> lifecycleInterceptors = new ArrayList<>();
    private final List<TransformerBuilder> transformerBuilders = new ArrayList<>();
    private final List<ValidatorBuilder> validatorBuilders = new ArrayList<>();
    // XML and YAML DSL allows to define custom beans which we need to capture
    private final List<BeanFactoryDefinition<?>> beans = new ArrayList<>();

    private RestsDefinition restCollection = new RestsDefinition();
    private RestConfigurationDefinition restConfiguration;
    private final RoutesDefinition routeCollection = new RoutesDefinition();
    private RouteTemplatesDefinition routeTemplateCollection = new RouteTemplatesDefinition();
    private TemplatedRoutesDefinition templatedRouteCollection = new TemplatedRoutesDefinition();

    protected RouteBuilder() {
        this(null);
    }

    protected RouteBuilder(CamelContext context) {
        super(context);
    }

    /**
     * The {@link Resource} which is the source code for this route (such as XML, YAML, Groovy or Java source file)
     */
    public Resource getResource() {
        return resource;
    }

    /**
     * Sets the {@link Resource} which is the source code for this route (such as XML, YAML, Groovy or Java source file)
     */
    public void setResource(Resource resource) {
        this.resource = resource;
    }

    /**
     * Add routes to a context using a lambda expression. It can be used as following:
     *
     * <pre>
     * RouteBuilder.addRoutes(context, rb ->
     *     rb.from("direct:inbound").bean(MyBean.class)));
     * </pre>
     *
     * @param  context   the camel context to add routes
     * @param  rbc       a lambda expression receiving the {@code RouteBuilder} to use to create routes
     * @throws Exception if an error occurs
     */
    public static void addRoutes(CamelContext context, LambdaRouteBuilder rbc) throws Exception {
        context.addRoutes(new RouteBuilder(context) {
            @Override
            public void configure() throws Exception {
                rbc.accept(this);
            }
        });
    }

    /**
     * Loads {@link RoutesBuilder} from {@link Resource} using the given consumer to create a {@link RouteBuilder}
     * instance.
     *
     * @param  resource the resource to be loaded.
     * @param  consumer the function used to create a {@link RoutesBuilder}
     * @return          a {@link RoutesBuilder}
     */
    public static RouteBuilder loadRoutesBuilder(
            Resource resource, ThrowingBiConsumer<Reader, RouteBuilder, Exception> consumer) {
        return new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                CamelContextAware.trySetCamelContext(resource, getContext());

                try (Reader reader = resource.getReader()) {
                    consumer.accept(reader, this);
                }
            }
        };
    }

    /**
     * Loads {@link RoutesBuilder} using the given consumer to create a {@link RouteBuilder} instance.
     *
     * @param  consumer the function used to create a {@link RoutesBuilder}
     * @return          a {@link RoutesBuilder}
     */
    public static RouteBuilder loadRoutesBuilder(ThrowingConsumer<RouteBuilder, Exception> consumer) {
        return new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                consumer.accept(this);
            }
        };
    }

    /**
     * Override this method to define ordering of {@link RouteBuilder} classes that are added to Camel from various
     * runtimes such as camel-main, camel-spring-boot. This allows end users to control the ordering if some routes must
     * be added and started before others.
     * <p>
     * Use low numbers for higher priority. Normally the sorting will start from 0 and move upwards. So if you want to
     * be last then use {@link Integer#MAX_VALUE} or eg {@link #LOWEST}.
     */
    @Override
    public int getOrder() {
        return LOWEST;
    }

    @Override
    public String toString() {
        return getRouteCollection().toString();
    }

    /**
     * <b>Called on initialization to build the routes using the fluent builder syntax.</b>
     * <p>
     * This is a central method for RouteBuilder implementations to implement the routes using the Java fluent builder
     * syntax.
     *
     * @throws Exception can be thrown during configuration
     */
    public abstract void configure() throws Exception;

    /**
     * <b>Called on initialization to build routes configuration (global routes configurations) using the fluent builder
     * syntax.</b>
     *
     * @throws Exception can be thrown during configuration
     */
    public void configuration() throws Exception {
        // noop
    }

    /**
     * To customize a given component / data format / language / service using Java lambda style. This is only intended
     * for low-code integrations where you have a minimal set of code and files, to make it easy and quick to
     * customize/configure components directly in a single {@link RouteBuilder} class.
     *
     * @param type the type such as a component FQN class name
     * @param code callback for customizing the component instance (if present)
     */
    public <T> void customize(Class<T> type, VoidFunction<T> code) throws Exception {
        ObjectHelper.notNull(type, "type", this);
        ObjectHelper.notNull(code, "code", this);

        // custom may be stored directly in registry so lookup first here
        T obj = getContext().getRegistry().findSingleByType(type);
        // try component / dataformat / language
        if (obj == null && Component.class.isAssignableFrom(type)) {
            org.apache.camel.spi.annotations.Component ann
                    = type.getAnnotation(org.apache.camel.spi.annotations.Component.class);
            if (ann != null) {
                String name = ann.value();
                // just grab first scheme name if the component has scheme alias (eg http,https)
                if (name.contains(",")) {
                    name = StringHelper.before(name, ",");
                }
                // do not auto-start component as we need to configure it first
                obj = (T) getCamelContext().getComponent(name, true, false);
            }
            // NOTE: SubComponent class is not available at compilation time.
            if (obj != null && !type.getName().equals("org.apache.camel.component.stub.StubComponent") // NOSONAR
                    && "org.apache.camel.component.stub.StubComponent".equals(obj.getClass().getName())) { // NOSONAR
                // if we run in stub mode then we can't apply the configuration as we stubbed the actual component
                obj = null;
            }
        }
        if (obj == null && DataFormat.class.isAssignableFrom(type)) {
            // it's maybe a dataformat
            Dataformat ann
                    = type.getAnnotation(Dataformat.class);
            if (ann != null) {
                String name = ann.value();
                obj = (T) getCamelContext().resolveDataFormat(name);
            }
        }
        if (obj == null && Language.class.isAssignableFrom(type)) {
            // it's maybe a dataformat
            org.apache.camel.spi.annotations.Language ann
                    = type.getAnnotation(org.apache.camel.spi.annotations.Language.class);
            if (ann != null) {
                String name = ann.value();
                obj = (T) getCamelContext().resolveLanguage(name);
            }
        }
        // it may be a special service
        if (obj == null) {
            obj = getContext().hasService(type);
        }
        if (obj != null) {
            code.apply(obj);
        }
    }

    /**
     * To customize a given component / data format / language / service using Java lambda style. This is only intended
     * for low-code integrations where you have a minimal set of code and files, to make it easy and quick to
     * customize/configure components directly in a single {@link RouteBuilder} class.
     *
     * @param name the name of the component / service
     * @param type the type such as a component FQN class name
     * @param code callback for customizing the component instance (if present)
     */
    public <T> void customize(String name, Class<T> type, VoidFunction<T> code) throws Exception {
        ObjectHelper.notNull(name, "name", this);
        ObjectHelper.notNull(type, "type", this);
        ObjectHelper.notNull(code, "code", this);

        T obj = getContext().getRegistry().lookupByNameAndType(name, type);
        if (obj == null && Component.class.isAssignableFrom(type)) {
            // do not auto-start component as we need to configure it first
            obj = (T) getCamelContext().getComponent(name, true, false);
            // NOTE: SubComponent class is not available at compilation time.
            if (obj != null && !"stub".equals(name)
                    && "org.apache.camel.component.stub.StubComponent".equals(obj.getClass().getName())) { // NOSONAR
                // if we run in stub mode then we can't apply the configuration as we stubbed the actual component
                obj = null;
            }
        }
        if (obj == null && DataFormat.class.isAssignableFrom(type)) {
            obj = (T) getCamelContext().resolveDataFormat(name);
        }
        if (obj == null && Language.class.isAssignableFrom(type)) {
            obj = (T) getCamelContext().resolveLanguage(name);
        }
        if (obj != null) {
            code.apply(obj);
        }
    }

    /**
     * Binds the bean to the repository (if possible).
     *
     * @param id   the id of the bean
     * @param bean the bean
     */
    public void bindToRegistry(String id, Object bean) {
        getContext().getRegistry().bind(id, bean);
    }

    /**
     * Binds the bean to the repository (if possible).
     *
     * @param id   the id of the bean
     * @param type the type of the bean to associate the binding
     * @param bean the bean
     */
    public void bindToRegistry(String id, Class<?> type, Object bean) {
        getContext().getRegistry().bind(id, type, bean);

    }

    /**
     * A utility method allowing to build any data format using a fluent syntax as shown in the next example:
     *
     * <pre>
     * {@code
     * from("jms:queue:orders")
     *         .marshal(
     *                 dataFormat()
     *                         .swiftMt()
     *                         .writeInJson(true)
     *                         .end())
     *         .to("file:data");
     * }
     * </pre>
     *
     * @return an entry point to the builder of all supported data formats.
     */
    public DataFormatBuilderFactory dataFormat() {
        return new DataFormatBuilderFactory();
    }

    /**
     * A utility method allowing to build any language using a fluent syntax as shown in the next example:
     *
     * <pre>
     * {@code
     * from("file:data")
     *         .split(
     *                 expression()
     *                         .tokenize()
     *                         .token("\n")
     *                         .end())
     *         .process("processEntry");
     * }
     * </pre>
     *
     * @return an entry point to the builder of all supported languages.
     */
    public LanguageBuilderFactory expression() {
        return new LanguageBuilderFactory();
    }

    /**
     * Configures the REST services
     *
     * @return the builder
     */
    public RestConfigurationDefinition restConfiguration() {
        if (restConfiguration == null) {
            restConfiguration = new RestConfigurationDefinition();
        }
        return restConfiguration;
    }

    /**
     * Creates a new route template
     *
     * @return the builder
     */
    public RouteTemplateDefinition routeTemplate(String id) {
        getRouteTemplateCollection().setCamelContext(getContext());
        RouteTemplateDefinition answer = getRouteTemplateCollection().routeTemplate(id);
        configureRouteTemplate(answer);
        return answer;
    }

    /**
     * Creates a new templated route
     *
     * @return the builder
     */
    public TemplatedRouteDefinition templatedRoute(String routeTemplateId) {
        getTemplatedRouteCollection().setCamelContext(getContext());
        TemplatedRouteDefinition answer = getTemplatedRouteCollection().templatedRoute(routeTemplateId);
        configureTemplatedRoute(answer);
        return answer;
    }

    /**
     * Creates a new REST service
     *
     * @return the builder
     */
    public RestDefinition rest() {
        getRestCollection().setCamelContext(getContext());
        if (resource != null) {
            getRestCollection().setResource(resource);
        }
        RestDefinition answer = getRestCollection().rest();
        configureRest(answer);
        return answer;
    }

    /**
     * Creates a new REST service
     *
     * @param  path the base path
     * @return      the builder
     */
    public RestDefinition rest(String path) {
        getRestCollection().setCamelContext(getContext());
        if (resource != null) {
            getRestCollection().setResource(resource);
        }
        RestDefinition answer = getRestCollection().rest(path);
        configureRest(answer);
        return answer;
    }

    /**
     * Create a new {@code TransformerBuilder}.
     *
     * @return the builder
     */
    public TransformerBuilder transformer() {
        TransformerBuilder tdb = new TransformerBuilder();
        transformerBuilders.add(tdb);
        return tdb;
    }

    /**
     * Create a new {@code ValidatorBuilder}.
     *
     * @return the builder
     */
    public ValidatorBuilder validator() {
        ValidatorBuilder vb = new ValidatorBuilder();
        validatorBuilders.add(vb);
        return vb;
    }

    /**
     * Creates a new route from the given URI input
     *
     * @param  uri the from uri
     * @return     the builder
     */
    public RouteDefinition from(String uri) {
        getRouteCollection().setCamelContext(getContext());
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        RouteDefinition answer = getRouteCollection().from(uri);
        configureRoute(answer);
        return answer;
    }

    /**
     * Creates a new route from the given URI input
     *
     * @param  uri  the String formatted from uri
     * @param  args arguments for the string formatting of the uri
     * @return      the builder
     */
    public RouteDefinition fromF(String uri, Object... args) {
        getRouteCollection().setCamelContext(getContext());
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        RouteDefinition answer = getRouteCollection().from(String.format(uri, args));
        configureRoute(answer);
        return answer;
    }

    /**
     * Creates an input to the route, and use a variable to store a copy of the incoming message body (only body, not
     * headers). This is handy for easy access to the incoming message body via variables.
     *
     * @param  uri      the from uri
     * @param  variable the name of the variable
     * @return          the builder
     */
    public RouteDefinition fromV(String uri, String variable) {
        getRouteCollection().setCamelContext(getContext());
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        RouteDefinition answer = getRouteCollection().fromV(uri, variable);
        configureRoute(answer);
        return answer;
    }

    /**
     * Creates a new route from the given endpoint
     *
     * @param  endpoint the from endpoint
     * @return          the builder
     */
    public RouteDefinition from(Endpoint endpoint) {
        getRouteCollection().setCamelContext(getContext());
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        RouteDefinition answer = getRouteCollection().from(endpoint);
        configureRoute(answer);
        return answer;
    }

    /**
     * Creates a new route from the given endpoint
     *
     * @param  endpoint the from endpoint
     * @return          the builder
     */
    public RouteDefinition from(EndpointConsumerBuilder endpoint) {
        getRouteCollection().setCamelContext(getContext());
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        RouteDefinition answer = getRouteCollection().from(endpoint);
        configureRoute(answer);
        return answer;
    }

    /**
     * Creates an input to the route, and use a variable to store a copy of the incoming message body (only body, not
     * headers). This is handy for easy access to the incoming message body via variables.
     *
     * @param  endpoint the from endpoint
     * @param  variable the name of the variable
     * @return          the builder
     */
    public RouteDefinition fromV(EndpointConsumerBuilder endpoint, String variable) {
        getRouteCollection().setCamelContext(getContext());
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        RouteDefinition answer = getRouteCollection().fromV(endpoint, variable);
        configureRoute(answer);
        return answer;
    }

    /**
     * Installs the given <a href="http://camel.apache.org/error-handler.html">error handler</a> builder
     *
     * @param errorHandlerFactory the error handler to be used by default for all child routes
     */
    public void errorHandler(ErrorHandlerFactory errorHandlerFactory) {
        if (!getRouteCollection().getRoutes().isEmpty()) {
            throw new IllegalArgumentException("errorHandler must be defined before any routes in the RouteBuilder");
        }
        getRouteCollection().setCamelContext(getContext());
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        setErrorHandlerFactory(errorHandlerFactory);
    }

    /**
     * Installs the given <a href="http://camel.apache.org/error-handler.html">error handler</a> builder
     *
     * @param ref reference to the error handler to use
     */
    public void errorHandler(String ref) {
        if (!getRouteCollection().getRoutes().isEmpty()) {
            throw new IllegalArgumentException("errorHandler must be defined before any routes in the RouteBuilder");
        }
        getRouteCollection().setCamelContext(getContext());
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        setErrorHandlerFactory(new RefErrorHandlerDefinition(ref));
    }

    /**
     * Injects a property placeholder value with the given key converted to the given type.
     *
     * @param  key       the property key
     * @param  type      the type to convert the value as
     * @return           the value, or <code>null</code> if value is empty
     * @throws Exception is thrown if property with key not found or error converting to the given type.
     */
    public <T> T propertyInject(String key, Class<T> type) throws Exception {
        StringHelper.notEmpty(key, "key");
        ObjectHelper.notNull(type, "Class type");

        // the properties component is mandatory
        PropertiesComponent pc = getContext().getPropertiesComponent();
        // resolve property
        Optional<String> value = pc.resolveProperty(key);

        if (value.isPresent()) {
            return getContext().getTypeConverter().mandatoryConvertTo(type, value.get());
        } else {
            return null;
        }
    }

    /**
     * Refers to the property placeholder
     *
     * @param  key the property key
     * @return     the reference to the property using syntax {{key}}
     */
    public String property(String key) {
        return PropertiesComponent.PREFIX_TOKEN + key + PropertiesComponent.SUFFIX_TOKEN;
    }

    /**
     * Adds a route for an interceptor that intercepts every processing step of the main route path.
     *
     * @return the builder
     */
    public InterceptDefinition intercept() {
        if (!getRouteCollection().getRoutes().isEmpty()) {
            throw new IllegalArgumentException("intercept must be defined before any routes in the RouteBuilder");
        }
        getRouteCollection().setCamelContext(getContext());
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        return getRouteCollection().intercept();
    }

    /**
     * Adds a route for an interceptor that intercepts incoming messages on any inputs in this route
     *
     * @return the builder
     */
    public InterceptFromDefinition interceptFrom() {
        if (!getRouteCollection().getRoutes().isEmpty()) {
            throw new IllegalArgumentException("interceptFrom must be defined before any routes in the RouteBuilder");
        }
        getRouteCollection().setCamelContext(getContext());
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        return getRouteCollection().interceptFrom();
    }

    /**
     * Adds a route for an interceptor that intercepts incoming messages on the given endpoint.
     *
     * @param  uri endpoint uri
     * @return     the builder
     */
    public InterceptFromDefinition interceptFrom(String uri) {
        if (!getRouteCollection().getRoutes().isEmpty()) {
            throw new IllegalArgumentException("interceptFrom must be defined before any routes in the RouteBuilder");
        }
        getRouteCollection().setCamelContext(getContext());
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        return getRouteCollection().interceptFrom(uri);
    }

    /**
     * Applies a route for an interceptor if an exchange is send to the given endpoint
     *
     * @param  uri endpoint uri
     * @return     the builder
     */
    public InterceptSendToEndpointDefinition interceptSendToEndpoint(String uri) {
        if (!getRouteCollection().getRoutes().isEmpty()) {
            throw new IllegalArgumentException("interceptSendToEndpoint must be defined before any routes in the RouteBuilder");
        }
        getRouteCollection().setCamelContext(getContext());
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        return getRouteCollection().interceptSendToEndpoint(uri);
    }

    /**
     * <a href="http://camel.apache.org/exception-clause.html">Exception clause</a> for catching certain exceptions and
     * handling them.
     *
     * @param  exception exception to catch
     * @return           the builder
     */
    public OnExceptionDefinition onException(Class<? extends Throwable> exception) {
        // is only allowed at the top currently
        if (!getRouteCollection().getRoutes().isEmpty()) {
            throw new IllegalArgumentException("onException must be defined before any routes in the RouteBuilder");
        }
        getRouteCollection().setCamelContext(getContext());
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        return getRouteCollection().onException(exception);
    }

    /**
     * <a href="http://camel.apache.org/exception-clause.html">Exception clause</a> for catching certain exceptions and
     * handling them.
     *
     * @param  exceptions list of exceptions to catch
     * @return            the builder
     */
    @SafeVarargs
    public final OnExceptionDefinition onException(Class<? extends Throwable>... exceptions) {
        OnExceptionDefinition last = null;
        for (Class<? extends Throwable> ex : exceptions) {
            last = last == null ? onException(ex) : last.onException(ex);
        }
        return last != null ? last : onException(Exception.class);
    }

    /**
     * <a href="http://camel.apache.org/oncompletion.html">On completion</a> callback for doing custom routing when the
     * {@link org.apache.camel.Exchange} is complete.
     *
     * @return the builder
     */
    public OnCompletionDefinition onCompletion() {
        // is only allowed at the top currently
        if (!getRouteCollection().getRoutes().isEmpty()) {
            throw new IllegalArgumentException("onCompletion must be defined before any routes in the RouteBuilder");
        }
        getRouteCollection().setCamelContext(getContext());
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        return getRouteCollection().onCompletion();
    }

    @Override
    public void prepareModel(CamelContext context) throws Exception {
        // must configure routes before rests
        configureRoutes(context);
        configureRests(context);

        // but populate rests before routes, as we want to turn rests into routes
        populateBeans();
        populateRests();
        populateTransformers();
        populateValidators();
        populateRouteTemplates();

        // ensure routes are prepared before being populated
        for (RouteDefinition route : routeCollection.getRoutes()) {
            routeCollection.prepareRoute(route);
        }
    }

    @Override
    public void addRoutesToCamelContext(CamelContext context) throws Exception {
        prepareModel(context);

        warnIfNotUsed();

        // this will add the routes to camel
        populateRoutes();

        if (this instanceof OnCamelContextEvent onCamelContextEvent) {
            context.addLifecycleStrategy(LifecycleStrategySupport.adapt(onCamelContextEvent));
        }
    }

    @Override
    public void addTemplatedRoutesToCamelContext(CamelContext context) throws Exception {
        populateTemplatedRoutes(context);
    }

    @Override
    public Set<String> updateRoutesToCamelContext(CamelContext context) throws Exception {
        Set<String> answer = new LinkedHashSet<>();

        // must configure routes before rests
        configureRoutes(context);
        configureRests(context);

        // but populate rests before routes, as we want to turn rests into routes
        populateBeans();
        populateRests();
        populateTransformers();
        populateValidators();
        populateRouteTemplates();

        // ensure routes are prepared before being populated
        for (RouteDefinition route : routeCollection.getRoutes()) {
            routeCollection.prepareRoute(route);
        }

        warnIfNotUsed();

        // trigger update of the routes
        populateOrUpdateRoutes();

        // trigger reloaded routes to be started if under supervising controller
        // as this requires to be done manually via the controller
        // the default route controller will auto-start routes when added to camel
        if (getContext().getRouteController() instanceof SupervisingRouteController src) {
            src.startRoutes(true);
        }

        if (this instanceof OnCamelContextEvent onCamelContextEvent) {
            context.addLifecycleStrategy(LifecycleStrategySupport.adapt(onCamelContextEvent));
        }

        for (RouteDefinition route : routeCollection.getRoutes()) {
            String id = route.getRouteId();
            answer.add(id);
        }

        return answer;
    }

    @Override
    public Set<String> updateTemplatedRoutesToCamelContext(CamelContext context) throws Exception {
        Set<String> answer = new LinkedHashSet<>();
        // only a templated route with a route id replaces its existing route: one without an id would be created
        // again next to the existing route on every update, so it is left as it is (CAMEL-25616)
        List<TemplatedRouteDefinition> templatedRoutes = getTemplatedRouteCollection().getTemplatedRoutes().stream()
                .filter(t -> t.getRouteId() != null)
                .toList();
        if (templatedRoutes.isEmpty()) {
            return answer;
        }

        // a route created from a templated route replaces an existing route with the same id, so the routes created
        // are those whose definition was not in the model before
        Model model = context.getCamelContextExtension().getContextPlugin(Model.class);
        Set<RouteDefinition> before = Collections.newSetFromMap(new IdentityHashMap<>());
        before.addAll(model.getRouteDefinitions());

        getTemplatedRouteCollection().setCamelContext(context);
        model.addRouteFromTemplatedRoutes(templatedRoutes);

        for (RouteDefinition route : model.getRouteDefinitions()) {
            if (!before.contains(route) && route.getRouteId() != null) {
                answer.add(route.getRouteId());
            }
        }

        // the routes created must be started, same as in updateRoutesToCamelContext
        if (context.getRouteController() instanceof SupervisingRouteController src) {
            src.startRoutes(true);
        }

        return answer;
    }

    /**
     * Configures the routes
     *
     * @param  context   the Camel context
     * @return           the routes configured
     * @throws Exception can be thrown during configuration
     */
    public RoutesDefinition configureRoutes(CamelContext context) throws Exception {
        setCamelContext(context);
        checkInitialized();
        routeCollection.setCamelContext(context);
        return routeCollection;
    }

    /**
     * Configures the rests
     *
     * @param  context   the Camel context
     * @return           the rests configured
     * @throws Exception can be thrown during configuration
     */
    public RestsDefinition configureRests(CamelContext context) throws Exception {
        setCamelContext(context);
        restCollection.setCamelContext(context);
        return restCollection;
    }

    @Override
    public void setErrorHandlerFactory(ErrorHandlerFactory errorHandlerFactory) {
        super.setErrorHandlerFactory(errorHandlerFactory);
        getRouteCollection().setErrorHandlerFactory(getErrorHandlerFactory());
        getRouteTemplateCollection().setErrorHandlerFactory(getErrorHandlerFactory());
    }

    /**
     * Adds the given {@link RouteBuilderLifecycleStrategy} to be used.
     */
    public void addLifecycleInterceptor(RouteBuilderLifecycleStrategy interceptor) {
        lifecycleInterceptors.add(interceptor);
    }

    /**
     * Adds the given {@link RouteBuilderLifecycleStrategy}.
     */
    public void removeLifecycleInterceptor(RouteBuilderLifecycleStrategy interceptor) {
        lifecycleInterceptors.remove(interceptor);
    }

    /**
     * A utility method allowing to build any tokenizer using a fluent syntax as shown in the next example:
     *
     * <pre>
     * {@code
     * from("jms:queue:orders")
     *         .tokenize(
     *                 tokenizer()
     *                         .byParagraph()
     *                         .maxTokens(1024)
     *                         .end())
     *         .to("qdrant:db");
     * }
     * </pre>
     *
     * @return     an entry point to the builder of all supported tokenizers.
     * @deprecated use {@link #chunker()} with {@link org.apache.camel.model.ProcessorDefinition#chunk} (the Chunk EIP
     *             of camel-langchain4j-chunker)
     */
    @Deprecated(since = "4.25.0")
    public TokenizerBuilderFactory tokenizer() {
        return new TokenizerBuilderFactory();
    }

    /**
     * The document splitters of the Chunk EIP, which chunks a text or a document into a List of segments of bounded
     * size, for embedding them in a vector database:
     *
     * <pre>
     * {@code
     * from("file:inbox")
     *         .chunk(chunker().recursive().maxSegmentSize(1000).maxOverlap(200).parser("apache-pdfbox").end())
     *         .split(body())
     *         .to("direct:embed");
     * }
     * </pre>
     *
     * It only builds the model: the processor is in camel-langchain4j-chunker.
     *
     * @return an entry point to the builder of the document splitters
     */
    public ChunkerBuilderFactory chunker() {
        return new ChunkerBuilderFactory();
    }

    // Implementation methods
    // -----------------------------------------------------------------------

    protected void checkInitialized() throws Exception {
        if (initialized.compareAndSet(false, true)) {
            CamelContext camelContext = getContext();
            initializeCamelContext(camelContext);

            List<RouteBuilderLifecycleStrategy> strategies = new ArrayList<>(lifecycleInterceptors);
            strategies.addAll(camelContext.getRegistry().findByType(RouteBuilderLifecycleStrategy.class));
            strategies.sort(Comparator.comparing(Ordered::getOrder));

            for (RouteBuilderLifecycleStrategy interceptor : strategies) {
                interceptor.beforeConfigure(this);
            }

            configure();

            // remember the source resource
            getRouteCollection().setResource(getResource());
            getRestCollection().setResource(getResource());
            getRouteTemplateCollection().setResource(getResource());
            getTemplatedRouteCollection().setResource(getResource());
            for (BeanFactoryDefinition def : beans) {
                def.setResource(getResource());
            }
            // the route templates and templated routes are created before the resource is set on their collections
            // (the routes get their resource when they are prepared)
            for (RouteTemplateDefinition def : getRouteTemplateCollection().getRouteTemplates()) {
                if (def.getResource() == null) {
                    def.setResource(getResource());
                }
            }
            for (TemplatedRouteDefinition def : getTemplatedRouteCollection().getTemplatedRoutes()) {
                if (def.getResource() == null) {
                    def.setResource(getResource());
                }
            }

            for (RouteDefinition route : getRouteCollection().getRoutes()) {
                // ensure the route is prepared after configure method is complete
                getRouteCollection().prepareRoute(route);
            }

            for (RouteBuilderLifecycleStrategy interceptor : strategies) {
                interceptor.afterConfigure(this);
            }
        }
    }

    /**
     * The onException, errorHandler, onCompletion and intercepts are only for the routes of the same route builder (or
     * file), so without any routes they do nothing: often they are meant for the routes of the other route builders,
     * which is what a route configuration is for.
     */
    private void warnIfNotUsed() {
        // the rests are routes by now
        if (!getRouteCollection().getRoutes().isEmpty()) {
            return;
        }
        List<String> names = new ArrayList<>();
        if (!getRouteCollection().getOnExceptions().isEmpty()) {
            names.add("onException");
        }
        if (!getRouteCollection().getIntercepts().isEmpty()) {
            names.add("intercept");
        }
        if (!getRouteCollection().getInterceptFroms().isEmpty()) {
            names.add("interceptFrom");
        }
        if (!getRouteCollection().getInterceptSendTos().isEmpty()) {
            names.add("interceptSendToEndpoint");
        }
        if (!getRouteCollection().getOnCompletions().isEmpty()) {
            names.add("onCompletion");
        }
        // the error handler (and only that) is also for the route templates, and can be the one of the CamelContext
        ErrorHandlerFactory errorHandler = getRouteCollection().getErrorHandlerFactory();
        if (errorHandler != null && errorHandler != contextErrorHandlerFactory
                && getRouteTemplateCollection().getRouteTemplates().isEmpty()) {
            names.add("errorHandler");
        }
        if (!names.isEmpty()) {
            boolean file = getResource() != null;
            log.warn("The {} in {} is not used, as it is only for the routes in the same {}, which has none."
                     + " Use a route configuration without an id to share it with the routes of all route builders and files.",
                    String.join(", ", names), file ? getResource().getLocation() : getClass().getName(),
                    file ? "file" : "route builder");
        }
    }

    protected void initializeCamelContext(CamelContext camelContext) {
        // Set the CamelContext ErrorHandler here
        contextErrorHandlerFactory = camelContext.getCamelContextExtension().getErrorHandlerFactory();
        if (contextErrorHandlerFactory != null) {
            setErrorHandlerFactory(contextErrorHandlerFactory);
        }
        // inject camel context on collections
        getRouteCollection().setCamelContext(camelContext);
        getRestCollection().setCamelContext(camelContext);
        getRouteTemplateCollection().setCamelContext(camelContext);
        getTemplatedRouteCollection().setCamelContext(camelContext);
    }

    protected void populateTemplatedRoutes() throws Exception {
        populateTemplatedRoutes(notNullCamelContext());
    }

    private void populateTemplatedRoutes(CamelContext camelContext) throws Exception {
        getTemplatedRouteCollection().setCamelContext(camelContext);
        camelContext.getCamelContextExtension().getContextPlugin(Model.class)
                .addRouteFromTemplatedRoutes(getTemplatedRouteCollection().getTemplatedRoutes());
    }

    /**
     * @return                          the current context if it is not {@code null}
     * @throws IllegalArgumentException if the {@code CamelContext} has not been set.
     */
    private CamelContext notNullCamelContext() {
        CamelContext camelContext = getContext();
        if (camelContext == null) {
            throw new IllegalArgumentException("CamelContext has not been injected!");
        }
        return camelContext;
    }

    protected void populateRouteTemplates() throws Exception {
        CamelContext camelContext = notNullCamelContext();
        getRouteTemplateCollection().setCamelContext(camelContext);
        camelContext.getCamelContextExtension().getContextPlugin(Model.class)
                .addRouteTemplateDefinitions(getRouteTemplateCollection().getRouteTemplates());
    }

    protected void populateRoutes() throws Exception {
        CamelContext camelContext = notNullCamelContext();
        getRouteCollection().setCamelContext(camelContext);
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        camelContext.getCamelContextExtension().getContextPlugin(Model.class)
                .addRouteDefinitions(getRouteCollection().getRoutes());
    }

    protected void populateOrUpdateRoutes() throws Exception {
        CamelContext camelContext = notNullCamelContext();
        getRouteCollection().setCamelContext(camelContext);
        if (resource != null) {
            getRouteCollection().setResource(resource);
        }
        // must stop and remove existing running routes
        for (RouteDefinition route : getRouteCollection().getRoutes()) {
            camelContext.getRouteController().stopRoute(route.getRouteId());
            camelContext.removeRoute(route.getRouteId());
        }
        camelContext.getCamelContextExtension().getContextPlugin(Model.class)
                .addRouteDefinitions(getRouteCollection().getRoutes());
    }

    protected void populateRests() throws Exception {
        CamelContext camelContext = notNullCamelContext();
        getRestCollection().setCamelContext(camelContext);

        // setup rest configuration before adding the rests
        if (restConfiguration != null) {
            restConfiguration.asRestConfiguration(getContext(), camelContext.getRestConfiguration());
            if (restConfiguration.getResource() == null) {
                restConfiguration.setResource(getResource());
            }
            camelContext.getCamelContextExtension().getContextPlugin(Model.class)
                    .addRestConfigurationDefinition(restConfiguration);
        }

        // cannot add rests as routes yet as we need to initialize this
        // specially
        camelContext.getCamelContextExtension().getContextPlugin(Model.class).addRestDefinitions(getRestCollection().getRests(),
                false);

        // convert rests api-doc into routes so they are routes for runtime
        RestConfiguration config = camelContext.getRestConfiguration();

        if (config.getApiContextPath() != null) {
            // avoid adding rest-api multiple times, in case multiple
            // RouteBuilder classes is added
            // to the CamelContext, as we only want to setup rest-api once
            // so we check all existing routes if they have rest-api route
            // already added
            boolean hasRestApi = false;
            for (RouteDefinition route : camelContext.getCamelContextExtension().getContextPlugin(Model.class)
                    .getRouteDefinitions()) {
                FromDefinition from = route.getInput();
                if (from.getEndpointUri() != null && from.getEndpointUri().startsWith("rest-api:")) {
                    hasRestApi = true;
                }
            }
            if (!hasRestApi) {
                RouteDefinition route = RestDefinition.asRouteApiDefinition(camelContext, config);
                log.debug("Adding routeId: {} as rest-api route", route.getId());
                getRouteCollection().route(route);
            }
        }

        // add rest as routes and have them prepared as well via
        // routeCollection.route method
        getRestCollection().getRests()
                .forEach(rest -> rest.asRouteDefinition(getContext()).forEach(route -> getRouteCollection().route(route)));
    }

    protected void populateTransformers() {
        CamelContext camelContext = notNullCamelContext();
        for (TransformerBuilder tdb : transformerBuilders) {
            tdb.configure(camelContext);
        }
    }

    protected void populateValidators() {
        CamelContext camelContext = notNullCamelContext();
        for (ValidatorBuilder vb : validatorBuilders) {
            vb.configure(camelContext);
        }
    }

    protected void populateBeans() {
        CamelContext camelContext = notNullCamelContext();

        Model model = camelContext.getCamelContextExtension().getContextPlugin(Model.class);
        for (BeanFactoryDefinition<?> def : beans) {
            // add to model
            model.addCustomBean(def);
        }
    }

    @Override
    public RoutesDefinition getRoutes() {
        return getRouteCollection();
    }

    @Override
    public RestsDefinition getRests() {
        return getRestCollection();
    }

    public List<BeanFactoryDefinition<?>> getBeans() {
        return beans;
    }

    public RestsDefinition getRestCollection() {
        return restCollection;
    }

    public void setRestCollection(RestsDefinition restCollection) {
        this.restCollection = restCollection;
    }

    public RestConfigurationDefinition getRestConfiguration() {
        return restConfiguration;
    }

    public RoutesDefinition getRouteCollection() {
        return this.routeCollection;
    }

    public RouteTemplatesDefinition getRouteTemplateCollection() {
        return routeTemplateCollection;
    }

    public void setRouteTemplateCollection(RouteTemplatesDefinition routeTemplateCollection) {
        this.routeTemplateCollection = routeTemplateCollection;
    }

    public TemplatedRoutesDefinition getTemplatedRouteCollection() {
        return templatedRouteCollection;
    }

    public void setTemplatedRouteCollection(TemplatedRoutesDefinition templatedRouteCollection) {
        this.templatedRouteCollection = templatedRouteCollection;
    }

    protected void configureRest(RestDefinition rest) {
        CamelContextAware.trySetCamelContext(rest, getContext());
    }

    protected void configureRoute(RouteDefinition route) {
        CamelContextAware.trySetCamelContext(route, getContext());
    }

    protected void configureRouteTemplate(RouteTemplateDefinition routeTemplate) {
        CamelContextAware.trySetCamelContext(routeTemplate, getContext());
    }

    protected void configureTemplatedRoute(CamelContextAware templatedRoute) {
        CamelContextAware.trySetCamelContext(templatedRoute, getContext());
    }

    protected void configureRouteConfiguration(RouteConfigurationDefinition routesConfiguration) {
        CamelContextAware.trySetCamelContext(routesConfiguration, getContext());
    }
}
