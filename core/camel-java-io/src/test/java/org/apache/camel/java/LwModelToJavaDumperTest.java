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
package org.apache.camel.java;

import java.io.IOException;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.builder.RouteConfigurationBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.java.in.JavaParseResult;
import org.apache.camel.java.in.LwJavaParser;
import org.apache.camel.java.out.JavaDslModelWriter;
import org.apache.camel.model.InterceptSendToEndpointDefinition;
import org.apache.camel.model.Model;
import org.apache.camel.model.RouteConfigurationDefinition;
import org.apache.camel.model.RouteDefinition;
import org.apache.camel.model.RouteTemplateDefinition;
import org.apache.camel.model.ThrowExceptionDefinition;
import org.apache.camel.model.rest.RestBindingMode;
import org.apache.camel.model.rest.RestConfigurationDefinition;
import org.apache.camel.model.rest.RestDefinition;
import org.apache.camel.xml.LwModelToXMLDumper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class LwModelToJavaDumperTest {

    @Test
    public void testDumpRouteTemplateRestAndRouteConfiguration() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    routeTemplate("tpl").templateParameter("name").from("direct:{{name}}").to("mock:result");

                    rest("/api").get("/hello").to("direct:hello");
                }
            });
            context.addRoutes(new RouteConfigurationBuilder() {
                @Override
                public void configuration() {
                    routeConfiguration("cfg").onException(IllegalArgumentException.class).handled(true);
                }
            });
            Model model = context.getCamelContextExtension().getContextPlugin(Model.class);
            LwModelToJavaDumper dumper = new LwModelToJavaDumper();

            RouteTemplateDefinition template = model.getRouteTemplateDefinition("tpl");
            assertThat(dumper.dumpModelAsJava(context, template)).startsWith("routeTemplate(\"tpl\")");

            RestDefinition rest = model.getRestDefinitions().get(0);
            assertThat(dumper.dumpModelAsJava(context, rest)).startsWith("rest(\"/api\")");

            RouteConfigurationDefinition config = model.getRouteConfigurationDefinitions().get(0);
            // onException() does not return the route configuration, so it is a statement of its own
            assertThat(dumper.dumpModelAsJava(context, config)).isEqualTo("""
                    var configuration1 = routeConfiguration("cfg");
                    configuration1.onException(IllegalArgumentException.class)
                        .handled((Predicate) constant("true"));""");
        }
    }

    @Test
    public void testDumpRouteConfigurationWithTransactedAndSaga() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            // the precondition is evaluated when the route configuration is added
            context.getPropertiesComponent().addInitialProperty("orders.enabled", "true");
            context.addRoutes(new RouteConfigurationBuilder() {
                @Override
                public void configuration() {
                    RouteConfigurationDefinition config = routeConfiguration("both");
                    config.precondition("{{orders.enabled}}");
                    config.transacted("myPolicy");
                    config.saga().compensation("direct:cancel");
                }
            });
            Model model = context.getCamelContextExtension().getContextPlugin(Model.class);
            RouteConfigurationDefinition config = model.getRouteConfigurationDefinitions().get(0);

            // transacted() and saga() do not return the route configuration, so each is a statement of its own
            String java = new LwModelToJavaDumper().dumpModelAsJava(context, config);
            assertThat(java).isEqualTo("""
                    var configuration1 = routeConfiguration("both");
                    configuration1.transacted()
                        .ref("myPolicy");
                    configuration1.saga()
                        .compensation("direct:cancel");
                    configuration1.precondition("{{orders.enabled}}");""");

            // and the dump reads back as the same route configuration
            JavaParseResult parsed = new LwJavaParser().parse(java);
            assertThat(parsed.unresolved()).isEmpty();
            RouteConfigurationDefinition back = parsed.routeConfigurations().getRouteConfigurations().get(0);
            assertThat(back.getId()).isEqualTo("both");
            assertThat(back.getTransacted().getRef()).isEqualTo("myPolicy");
            assertThat(back.getSaga().getCompensation()).isEqualTo("direct:cancel");
            assertThat(back.getPrecondition()).isEqualTo("{{orders.enabled}}");
        }
    }

    @Test
    public void testDumpRouteConfigurationWithCrossCuttingDefinitions() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteConfigurationBuilder() {
                @Override
                public void configuration() {
                    RouteConfigurationDefinition config = routeConfiguration("crossCutting");
                    config.errorHandler(deadLetterChannel("log:dead"));
                    config.precondition("true");
                    config.onException(IOException.class, IllegalStateException.class).handled(true).to("log:io");
                    config.onException(Exception.class).to("log:other");
                    config.onCompletion().to("log:done");
                    config.interceptSendToEndpoint("mock:*").skipSendToOriginalEndpoint().afterUri("log:after")
                            .when(simple("${header.foo} == 'bar'")).to("log:send");
                    config.interceptFrom("direct:*").to("log:from");
                    config.intercept().when(simple("${body} != null")).to("log:step");
                    config.transacted("myPolicy");
                }
            });
            RouteConfigurationDefinition config
                    = context.getCamelContextExtension().getContextPlugin(Model.class).getRouteConfigurationDefinitions()
                            .get(0);

            // each definition is a statement of its own, and the dump reads back with all of their options
            String java = new LwModelToJavaDumper().dumpModelAsJava(context, config);
            JavaParseResult parsed = new LwJavaParser().parse(java);
            assertThat(parsed.unresolved()).as(java).isEmpty();
            RouteConfigurationDefinition back = parsed.routeConfigurations().getRouteConfigurations().get(0);
            assertThat(back.getPrecondition()).as(java).isEqualTo("true");
            assertThat(back.getErrorHandler()).as(java).isNotNull();
            assertThat(back.getOnExceptions()).as(java).hasSize(2);
            assertThat(back.getOnExceptions().get(0).getExceptions())
                    .containsExactly("java.io.IOException", "java.lang.IllegalStateException");
            assertThat(back.getOnExceptions().get(0).getHandled()).as(java).isNotNull();
            assertThat(back.getOnExceptions().get(1).getExceptions()).containsExactly("java.lang.Exception");
            assertThat(back.getOnCompletions()).as(java).hasSize(1);
            InterceptSendToEndpointDefinition send = back.getInterceptSendTos().get(0);
            assertThat(send.getUri()).isEqualTo("mock:*");
            assertThat(send.getSkipSendToOriginalEndpoint()).as(java).isEqualTo("true");
            assertThat(send.getAfterUri()).as(java).isEqualTo("log:after");
            assertThat(send.getOnWhen()).as(java).isNotNull();
            assertThat(back.getInterceptFroms().get(0).getUri()).isEqualTo("direct:*");
            assertThat(back.getIntercepts().get(0).getOnWhen()).as(java).isNotNull();
            assertThat(back.getTransacted().getRef()).isEqualTo("myPolicy");
        }
    }

    @Test
    public void testDumpPreconditionOfRouteIsStringAndOfChoiceIsBoolean() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").precondition("true")
                            .choice().precondition()
                                .when(header("a")).to("mock:a")
                            .end();
                }
            });
            RouteDefinition route = context.getCamelContextExtension().getContextPlugin(Model.class).getRouteDefinitions()
                    .get(0);

            // precondition(String) of the route: precondition(true) would not compile
            String java = new LwModelToJavaDumper().dumpModelAsJava(context, route);
            assertThat(java).isEqualTo("""
                    from("direct:start")
                        .precondition("true")
                        .choice()
                            .precondition(true)
                            .when(header("a"))
                                .to("mock:a")
                        .end();""");
            assertThat(new LwJavaParser().parse(java).unresolved()).isEmpty();
        }
    }

    @Test
    public void testDumpRestKeepsSkipBindingOnErrorCodeFalse() throws Exception {
        // skipBindingOnErrorCode defaults to true, so false set explicitly must be kept
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    rest("/api").skipBindingOnErrorCode(false)
                            .get("/hello").skipBindingOnErrorCode(false).to("direct:hello");
                }
            });
            Model model = context.getCamelContextExtension().getContextPlugin(Model.class);
            RestDefinition rest = model.getRestDefinitions().get(0);

            String java = new LwModelToJavaDumper().dumpModelAsJava(context, rest);
            assertThat(java.split("\\.skipBindingOnErrorCode\\(false\\)", -1)).as(java).hasSize(3);

            String xml = new LwModelToXMLDumper().dumpModelAsXml(context, rest);
            assertThat(xml.split("skipBindingOnErrorCode=\"false\"", -1)).as(xml).hasSize(3);

            RestConfigurationDefinition config = new RestConfigurationDefinition().skipBindingOnErrorCode(false);
            assertThat(new JavaDslModelWriter().writeRestConfiguration(config)).contains(".skipBindingOnErrorCode(false)");
        }
    }

    @Test
    public void testDumpRestVerbApiDocsTrueUnderRestApiDocsFalse() throws Exception {
        // a verb whose apiDocs is not set takes the value of its rest, so apiDocs(true) set on the verb must be kept
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    rest("/api").apiDocs(false)
                            .get("/documented").apiDocs(true).to("direct:documented");
                }
            });
            Model model = context.getCamelContextExtension().getContextPlugin(Model.class);
            RestDefinition rest = model.getRestDefinitions().get(0);

            String java = new LwModelToJavaDumper().dumpModelAsJava(context, rest);
            // once for the rest and once for the verb
            assertThat(java.split("\\.apiDocs\\(", -1)).as(java).hasSize(3);
        }
    }

    @Test
    public void testDumpMultiLineExpression() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").routeId("myRoute").setBody(simple("Hello\n  ${body}")).to("mock:result");
                }
            });
            String java = new LwModelToJavaDumper().dumpModelAsJava(context, context.getRouteDefinition("myRoute"));
            assertThat(java).contains("\"Hello\\n  ${body}\"");
        }
    }

    /**
     * A route built in Java keeps expression clauses, classes and arrays the XML DSL does not have: they are written as
     * Java DSL, without changing the model (CAMEL-25157).
     */
    @Test
    public void testDumpRouteBuiltInJava() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").routeId("javaBuilt")
                            .setProperty("p").constant("v")
                            .throwException(IllegalArgumentException.class, "Forced")
                            .loadBalance().failover(IOException.class).to("mock:x").end()
                            .removeHeaders("*", "Keep*")
                            .to("mock:result");
                }
            });
            String java = new LwModelToJavaDumper().dumpModelAsJava(context, context.getRouteDefinition("javaBuilt"));
            assertThat(java).contains(
                    ".setProperty(\"p\", constant(\"v\"))",
                    ".throwException(IllegalArgumentException.class, \"Forced\")",
                    ".failover(java.io.IOException.class)",
                    ".removeHeaders(\"*\", \"Keep*\")");
            // the model was not changed
            assertThat(((ThrowExceptionDefinition) context.getRouteDefinition("javaBuilt").getOutputs().get(1))
                    .getExceptionType()).isNull();
        }
    }

    /**
     * The exclude patterns given in Java are written as arguments again, not as the single excludePattern that holds
     * them for XML and YAML.
     */
    @Test
    public void testDumpSeveralExcludePatterns() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").routeId("excludes")
                            .removeHeaders("*", "header1", "Camel*", "{{keep}}")
                            .removeProperties("p*", "p1", "p3")
                            .to("mock:result");
                }
            });
            String java = new LwModelToJavaDumper().dumpModelAsJava(context, context.getRouteDefinition("excludes"));
            assertThat(java).contains(
                    ".removeHeaders(\"*\", \"header1\", \"Camel*\", \"{{keep}}\")",
                    ".removeProperties(\"p*\", \"p1\", \"p3\")");
        }
    }

    /**
     * An option set to its documented default value is written: when it is not set, the option takes the value of a
     * parent level (the rest configuration for a verb, the error handler for the redelivery of an onException).
     */
    @Test
    public void testDumpOptionsSetToTheirDefaultValue() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    rest("/api").get("/raw").bindingMode(RestBindingMode.off).to("direct:raw");

                    from("direct:start").routeId("redelivery")
                            .onException(IllegalStateException.class).maximumRedeliveries(1).redeliveryDelay(1000).end()
                            .to("mock:result");
                }
            });
            Model model = context.getCamelContextExtension().getContextPlugin(Model.class);
            LwModelToJavaDumper dumper = new LwModelToJavaDumper();

            assertThat(dumper.dumpModelAsJava(context, model.getRestDefinitions().get(0))).contains(".bindingMode(\"off\")");
            assertThat(dumper.dumpModelAsJava(context, context.getRouteDefinition("redelivery")))
                    .contains(".redeliveryDelay(\"1000\")");
        }
    }
}
