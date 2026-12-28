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
package org.apache.camel.coap;

import java.util.Map;

import org.apache.camel.spi.EndpointUriFactory;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoAPEndpointUriFactoryTest extends CamelTestSupport {

    @ParameterizedTest
    @ValueSource(strings = { "coap", "coaps", "coap+tcp", "coaps+tcp" })
    void shouldBuildUriForAllSchemes(String scheme) throws Exception {
        EndpointUriFactory factory = context.getCamelContextExtension().getEndpointUriFactory(scheme);
        assertTrue(factory.isEnabled(scheme));

        assertEquals(scheme + ":localhost:5683/sensors/temperature",
                factory.buildUri(scheme, Map.of("uri", "localhost:5683/sensors/temperature"), false));
        assertEquals(scheme + ":localhost:5683/sensors/temperature?observe=true",
                factory.buildUri(scheme, Map.of("uri", "localhost:5683/sensors/temperature", "observe", true), false));
    }
}
