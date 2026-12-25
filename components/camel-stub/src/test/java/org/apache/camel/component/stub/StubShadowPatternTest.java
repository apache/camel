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
package org.apache.camel.component.stub;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * CAMEL-27742: shadowPattern accepts several patterns separated by comma, and the name of the stubbed component (as
 * camel run --stub passes it).
 */
public class StubShadowPatternTest {

    private CamelContext context;

    @AfterEach
    public void tearDown() {
        if (context != null) {
            context.stop();
        }
    }

    private void start(String shadowPattern) {
        context = new DefaultCamelContext();
        context.start();
        // the stub component is added once the context runs, as camel run --stub and the test kits resolve it
        context.addComponent("stub", createStubComponent(shadowPattern));
    }

    private static StubComponent createStubComponent(String shadowPattern) {
        StubComponent stub = new StubComponent();
        stub.setShadow(true);
        stub.setShadowPattern(shadowPattern);
        return stub;
    }

    private void assertShadowed(String stubbedUri) {
        Endpoint endpoint = context.getEndpoint("stub:" + stubbedUri);
        assertSame(endpoint, context.hasEndpoint(stubbedUri), "Should shadow " + stubbedUri);
    }

    private void assertNotShadowed(String stubbedUri) {
        context.getEndpoint("stub:" + stubbedUri);
        assertNull(context.hasEndpoint(stubbedUri), "Should not shadow " + stubbedUri);
    }

    @Test
    public void testComponentAddedBeforeStart() {
        context = new DefaultCamelContext();
        context.addComponent("stub", createStubComponent(null));
        context.start();
        assertShadowed("kafka:cheese");
    }

    @Test
    public void testNoPattern() {
        start(null);
        assertShadowed("kafka:cheese");
        assertShadowed("jms:queue:orders");
    }

    @Test
    public void testComponentName() {
        start("kafka");
        assertShadowed("kafka:cheese");
        assertNotShadowed("jms:queue:orders");
    }

    @Test
    public void testComponentNamePrefix() {
        start("component:kafka");
        assertShadowed("kafka:cheese");
        assertNotShadowed("jms:queue:orders");
    }

    @Test
    public void testComponentNameWildcard() {
        start("jm*");
        assertShadowed("jms:queue:orders");
        assertNotShadowed("kafka:cheese");
    }

    @Test
    public void testCommaList() {
        start("jms, kafka");
        assertShadowed("kafka:cheese");
        assertShadowed("jms:queue:orders");
        assertNotShadowed("sql:select 1");
    }

    @Test
    public void testCommaListOfUris() {
        start("stub:kafka:cheese,stub:jms*");
        assertShadowed("kafka:cheese");
        assertShadowed("jms:queue:orders");
        assertNotShadowed("kafka:wine");
    }

    @Test
    public void testUriWildcard() {
        start("stub:kafka*");
        assertShadowed("kafka:cheese");
        assertNotShadowed("jms:queue:orders");
    }

    @Test
    public void testRegexWithComma() {
        start("stub:kafka:[a-z]{1,6}");
        assertShadowed("kafka:cheese");
        assertNotShadowed("kafka:cheeses");
        assertNotShadowed("jms:queue:orders");
    }
}
