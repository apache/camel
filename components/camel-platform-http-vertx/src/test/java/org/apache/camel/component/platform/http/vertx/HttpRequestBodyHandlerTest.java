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
package org.apache.camel.component.platform.http.vertx;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

public class HttpRequestBodyHandlerTest {

    @ParameterizedTest
    @CsvSource({
            // not set
            ", true",
            "'', true",
            "' ', true",
            // a form content type, also in a list, with parameters and in another case
            "application/x-www-form-urlencoded, true",
            "multipart/form-data, true",
            "'application/json,application/x-www-form-urlencoded', true",
            "'application/json, multipart/form-data', true",
            "application/json;application/x-www-form-urlencoded, true",
            "application/x-www-form-urlencoded;charset=UTF-8, true",
            "Application/X-WWW-Form-Urlencoded, true",
            "MULTIPART/FORM-DATA, true",
            // a wildcard
            "application/*, true",
            "*/*, true",
            // no form content type
            "application/json, false",
            "'application/json,application/xml', false",
            "application/json;application/xml, false",
            "application/json;charset=UTF-8, false",
            "application/octet-stream, false",
            "multipart/mixed, false",
            "text/plain, false" })
    void testConsumesForm(String consumes, boolean expected) {
        assertThat(HttpRequestBodyHandler.consumesForm(consumes)).isEqualTo(expected);
    }
}
