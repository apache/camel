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
package org.apache.camel.component.citrus;

import java.nio.charset.StandardCharsets;

import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Regression test for CAMEL-27869: the {@code log} and {@code reportGroup} component-level options were not propagated
 * to the endpoint, and a missing validation module was silently ignored instead of reported.
 */
class CitrusComponentOptionsTest extends CamelTestSupport {

    // --- log option ---

    @Test
    void componentLogOptionPropagatesToEndpoint() {
        // Set log=true on the component; createEndpoint() must propagate it to the CitrusEndpoint.
        // (URI-level log=true already worked pre-fix via setProperties; this tests the component path.)
        CitrusComponent component = context.getComponent("citrus", CitrusComponent.class);
        component.setLog(true);

        CitrusEndpoint citrus = context.getEndpoint("citrus:validate/log-component", CitrusEndpoint.class);
        assertThat(citrus.isLog())
                .as("component-level log option must be propagated to the CitrusEndpoint")
                .isTrue();
    }

    @Test
    void logOptionDefaultIsFalse() {
        CitrusEndpoint citrus = context.getEndpoint("citrus:validate/log-default", CitrusEndpoint.class);
        assertThat(citrus.isLog())
                .as("log option must default to false when not set")
                .isFalse();
    }

    // --- reportGroup option ---

    @Test
    void reportGroupOptionPropagatesToEndpoint() {
        // reportGroup=10 set via URI query parameter
        CitrusEndpoint citrus = context.getEndpoint("citrus:validate/rg-test?reportGroup=10", CitrusEndpoint.class);
        assertThat(citrus.getReportGroup())
                .as("reportGroup option must be propagated to the CitrusEndpoint")
                .isEqualTo(10);
        assertThat(citrus.getReporter())
                .as("a ThroughputLogger reporter must be registered when reportGroup is set")
                .isNotNull();
    }

    @Test
    void reporterIsNullByDefault() {
        CitrusEndpoint citrus = context.getEndpoint("citrus:validate/rg-default", CitrusEndpoint.class);
        assertThat(citrus.getReporter())
                .as("reporter must be null when reportGroup is not set")
                .isNull();
    }

    // --- missing validation module ---

    @Test
    void unknownMessageTypeShouldBeReported() throws Exception {
        // messageType=BINARY requires citrus-validation-binary (not on the test classpath).
        // Send a body that the old text-fallback would have accepted ("ignored" as bytes), so
        // the test only passes when the new code path fires and surfaces the missing module.
        CitrusEndpoint citrus = context.getEndpoint(
                "citrus:validate/missing-module?messageType=BINARY", CitrusEndpoint.class);
        citrus.validateAll().body("ignored");
        citrus.expectedMessageCount(1);

        template.sendBody("direct:missing-module", "ignored".getBytes(StandardCharsets.UTF_8));

        // Before the fix the 2-arg findMessageValidators returned the text-fallback and body
        // comparison succeeded silently. After the fix the 3-arg overload throws, and we rethrow
        // with the module-hint message.
        assertThatThrownBy(citrus::assertIsSatisfied)
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("No Citrus message validator found for message type 'BINARY'");
    }

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:missing-module").to("citrus:validate/missing-module?messageType=BINARY");
            }
        };
    }
}
