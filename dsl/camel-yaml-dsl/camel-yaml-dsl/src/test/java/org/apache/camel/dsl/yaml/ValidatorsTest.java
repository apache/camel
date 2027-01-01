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
import org.apache.camel.ValidationException;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.dsl.yaml.support.YamlTestSupport;
import org.apache.camel.model.Model;
import org.apache.camel.model.validator.CustomValidatorDefinition;
import org.apache.camel.model.validator.EndpointValidatorDefinition;
import org.apache.camel.model.validator.PredicateValidatorDefinition;
import org.apache.camel.model.validator.ValidatorDefinition;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Validator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValidatorsTest extends YamlTestSupport {

    @Test
    void validatorsWithEndpointValidator() throws Exception {
        loadRoutes("""
                - validators:
                    endpointValidator:
                      type: xml:XmlXOrderResponse
                      uri: "direct:myXml"
                """);

        List<ValidatorDefinition> validators
                = context.getCamelContextExtension().getContextPlugin(Model.class).getValidators();
        assertThat(validators.size()).isEqualTo(1);

        assertThat(validators.get(0)).isInstanceOf(EndpointValidatorDefinition.class);
        EndpointValidatorDefinition ev = (EndpointValidatorDefinition) validators.get(0);
        assertThat(ev.getType()).isEqualTo("xml:XmlXOrderResponse");
        assertThat(ev.getUri()).isEqualTo("direct:myXml");
    }

    @Test
    void validatorsWithCustomValidator() throws Exception {
        loadRoutes("""
                - validators:
                    customValidator:
                      type: other:OtherXOrder
                      className: "%s"
                """.formatted(MyValidator.class.getName()));

        List<ValidatorDefinition> validators
                = context.getCamelContextExtension().getContextPlugin(Model.class).getValidators();
        assertThat(validators.size()).isEqualTo(1);

        assertThat(validators.get(0)).isInstanceOf(CustomValidatorDefinition.class);
        CustomValidatorDefinition cv = (CustomValidatorDefinition) validators.get(0);
        assertThat(cv.getType()).isEqualTo("other:OtherXOrder");
        assertThat(cv.getClassName()).isEqualTo(MyValidator.class.getName());
    }

    @Test
    void validatorsWithPredicateValidator() throws Exception {
        loadRoutes("""
                - validators:
                    predicateValidator:
                      type: xml:XmlXOrderResponse
                      expression:
                        simple: "${body} != null"
                """);

        List<ValidatorDefinition> validators
                = context.getCamelContextExtension().getContextPlugin(Model.class).getValidators();
        assertThat(validators.size()).isEqualTo(1);

        assertThat(validators.get(0)).isInstanceOf(PredicateValidatorDefinition.class);
        PredicateValidatorDefinition pv = (PredicateValidatorDefinition) validators.get(0);
        assertThat(pv.getType()).isEqualTo("xml:XmlXOrderResponse");
        assertThat(pv.getExpression()).isNotNull();
    }

    @Test
    void multipleValidators() throws Exception {
        loadRoutes("""
                - validators:
                    endpointValidator:
                      type: xml:XmlXOrderResponse
                      uri: "direct:myXml"
                    customValidator:
                      type: other:OtherXOrder
                      className: "%s"
                """.formatted(MyValidator.class.getName()));

        List<ValidatorDefinition> validators
                = context.getCamelContextExtension().getContextPlugin(Model.class).getValidators();
        assertThat(validators.size()).isEqualTo(2);
        assertThat(validators.get(0)).isInstanceOf(EndpointValidatorDefinition.class);
        assertThat(validators.get(1)).isInstanceOf(CustomValidatorDefinition.class);
    }

    @Test
    void routesUseTheValidators() throws Exception {
        loadRoutes("""
                - validators:
                    predicateValidator:
                      type: shout
                      expression:
                        simple:
                          expression: "${body} contains '!'"
                    customValidator:
                      type: order
                      className: "%s"
                - route:
                    inputType:
                      urn: shout
                      validate: true
                    from:
                      uri: direct:shout
                      steps:
                        - to:
                            uri: mock:result
                - route:
                    inputType:
                      urn: order
                      validate: true
                    from:
                      uri: direct:order
                      steps:
                        - to:
                            uri: mock:result
                """.formatted(MyValidator.class.getName()));

        MockEndpoint mock = context.getEndpoint("mock:result", MockEndpoint.class);
        mock.expectedBodiesReceived("hello!", "order 1");

        context.start();
        try (ProducerTemplate template = context.createProducerTemplate()) {
            template.sendBody("direct:shout", "hello!");
            template.sendBody("direct:order", "order 1");

            assertThatThrownBy(() -> template.sendBody("direct:shout", "hello"))
                    .hasRootCauseInstanceOf(ValidationException.class);
            assertThatThrownBy(() -> template.sendBody("direct:order", "hello"))
                    .hasRootCauseInstanceOf(ValidationException.class);
        }
        mock.assertIsSatisfied();
    }

    @Test
    void onlyTheModelIsLoaded() throws Exception {
        // as the CLI does to write the routes in another format, without the classes of the application
        context.getGlobalOptions().put("DisableBeanOrProcessProcessors", "true");

        loadRoutes("""
                - validators:
                    customValidator:
                      type: order
                      className: org.example.NotOnTheClasspath
                """);

        assertThat(context.getCamelContextExtension().getContextPlugin(Model.class).getValidators()).hasSize(1);
    }

    public static class MyValidator extends Validator {
        @Override
        public void validate(Message message, DataType type) throws ValidationException {
            if (!message.getBody(String.class).startsWith("order")) {
                throw new ValidationException(message.getExchange(), "Not an order");
            }
        }
    }
}
