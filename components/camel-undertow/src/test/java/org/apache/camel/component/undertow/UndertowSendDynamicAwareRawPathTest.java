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
package org.apache.camel.component.undertow;

import java.util.LinkedHashMap;

import org.apache.camel.spi.SendDynamicAware;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The producer of camel-undertow builds the target of an HTTP request from the raw path. So parseUri of camel-undertow
 * keeps each percent-encoded character of the path, such as {@code %2F}, as it is, also with another scheme.
 */
class UndertowSendDynamicAwareRawPathTest {

    @Test
    void testPathIsRaw() {
        assertEquals("/repos/camel%2Fcore/files", pathOf("undertow"));
    }

    @Test
    void testPathIsRawWithAnotherScheme() {
        assertEquals("/repos/camel%2Fcore/files", pathOf("my-undertow"));
    }

    private static String pathOf(String scheme) {
        HttpSendDynamicAware aware = new HttpSendDynamicAware();
        aware.setScheme(scheme);
        String uri = scheme + ":http://localhost:8080/repos/camel%2Fcore/files";
        SendDynamicAware.DynamicAwareEntry entry
                = new SendDynamicAware.DynamicAwareEntry(uri, uri, new LinkedHashMap<>(), new LinkedHashMap<>());
        return aware.parseUri(entry)[1];
    }
}
