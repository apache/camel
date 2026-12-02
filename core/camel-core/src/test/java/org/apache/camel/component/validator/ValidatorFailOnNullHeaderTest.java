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
package org.apache.camel.component.validator;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.ValidationException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.support.processor.validation.NoXmlHeaderValidationException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Regression tests for CAMEL-27866: {@code failOnNullHeader} ignored when content is non-XML — {@code getSource()}
 * checked {@code isFailOnNullBody()} unconditionally instead of {@code isFailOnNullHeader()} in header mode.
 */
class ValidatorFailOnNullHeaderTest extends ContextTestSupport {

    private static final String SCHEMA_URI = "org/apache/camel/component/validator/schema.xsd";
    private static final String VALID_XML
            = "<mail xmlns='http://foo.com/bar'><subject>Hi</subject><body>Hello!</body></mail>";

    /**
     * With headerName set and failOnNullHeader=false: a null header must pass through without error (message reaches
     * the valid endpoint).
     */
    @Test
    void testNullHeaderPassesThroughWhenFailOnNullHeaderIsFalse() throws Exception {
        MockEndpoint valid = getMockEndpoint("mock:valid-no-fail");
        valid.expectedMessageCount(1);

        template.sendBodyAndHeader("direct:header-no-fail", null, "xml-header", null);

        MockEndpoint.assertIsSatisfied(valid);
    }

    /**
     * With headerName set and failOnNullHeader=true (default): a null header must throw
     * {@link NoXmlHeaderValidationException}.
     */
    @Test
    void testNullHeaderThrowsWhenFailOnNullHeaderIsTrue() {
        assertThatThrownBy(
                () -> template.sendBodyAndHeader("direct:header-fail", "body", "xml-header", null))
                .isInstanceOf(CamelExecutionException.class)
                .cause()
                .isInstanceOf(NoXmlHeaderValidationException.class);
    }

    /**
     * Valid XML in a header must still validate correctly.
     */
    @Test
    void testValidXmlHeaderStillValidates() throws Exception {
        MockEndpoint valid = getMockEndpoint("mock:valid-no-fail");
        valid.expectedMessageCount(1);

        template.sendBodyAndHeader("direct:header-no-fail", null, "xml-header", VALID_XML);

        MockEndpoint.assertIsSatisfied(valid);
    }

    /**
     * Invalid XML in a header must still trigger a {@link ValidationException}.
     */
    @Test
    void testInvalidXmlHeaderFailsValidation() throws Exception {
        MockEndpoint invalid = getMockEndpoint("mock:invalid-no-fail");
        invalid.expectedMessageCount(1);

        template.sendBodyAndHeader("direct:header-no-fail-catch", null, "xml-header",
                "<mail xmlns='http://foo.com/bar'><body>Missing subject!</body></mail>");

        MockEndpoint.assertIsSatisfied(invalid);
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // failOnNullHeader=false — null header passes through
                from("direct:header-no-fail")
                        .to("validator:" + SCHEMA_URI + "?headerName=xml-header&failOnNullHeader=false")
                        .to("mock:valid-no-fail");

                // failOnNullHeader=true (default) — null header throws NoXmlHeaderValidationException
                from("direct:header-fail")
                        .to("validator:" + SCHEMA_URI + "?headerName=xml-header");

                // failOnNullHeader=false with error catching for the invalid-XML case
                from("direct:header-no-fail-catch")
                        .doTry()
                        .to("validator:" + SCHEMA_URI + "?headerName=xml-header&failOnNullHeader=false")
                        .to("mock:valid-no-fail")
                        .doCatch(ValidationException.class)
                        .to("mock:invalid-no-fail")
                        .end();
            }
        };
    }
}
