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
package org.apache.camel.component.openfga;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.openfga.security.OpenFgaSecurityPolicy;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The timeouts are checked when the component builds its own client, so this context has no {@code OpenFgaClient}
 * bound: {@code openFgaClient} is autowired and would be picked up instead (see {@link OpenFgaStoreIdRequiredTest}).
 */
class OpenFgaClientTimeoutsTest extends CamelTestSupport {

    private static final String URI = "openfga:writeTuples?storeId=01HQMVAJXYZ0000000000000"
                                      + "&authorizationModelId=model-v1";

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to("mock:result");
            }
        };
    }

    private void start(String uri) {
        OpenFgaEndpoint endpoint = context.getEndpoint(uri, OpenFgaEndpoint.class);
        endpoint.start();
    }

    @Test
    void refusesAZeroReadTimeoutAtStartup() {
        // the SDK accepts it and only fails when it builds the first request
        assertThatThrownBy(() -> start(URI + "&readTimeout=0"))
                .hasStackTraceContaining("readTimeout must be positive");
    }

    @Test
    void refusesAZeroConnectTimeoutAtStartup() {
        // the JDK HttpClient builder would refuse it with a message that does not name the option
        assertThatThrownBy(() -> start(URI + "&connectTimeout=0"))
                .hasStackTraceContaining("connectTimeout must be positive");
    }

    @Test
    void refusesAZeroReadTimeoutOnThePolicy() {
        OpenFgaSecurityPolicy policy = new OpenFgaSecurityPolicy();
        policy.setStoreId("01HQMVAJXYZ0000000000000");
        policy.setAuthorizationModelId("model-v1");
        policy.setRelation("reader");
        policy.setUser("user:anne");
        policy.setObject("document:budget");
        policy.setHealthCheckEnabled(false);
        policy.setReadTimeout(0);

        assertThatThrownBy(() -> policy.beforeWrap(context.getRoutes().get(0), null))
                .hasStackTraceContaining("readTimeout must be positive");
    }
}
