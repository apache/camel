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
        private boolean completedCalled;

        @Override
        public void completed() {
            completedCalled = true;
            super.completed();
        }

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
        my.parseArguments(new String[] { "-profile", "test", "-pl", "classpath:a.properties" });
        Assertions.assertFalse(my.completedCalled, "The arguments should be valid");
        Assertions.assertEquals("test", my.configure().getProfile());
        Assertions.assertEquals("classpath:a.properties", my.getPropertyPlaceholderLocations());

        // the start of a name works when only one option starts with it
        my = new MyMainSupport();
        my.parseArguments(new String[] { "-prop", "classpath:b.properties", "-prof", "dev" });
        Assertions.assertFalse(my.completedCalled, "The arguments should be valid");
        Assertions.assertEquals("classpath:b.properties", my.getPropertyPlaceholderLocations());
        Assertions.assertEquals("dev", my.configure().getProfile());
    }

    @Test
    public void testAmbiguousStartOfName() {
        // -pro is the start of both -propertiesLocation and -profile
        MyMainSupport my = new MyMainSupport();
        my.parseArguments(new String[] { "-pro", "dev" });
        Assertions.assertTrue(my.completedCalled, "The argument should be rejected");
        Assertions.assertNull(my.configure().getProfile());
        Assertions.assertNull(my.getPropertyPlaceholderLocations());

        // an exact name is not ambiguous: -trace is also the start of -traceStandby
        my = new MyMainSupport();
        my.parseArguments(new String[] { "-trace", "-dur", "5" });
        Assertions.assertTrue(my.completedCalled, "-dur is the start of three options");
        Assertions.assertTrue(my.configure().isTracing());
        Assertions.assertFalse(my.configure().isTracingStandby());
    }

    @Test
    public void testOptionWithoutAbbreviation() {
        MyMainSupport my = new MyMainSupport();
        my.initOptions();
        Assertions.assertEquals("  -profile <profile> = Camel profile to use when running. (dev,test,prod)",
                my.options.stream().filter(o -> o.getFullName().equals("-profile")).findFirst().orElseThrow()
                        .getInformation());
    }
}
