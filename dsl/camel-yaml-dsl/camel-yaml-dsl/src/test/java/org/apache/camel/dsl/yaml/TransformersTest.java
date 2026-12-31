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
package org.apache.camel.dsl.yaml;

import java.util.List;

import org.apache.camel.Message;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.dsl.yaml.support.YamlTestSupport;
import org.apache.camel.model.Model;
import org.apache.camel.model.transformer.CustomTransformerDefinition;
import org.apache.camel.model.transformer.DataFormatTransformerDefinition;
import org.apache.camel.model.transformer.EndpointTransformerDefinition;
import org.apache.camel.model.transformer.LoadTransformerDefinition;
import org.apache.camel.model.transformer.TransformerDefinition;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.support.PluginHelper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransformersTest extends YamlTestSupport {

    @Test
    void transformersWithLoadTransformer() throws Exception {
        loadRoutes("""
                - transformers:
                    loadTransformer:
                      defaults: true
                """);

        List<TransformerDefinition> transformers
                = context.getCamelContextExtension().getContextPlugin(Model.class).getTransformers();
        assertThat(transformers.size()).isEqualTo(1);

        assertThat(transformers.get(0)).isInstanceOf(LoadTransformerDefinition.class);
        LoadTransformerDefinition lt = (LoadTransformerDefinition) transformers.get(0);
        assertThat(lt.getDefaults()).isEqualTo("true");
    }

    @Test
    void transformersWithEndpointTransformer() throws Exception {
        context.getRegistry().bind("myXmlEndpoint", context.getEndpoint("direct:myXml"));
        loadRoutes("""
                - transformers:
                    endpointTransformer:
                      ref: myXmlEndpoint
                      fromType: xml:XmlXOrder
                      toType: "java:org.example.XOrder"
                """);

        List<TransformerDefinition> transformers
                = context.getCamelContextExtension().getContextPlugin(Model.class).getTransformers();
        assertThat(transformers.size()).isEqualTo(1);

        assertThat(transformers.get(0)).isInstanceOf(EndpointTransformerDefinition.class);
        EndpointTransformerDefinition et = (EndpointTransformerDefinition) transformers.get(0);
        assertThat(et.getRef()).isEqualTo("myXmlEndpoint");
        assertThat(et.getFromType()).isEqualTo("xml:XmlXOrder");
        assertThat(et.getToType()).isEqualTo("java:org.example.XOrder");
    }

    @Test
    void transformersWithCustomTransformer() throws Exception {
        loadRoutes("""
                - transformers:
                    customTransformer:
                      className: "%s"
                      fromType: other:OtherXOrder
                      toType: "java:org.example.XOrder"
                """.formatted(MyTransformer.class.getName()));

        List<TransformerDefinition> transformers
                = context.getCamelContextExtension().getContextPlugin(Model.class).getTransformers();
        assertThat(transformers.size()).isEqualTo(1);

        assertThat(transformers.get(0)).isInstanceOf(CustomTransformerDefinition.class);
        CustomTransformerDefinition ct = (CustomTransformerDefinition) transformers.get(0);
        assertThat(ct.getClassName()).isEqualTo(MyTransformer.class.getName());
        assertThat(ct.getFromType()).isEqualTo("other:OtherXOrder");
        assertThat(ct.getToType()).isEqualTo("java:org.example.XOrder");
    }

    @Test
    void transformersWithDataFormatTransformer() throws Exception {
        loadRoutes("""
                - transformers:
                    dataFormatTransformer:
                      fromType: xml:XmlXOrder
                      toType: "java:org.example.XOrder"
                      json:
                        library: Jackson
                """);

        List<TransformerDefinition> transformers
                = context.getCamelContextExtension().getContextPlugin(Model.class).getTransformers();
        assertThat(transformers.size()).isEqualTo(1);

        assertThat(transformers.get(0)).isInstanceOf(DataFormatTransformerDefinition.class);
        DataFormatTransformerDefinition dt = (DataFormatTransformerDefinition) transformers.get(0);
        assertThat(dt.getFromType()).isEqualTo("xml:XmlXOrder");
        assertThat(dt.getToType()).isEqualTo("java:org.example.XOrder");
        assertThat(dt.getDataFormatType()).isNotNull();
    }

    @Test
    void multipleTransformers() throws Exception {
        context.getRegistry().bind("myXmlEndpoint", context.getEndpoint("direct:myXml"));
        loadRoutes("""
                - transformers:
                    loadTransformer:
                      defaults: true
                    endpointTransformer:
                      ref: myXmlEndpoint
                      fromType: xml:XmlXOrder
                      toType: "java:org.example.XOrder"
                    customTransformer:
                      className: "%s"
                      fromType: other:OtherXOrder
                      toType: "java:org.example.XOrder"
                """.formatted(MyTransformer.class.getName()));

        List<TransformerDefinition> transformers
                = context.getCamelContextExtension().getContextPlugin(Model.class).getTransformers();
        assertThat(transformers.size()).isEqualTo(3);
        assertThat(transformers.get(0)).isInstanceOf(LoadTransformerDefinition.class);
        assertThat(transformers.get(1)).isInstanceOf(EndpointTransformerDefinition.class);
        assertThat(transformers.get(2)).isInstanceOf(CustomTransformerDefinition.class);
    }

    @Test
    void routesUseTheTransformers() throws Exception {
        loadRoutes("""
                - transformers:
                    endpointTransformer:
                      uri: direct:upper
                      fromType: raw
                      toType: shout
                    customTransformer:
                      className: "%s"
                      fromType: shout
                      toType: wrapped
                - route:
                    inputType:
                      urn: raw
                    from:
                      uri: direct:a
                      steps:
                        - to:
                            uri: direct:b
                - route:
                    inputType:
                      urn: shout
                    from:
                      uri: direct:b
                      steps:
                        - to:
                            uri: direct:c
                - route:
                    inputType:
                      urn: wrapped
                    from:
                      uri: direct:c
                      steps:
                        - to:
                            uri: mock:result
                - route:
                    from:
                      uri: direct:upper
                      steps:
                        - setBody:
                            expression:
                              simple:
                                expression: "${body.toUpperCase()}!"
                """.formatted(MyTransformer.class.getName()));

        MockEndpoint mock = context.getEndpoint("mock:result", MockEndpoint.class);
        mock.expectedBodiesReceived("[HELLO!]");

        context.start();
        try (ProducerTemplate template = context.createProducerTemplate()) {
            template.sendBody("direct:a", "hello");
        }
        mock.assertIsSatisfied();
    }

    @Test
    void onlyTheModelIsLoaded() throws Exception {
        // as the CLI does to write the routes in another format, without the classes of the application
        context.getGlobalOptions().put("DisableBeanOrProcessProcessors", "true");

        loadRoutes("""
                - transformers:
                    customTransformer:
                      className: org.example.NotOnTheClasspath
                      fromType: raw
                      toType: shout
                """);

        assertThat(context.getCamelContextExtension().getContextPlugin(Model.class).getTransformers()).hasSize(1);
    }

    @Test
    void missingClass() {
        String yaml = """
                - transformers:
                    customTransformer:
                      className: org.example.NotOnTheClasspath
                      fromType: raw
                      toType: shout
                """;
        assertThatThrownBy(() -> loadRoutes(yaml)).hasMessageContaining("org.example.NotOnTheClasspath");
    }

    @Test
    void missingClassWithLazyBeans() throws Exception {
        // as the CLI does to export an application
        PluginHelper.getBeanPostProcessor(context).setLazyBeanStrategy(ann -> true);

        loadRoutes("""
                - transformers:
                    customTransformer:
                      className: org.example.NotOnTheClasspath
                      fromType: raw
                      toType: shout
                """);

        assertThat(context.getCamelContextExtension().getContextPlugin(Model.class).getTransformers()).hasSize(1);
    }

    public static class MyTransformer extends Transformer {
        @Override
        public void transform(Message message, DataType from, DataType to) {
            message.setBody("[" + message.getBody(String.class) + "]");
        }
    }
}
