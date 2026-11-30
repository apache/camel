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
package org.apache.camel.management;

import java.time.Duration;

import javax.management.MBeanServer;
import javax.management.ObjectName;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.MemoryKeyValueRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.apache.camel.management.DefaultManagementObjectNameStrategy.TYPE_PROCESSOR;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A key-value repository called from a bean step is exposed as a mixin of the bean processor MBean, so its JMX
 * annotations must be valid, or the whole MBean of the step is not registered.
 */
@DisabledOnOs(OS.AIX)
public class ManagedMemoryKeyValueRepositoryTest extends ManagementTestSupport {

    private final MemoryKeyValueRepository repo = new MemoryKeyValueRepository();

    @Test
    public void testManagedKeyValueRepository() throws Exception {
        MBeanServer mbeanServer = getMBeanServer();
        ObjectName on = getCamelObjectName(TYPE_PROCESSOR, "kv");
        assertTrue(mbeanServer.isRegistered(on), "The MBean of the bean step should be registered");

        assertEquals(Boolean.TRUE, mbeanServer.getAttribute(on, "InMemory"));
        assertEquals(0, mbeanServer.invoke(on, "size", null, null));

        mbeanServer.invoke(on, "put", new Object[] { "a", "1", null },
                new String[] { String.class.getName(), Object.class.getName(), Duration.class.getName() });
        repo.put("b", "2");

        assertEquals(2, mbeanServer.invoke(on, "size", null, null));
        assertEquals(2, template.requestBody("direct:start", "Hello", Integer.class));
        assertEquals("1", mbeanServer.invoke(on, "get", new Object[] { "a" }, new String[] { String.class.getName() }));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("foo")
                        .bean(repo, "size").id("kv");
            }
        };
    }

}
