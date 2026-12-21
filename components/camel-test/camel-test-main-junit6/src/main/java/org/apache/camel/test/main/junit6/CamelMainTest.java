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
package org.apache.camel.test.main.junit6;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.apache.camel.CamelConfiguration;
import org.apache.camel.CamelContext;
import org.apache.camel.spi.PropertiesComponent;
import org.apache.camel.support.EndpointHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Starts a Camel Main application for a test class or an individual test method. On a method this annotation includes
 * {@link Test} and creates an isolated context even with {@code PER_CLASS}. Do not combine it with
 * {@code @ParameterizedTest} or {@code @RepeatedTest}. Method configuration is applied after class configuration. The
 * test method can receive its {@link CamelContext} directly as a parameter, and use {@code @BeanInject},
 * {@code @PropertyInject} or {@code @BeanConfigInject} on other parameters. For concurrent {@code PER_CLASS} tests, use
 * method parameters instead of injecting fields or setters on the shared instance.
 * <p/>
 * For JMX, route dumps, coverage and shutdown timeout, each non-default method value overrides the corresponding outer
 * class setting. An explicit default has the same effect as omitting that attribute.
 * <p/>
 * In the next example, the annotation {@code CamelMainTest} on the test class {@code SomeTest} indicates that the main
 * class of the Camel Main application to simulate is {@code SomeMainClass} and has one additional configuration class
 * to consider which is {@code SomeConfiguration}.
 *
 * <pre>
 * <code>
 *
 * &#64;CamelMainTest(mainClass = SomeMainClass.class, configurationClasses = SomeConfiguration.class)
 * class SomeTest {
 *     // The rest of the test class
 * }
 * </code>
 * </pre>
 *
 * @see AdviceRouteMapping
 */
@Target({ ElementType.TYPE, ElementType.METHOD, ElementType.ANNOTATION_TYPE })
@Test
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@ExtendWith(CamelMainExtension.class)
public @interface CamelMainTest {

    /**
     * Shorthand for {@link #routeLocations()}. Both arrays are appended to the application's route locations.
     */
    String[] value() default {};

    /**
     * Additional route resources. A method without explicit locations discovers class-named {@code .camel.yaml} and
     * {@code .camel.xml} resources in the test package.
     */
    String[] routeLocations() default {};

    /**
     * Replace matching endpoints with mocks before creating the original component. Unlike {@link #mockEndpoints()},
     * this skips delivery to the original endpoint. Mock replacements take precedence over stub replacements.
     */
    String[] replaceEndpointsWithMock() default {};

    /**
     * Replace matching endpoints with stubs before creating the original component.
     */
    String[] replaceEndpointsWithStub() default {};

    /**
     * Allows to specify the main class of the application to test if needed to simulate the same behavior as with
     * {@link org.apache.camel.main.Main#Main(Class)}.
     * <p/>
     * <b>Note:</b> This attribute can be set from a {@code @Nested} test classes. The value of this attribute set on
     * the innermost class is used.
     *
     * @return the main class of the application to test if any. {@code void.class} by default indicating that there is
     *         no specific main class.
     */
    Class<?> mainClass() default void.class;

    /**
     * Gives the list of properties to override with the Camel {@link PropertiesComponent}.
     * <p/>
     * In the next example, the annotation {@code CamelMainTest} on the test class {@code SomeTest} indicates the
     * existing value of the property {@code host} is replaced with {@code localhost} and the existing value of the
     * property {@code port} is replaced with {@code 8080}.
     *
     * <pre>
     * <code>
     *
     * &#64;CamelMainTest(properties = { "host=localhost", "port=8080" })
     * class SomeTest {
     *     // The rest of the test class
     * }
     * </code>
     * </pre>
     * <p/>
     * <b>Note:</b> This attribute can be set from a {@code @Nested} test classes. The values of this attribute are
     * added to the values of the outer classes, knowing that the values are ordered from outermost to innermost.
     *
     * @return an array of {@code String} in the following format
     *         {@code "property-key-1=property-value-1", "property-key-2=property-value-2", ...}
     */
    String[] properties() default {};

    /**
     * Gives the identifier of routes to advice by replacing their from endpoint with the corresponding URI.
     * <p/>
     * In the next example, the annotation {@code CamelMainTest} on the test class {@code SomeTest} indicates the value
     * of the route whose identifier {@code main-route} is advised to replace its current from endpoint with a
     * {@code direct:main} endpoint.
     *
     * <pre>
     * <code>
     *
     * &#64;CamelMainTest(replaceRouteFromWith = { "main-route=direct:main" })
     * class SomeTest {
     *     // The rest of the test class
     * }
     * </code>
     * </pre>
     * <p/>
     * <b>Note:</b> This attribute can be set from a {@code @Nested} test classes. The values of this attribute are
     * added to the values of the outer classes, knowing that the values are ordered from outermost to innermost.
     *
     * @return an array of {@code String} in the following format
     *         {@code "route-id-1=new-uri-1", "route-id-2=new-uri-2", ...}
     */
    String[] replaceRouteFromWith() default {};

    /**
     * Gives the file name of the property placeholder to use for the test. This method assumes that the file is located
     * either in the package of the test class or directly in the default package. In other words, if the test class is
     * {@code com.company.SomeTest} and this method has been overridden to return {@code some-app.properties}, then it
     * assumes that the actual possible locations of the property placeholder are
     * {@code classpath:com/company/some-app.properties;optional=true,classpath:some-app.properties;optional=true} which
     * means that for each property to find, it tries to get it first from the properties file of the same package if it
     * exists and if it cannot be found, it tries to get it from the properties file with the same name but in the
     * default package if it exists.
     * <p>
     * <b>Note:</b> Since the properties files are declared as optional, no exception is raised if they are both absent.
     * <b>Note:</b> If {@link #propertyPlaceholderLocations()} is set, the value of this attribute is ignored.
     * <p/>
     * <b>Note:</b> This attribute can be set from a {@code @Nested} test classes. The value of this attribute set on
     * the innermost class is used.
     *
     * @return the file name of the property placeholder located in the same package as the test class or directly in
     *         the default package. Not set by default.
     */
    String propertyPlaceholderFileName() default "";

    /**
     * On a method, files are searched before the class or application files. When neither this option nor
     * {@link #propertyPlaceholderFileName()} is specified, the method looks for {@code TestClass.properties} in the
     * test class's package.
     * <p/>
     * Gives the property placeholder locations to use for the test. In case a property is defined at several property
     * placeholder locations, the value of this property in the first property placeholder location according to the
     * order in the list is used. In other words, the value of the properties defined in the first location of the
     * property placeholder in the list takes precedence over the value of the properties of the following location of
     * the property placeholder and so on.
     * <p>
     * <b>Note:</b> If this attribute is set, the value of {@link #propertyPlaceholderFileName()} is ignored.
     * <p/>
     * <b>Note:</b> This attribute can be set from a {@code @Nested} test classes. The value of this attribute set on
     * the innermost class is used.
     *
     * @return the property placeholder locations to use for the test.
     */
    String[] propertyPlaceholderLocations() default {};

    /**
     * Gives the additional camel configuration classes to add to the global configuration.
     * <p/>
     * <b>Note:</b> This attribute can be set from a {@code @Nested} test classes. The values of this attribute are
     * added to the values of the outer classes, knowing that the values are ordered from outermost to innermost.
     *
     * @return an array of camel configuration classes.
     */
    Class<? extends CamelConfiguration>[] configurationClasses() default {};

    /**
     * Gives the mappings between the routes to advice and the corresponding route builders to call to advice the
     * routes.
     * <p/>
     * <b>Note:</b> This attribute can be set from a {@code @Nested} test classes. The values of this attribute are
     * added to the values of the outer classes, knowing that the values are ordered from outermost to innermost.
     *
     * @return an array of mapping between route and route builder
     */
    AdviceRouteMapping[] advices() default {};

    /**
     * Enable auto mocking endpoints based on the pattern.
     * <p/>
     * Return <tt>*</tt> to mock all endpoints.
     * <p/>
     * <b>Note:</b> This attribute can be set from a {@code @Nested} test classes. The value of this attribute set on
     * the innermost class is used.
     *
     * @see EndpointHelper#matchEndpoint(CamelContext, String, String)
     */
    String mockEndpoints() default "";

    /**
     * Enable auto mocking endpoints based on the pattern, and <b>skip</b> sending to original endpoint.
     * <p/>
     * Return <tt>*</tt> to mock all endpoints.
     * <p/>
     * <b>Note:</b> This attribute can be set from a {@code @Nested} test classes. The value of this attribute set on
     * the innermost class is used.
     *
     * @see EndpointHelper#matchEndpoint(CamelContext, String, String)
     */
    String mockEndpointsAndSkip() default "";

    /**
     * Whether to dump route coverage stats at the end of the test.
     * <p/>
     * This allows tooling or manual inspection of the stats, so you can generate a route trace diagram of which EIPs
     * have been in use and which have not. Similar concepts as a code coverage report.
     * <p/>
     * You can also turn on route coverage globally via setting JVM system property
     * <tt>CamelTestRouteCoverage=true</tt>.
     * <p/>
     * A non-default method value overrides the outer class setting. Values on nested classes are ignored.
     *
     * @return <tt>true</tt> to write route coverage status in a xml file in the <tt>target/camel-route-coverage</tt>
     *         directory after the test has finished.
     */
    boolean dumpRouteCoverage() default false;

    /**
     * Whether to dump the routes loaded into Camel for each test (dumped into files in target/camel-route-dump).
     * <p/>
     * The routes can either be dumped into XML or YAML format. Set this value to either <tt>xml</tt> or <tt>yaml</tt>.
     * <p/>
     * This allows tooling or manual inspection of the routes.
     * <p/>
     * You can also turn on route dump globally via setting JVM system property <tt>CamelTestRouteDump=xml</tt>.
     */
    String dumpRoute() default "";

    /**
     * Whether to dump visual route diagrams (dumped into files in target/camel-route-diagram).
     * <p/>
     * This allows to generate diagrams of your Camel routes as part of documentation.
     * <p/>
     * This requires having camel-diagram JAR on the classpath.
     */
    String dumpRouteDiagramFolder() default "";

    /**
     * Whether to also dump the route topology diagram showing how routes connect to each other.
     */
    boolean dumpRouteDiagramTopology() default true;

    /**
     * Whether to include external systems (kafka, http, etc.) in the topology diagram.
     */
    boolean dumpRouteDiagramTopologyExternal() default true;

    /**
     * Whether the dumped route diagrams draw the error handling: the onException clauses of each route in a frame below
     * its steps, and in the topology diagram the routes reached only on error in a frame below the other routes.
     * Otherwise a route diagram draws only the steps of the route.
     */
    boolean dumpRouteDiagramErrors() default false;

    /**
     * Whether JMX should be used during testing.
     *
     * @return <tt>false</tt> by default.
     */
    boolean useJmx() default false;

    /**
     * Returns the timeout to use when shutting down (unit in seconds).
     * <p/>
     * Will default use 10 seconds.
     * <p/>
     * A non-default method value overrides the outer class setting. Values on nested classes are ignored.
     *
     * @return the timeout to use
     */
    int shutdownTimeout() default 10;
}
