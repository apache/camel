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
package org.apache.camel.component.rest.postman;

import java.util.List;
import java.util.Map;

import org.apache.camel.Producer;
import org.apache.camel.component.rest.RestEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The component options handed to the delegate rest endpoint: only the TLS options that are set, as the rest component
 * logs a WARN for every component already in the Camel context when it is given component options.
 */
class RestPostmanDelegateComponentOptionsTest {

    private static final String URI = "rest-postman:classpath:petstore-collection.json#getPetById"
                                      + "?variable.baseUrl=http://localhost/v3";

    private DefaultCamelContext context;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    @Test
    void shouldNotPassComponentOptionsWhenNoTlsOptionIsSet() throws Exception {
        Map<String, Object> parameters = delegateParameters(URI);

        assertThat(parameters).doesNotContainKey("component");
    }

    @Test
    void shouldPassUseGlobalSslContextParametersWhenEnabled() throws Exception {
        Map<String, Object> parameters = delegateParameters(URI + "&useGlobalSslContextParameters=true");

        assertThat(parameters).containsEntry("component", Map.of("useGlobalSslContextParameters", true));
    }

    private Map<String, Object> delegateParameters(String uri) throws Exception {
        Producer producer = context.getEndpoint(uri).createProducer();
        try {
            List<RestEndpoint> delegates = context.getEndpoints().stream()
                    .filter(RestEndpoint.class::isInstance)
                    .map(RestEndpoint.class::cast)
                    .toList();
            assertThat(delegates).hasSize(1);
            return delegates.get(0).getParameters();
        } finally {
            producer.close();
        }
    }
}
