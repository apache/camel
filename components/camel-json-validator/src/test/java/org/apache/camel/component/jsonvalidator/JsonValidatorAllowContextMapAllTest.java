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
package org.apache.camel.component.jsonvalidator;

import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * allowContextMapAll is not an option of json-validator (excluded from the inherited options), but a URI that still
 * sets it must create the endpoint, as before.
 */
public class JsonValidatorAllowContextMapAllTest extends CamelTestSupport {

    private static final String URI
            = "json-validator:org/apache/camel/component/jsonvalidator/schema.json?allowContextMapAll=true";

    @Test
    void uriWithAllowContextMapAllCreatesEndpoint() {
        JsonValidatorEndpoint endpoint = context.getEndpoint(URI, JsonValidatorEndpoint.class);
        assertThat(endpoint).isNotNull();
        assertThat(endpoint.getResourceUri()).isEqualTo("org/apache/camel/component/jsonvalidator/schema.json");

        Exchange out = template.send(URI,
                e -> e.getMessage().setBody("{ \"id\": 1, \"name\": \"Joe\", \"price\": 12.5 }"));
        assertThat(out.getException()).isNull();
    }
}
