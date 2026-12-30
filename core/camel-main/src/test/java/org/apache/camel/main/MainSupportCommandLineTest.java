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
package org.apache.camel.main;

import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class MainSupportCommandLineTest {

    private static class MyMainSupport extends MainCommandLineSupport {

        private final CamelContext context = new DefaultCamelContext();

        @Override
        protected ProducerTemplate findOrCreateCamelTemplate() {
            return context.createProducerTemplate();
        }

        @Override
        protected CamelContext createCamelContext() {
            return context;
        }

        @Override
        public CamelContext getCamelContext() {
            return context;
        }
    }

    @Test
    public void testMainSupport() {
        MyMainSupport my = new MyMainSupport();
        final int ret = Assertions.assertDoesNotThrow(() -> my.run(new String[] { "-d", "1" }));
        Assertions.assertEquals(0, ret, "The code should return 0 when -d, 1 is requested");
    }

    @Test
    public void testMainSupportMaxMessages() {
        MyMainSupport my = new MyMainSupport();
        final int ret = Assertions.assertDoesNotThrow(() -> my.run(new String[] { "-d", "1", "-dm", "2" }));
        Assertions.assertEquals(0, ret, "The code should return 0 when -d, 1, -dm, 2 is requested");
    }

    @Test
    public void testMainSupportHelp() {
        MyMainSupport my = new MyMainSupport();
        final int ret = Assertions.assertDoesNotThrow(() -> my.run(new String[] { "-h" }));
        Assertions.assertEquals(0, ret, "The code should return 0 when -h is requested");
    }

    @Test
    public void testProfileAndPropertiesLocation() {
        MyMainSupport my = new MyMainSupport();
        // -pro is also the start of -propertiesLocation
        my.parseArguments(new String[] { "-pro", "dev" });
        Assertions.assertEquals("dev", my.configure().getProfile());
        Assertions.assertNull(my.getPropertyPlaceholderLocations());

        my = new MyMainSupport();
        my.parseArguments(new String[] { "-profile", "test", "-pl", "classpath:a.properties" });
        Assertions.assertEquals("test", my.configure().getProfile());
        Assertions.assertEquals("classpath:a.properties", my.getPropertyPlaceholderLocations());

        // the start of a name still works
        my = new MyMainSupport();
        my.parseArguments(new String[] { "-prop", "classpath:b.properties" });
        Assertions.assertEquals("classpath:b.properties", my.getPropertyPlaceholderLocations());
    }
}
