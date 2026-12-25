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
package org.apache.camel.component.freemarker;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

public class FreemarkerTemplateUpdateDelayTest extends CamelTestSupport {

    private static final String TEMPLATE = "freemarker:org/apache/camel/component/freemarker/example.ftl";

    @Test
    public void testZeroChecksOnEveryUse() {
        FreemarkerEndpoint endpoint = context.getEndpoint(TEMPLATE + "?templateUpdateDelay=0", FreemarkerEndpoint.class);
        assertEquals(0, endpoint.getTemplateUpdateDelay());
        assertEquals(0L, endpoint.getConfiguration().getTemplateUpdateDelayMilliseconds());
    }

    @Test
    public void testSecondsAreApplied() {
        FreemarkerEndpoint endpoint = context.getEndpoint(TEMPLATE + "?templateUpdateDelay=7", FreemarkerEndpoint.class);
        assertEquals(7000L, endpoint.getConfiguration().getTemplateUpdateDelayMilliseconds());
    }

    @Test
    public void testNotSetKeepsDefault() {
        FreemarkerEndpoint endpoint = context.getEndpoint(TEMPLATE, FreemarkerEndpoint.class);
        assertNull(endpoint.getTemplateUpdateDelay());
        assertEquals(5000L, endpoint.getConfiguration().getTemplateUpdateDelayMilliseconds());
    }

    @Test
    public void testNegativeKeepsDefault() {
        FreemarkerEndpoint endpoint = context.getEndpoint(TEMPLATE + "?templateUpdateDelay=-1", FreemarkerEndpoint.class);
        assertEquals(5000L, endpoint.getConfiguration().getTemplateUpdateDelayMilliseconds());
    }
}
