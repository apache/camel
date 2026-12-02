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
package org.apache.camel.dsl.xml.io;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.Resource;
import org.apache.camel.support.PluginHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Legacy Spring XML {@code <beans>} and OSGi {@code <blueprint>} files are not supported, and fail with a message that
 * explains how to migrate (instead of starting with beans missing).
 */
public class XmlLegacyBeansLoadTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "legacy-spring-beans.xml", "legacy-blueprint.xml", "legacy-spring-beans-in-camel.xml",
            "legacy-blueprint-routes.xml" })
    public void testLegacyBeansXmlFails(String file) throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            Resource resource = PluginHelper.getResourceLoader(context).resolveResource(
                    "/org/apache/camel/dsl/xml/io/" + file);

            Exception e = assertThrows(Exception.class, () -> PluginHelper.getRoutesLoader(context).loadRoutes(resource));
            String messages = messages(e);
            assertTrue(messages.contains("Legacy Spring XML <beans> and OSGi <blueprint> XML is not supported"), messages);
            assertTrue(messages.contains("camel-spring-xml"), messages);
            assertTrue(context.getRouteDefinitions().isEmpty());
        }
    }

    @Test
    public void testLegacyCamelContextFails() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            // <camelContext> of Spring XML inside <camel>
            Resource resource = PluginHelper.getResourceLoader(context).resolveResource(
                    "/org/apache/camel/dsl/xml/io/legacy-camel-context.xml");

            Exception e = assertThrows(Exception.class, () -> PluginHelper.getRoutesLoader(context).loadRoutes(resource));
            String messages = messages(e);
            assertTrue(messages.contains("Unsupported element <camelContext>"), messages);
            assertTrue(context.getRouteDefinitions().isEmpty());
        }
    }

    private static String messages(Throwable e) {
        StringBuilder sb = new StringBuilder();
        for (Throwable t = e; t != null; t = t.getCause()) {
            sb.append(t.getMessage()).append('\n');
        }
        return sb.toString();
    }

}
