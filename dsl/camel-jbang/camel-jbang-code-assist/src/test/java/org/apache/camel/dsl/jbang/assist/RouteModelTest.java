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
package org.apache.camel.dsl.jbang.assist;

import java.util.Map;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.dsl.jbang.assist.RouteModel.Bean;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class RouteModelTest {

    private static CamelCatalog catalog;

    @BeforeAll
    static void loadCatalog() {
        catalog = new DefaultCamelCatalog();
    }

    @Test
    void theBeansOfACamelRootWithTheirTypes() {
        String xml = """
                <camel>
                    <bean name="orderService" type="com.example.OrderService"/>
                    <route>
                        <from uri="timer:tick"/>
                        <to uri="bean:orderService"/>
                    </route>
                    <bean name="audit" type="#class:com.example.Audit">
                        <properties>
                            <property key="level" value="INFO"/>
                        </properties>
                    </bean>
                </camel>
                """;
        RouteModel model = RouteModel.read("camel.xml", xml, catalog, Map.of());
        assertThat(model.unread()).isEmpty();
        assertThat(model.routes()).hasSize(1);
        // in source order, the type as the file writes it
        assertThat(model.beans()).containsExactly(
                new Bean("orderService", "com.example.OrderService"),
                new Bean("audit", "#class:com.example.Audit"));
    }

    @Test
    void theBeansOfABeansRoot() {
        String xml = """
                <beans xmlns="http://camel.apache.org/schema/xml-io">
                    <bean name="greeter" scriptLanguage="groovy">
                        <script>new com.example.Greeter()</script>
                    </bean>
                    <bean name="counter" type="com.example.Counter"/>
                    <route>
                        <from uri="direct:start"/>
                        <bean ref="counter"/>
                    </route>
                </beans>
                """;
        RouteModel model = RouteModel.read("beans.xml", xml, catalog, Map.of());
        assertThat(model.unread()).isEmpty();
        // a bean made by a script may have no type, and says so; the bean step of the route is not a declared bean
        assertThat(model.beans()).containsExactly(
                new Bean("greeter", null, "script"),
                new Bean("counter", "com.example.Counter"));
    }

    @Test
    void noBeansForARoutesRootOrAJavaSource() {
        String xml = """
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                    <route>
                        <from uri="direct:start"/>
                        <bean beanType="com.example.Counter"/>
                    </route>
                </routes>
                """;
        RouteModel model = RouteModel.read("routes.xml", xml, catalog, Map.of());
        assertThat(model.routes()).hasSize(1);
        assertThat(model.beans()).isEmpty();

        String java = """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.builder.RouteBuilder;

                public class MyRoute extends RouteBuilder {
                    @BindToRegistry("counter")
                    public Object counter() {
                        return new Object();
                    }

                    @Override
                    public void configure() throws Exception {
                        from("direct:start").to("bean:counter");
                    }
                }
                """;
        RouteModel javaModel = RouteModel.read("MyRoute.java", java, catalog, Map.of());
        assertThat(javaModel.routes()).hasSize(1);
        assertThat(javaModel.beans()).isEmpty();
    }

    @Test
    void whatTheRouteBuilderGivesAllItsRoutes() {
        String java = """
                import org.apache.camel.builder.RouteBuilder;

                public class R extends RouteBuilder {
                    @Override
                    public void configure() {
                        onException(Exception.class).handled(true);
                        interceptSendToEndpoint("http:*").to("log:sent");
                        onCompletion().to("log:done");
                        errorHandler(deadLetterChannel("log:dead"));
                        from("file:in").to("http:api");
                    }
                }
                """;
        RouteModel model = RouteModel.read("R.java", java, catalog, Map.of());
        assertThat(model.builderWide()).containsExactly("onException", "onCompletion", "interceptSendToEndpoint");
        // the error handler of the builder is on each route
        assertThat(model.routes()).singleElement().matches(r -> r.isErrorHandlerFactorySet());
        assertThat(RouteModel.read("R.java", java.replaceAll("(?m)^ +(onException|intercept|onCompletion|errorHandler).*$",
                ""), catalog, Map.of()).builderWide()).isEmpty();
    }

    @Test
    void theStatementsOfTheRouteBuilderThatAreNotRoutes() {
        String java = """
                import org.apache.camel.builder.RouteBuilder;

                public class R extends RouteBuilder {
                    @Override
                    public void configure() {
                        ErrorConfig.apply(this);
                        getContext().addComponent("acme", null);
                        configureErrors();
                        from("file:in").to("http:api");
                    }
                }
                """;
        RouteModel model = RouteModel.read("R.java", java, catalog, Map.of());
        assertThat(model.notRoutes()).extracting(RouteModel.Unread::line).containsExactly(6, 7, 8);
        // not a part of a route, so no route is partial because of them
        assertThat(model.unread()).isEmpty();
        assertThat(model.routes()).hasSize(1);
        // the ones the parser does not resolve either, with its reason, which camel validate reports as before
        assertThat(model.unresolvedNotRoutes()).extracting(RouteModel.Unread::line, RouteModel.Unread::reason)
                .containsExactly(tuple(8, "not a DSL method (a helper method, or the endpoint DSL)"));
    }
}
