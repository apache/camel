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
package org.apache.camel.dsl.xml.io;

import org.apache.camel.Message;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.ValidationException;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.Model;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.ResourceHelper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Transformers and validators in XML files are used by the routes.
 */
class XmlTransformerValidatorTest {

    private static final String TRANSFORMERS = """
            <transformers>
                <endpointTransformer uri="direct:upper" fromType="raw" toType="shout"/>
                <customTransformer className="%s" fromType="shout" toType="wrapped"/>
            </transformers>
            """.formatted(MyTransformer.class.getName());

    private static final String VALIDATORS = """
            <validators>
                <predicateValidator type="shout">
                    <simple>${body} contains '!'</simple>
                </predicateValidator>
            </validators>
            """;

    private static final String ROUTES = """
            <route>
                <inputType urn="raw"/>
                <from uri="direct:a"/>
                <to uri="direct:b"/>
            </route>
            <route>
                <inputType urn="shout" validate="true"/>
                <from uri="direct:b"/>
                <to uri="direct:c"/>
            </route>
            <route>
                <inputType urn="wrapped"/>
                <from uri="direct:c"/>
                <to uri="mock:result"/>
            </route>
            <route>
                <from uri="direct:upper"/>
                <setBody><simple>${body.toUpperCase()}!</simple></setBody>
            </route>
            """;

    @Test
    void insideCamel() throws Exception {
        assertUsed("<camel>" + TRANSFORMERS + VALIDATORS + ROUTES + "</camel>");
    }

    @Test
    void insideCamelWithNamespace() throws Exception {
        assertUsed("<camel xmlns=\"http://camel.apache.org/schema/xml-io\">" + TRANSFORMERS + VALIDATORS + ROUTES + "</camel>");
    }

    @Test
    void inFilesOfTheirOwn() throws Exception {
        assertUsed(TRANSFORMERS, VALIDATORS, "<routes>" + ROUTES + "</routes>");
    }

    @Test
    void onlyTheModelIsLoaded() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            // as the CLI does to write the routes in another format, without the classes of the application
            context.getGlobalOptions().put("DisableBeanOrProcessProcessors", "true");
            load(context, """
                    <camel>
                        <transformers>
                            <customTransformer className="org.example.NotOnTheClasspath" fromType="raw" toType="shout"/>
                        </transformers>
                        <validators>
                            <customValidator className="org.example.NotOnTheClasspath" type="shout"/>
                        </validators>
                    </camel>
                    """);
            Model model = context.getCamelContextExtension().getContextPlugin(Model.class);
            assertThat(model.getTransformers()).hasSize(1);
            assertThat(model.getValidators()).hasSize(1);
        }
    }

    private static void assertUsed(String... files) throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            load(context, files);
            MockEndpoint mock = context.getEndpoint("mock:result", MockEndpoint.class);
            mock.expectedBodiesReceived("[HELLO!]");

            context.start();
            try (ProducerTemplate template = context.createProducerTemplate()) {
                template.sendBody("direct:a", "hello");
                mock.assertIsSatisfied();

                assertThatThrownBy(() -> template.sendBody("direct:b", "no exclamation mark"))
                        .hasRootCauseInstanceOf(ValidationException.class);
            }
        }
    }

    private static void load(DefaultCamelContext context, String... files) throws Exception {
        for (int i = 0; i < files.length; i++) {
            PluginHelper.getRoutesLoader(context).loadRoutes(ResourceHelper.fromString("file" + i + ".xml", files[i]));
        }
    }

    public static class MyTransformer extends Transformer {
        @Override
        public void transform(Message message, DataType from, DataType to) {
            message.setBody("[" + message.getBody(String.class) + "]");
        }
    }
}
