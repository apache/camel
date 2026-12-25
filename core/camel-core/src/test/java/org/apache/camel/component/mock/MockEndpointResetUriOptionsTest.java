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
package org.apache.camel.component.mock;

import org.apache.camel.ContextTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MockEndpointResetUriOptionsTest extends ContextTestSupport {

    @Test
    public void testResetKeepsTheOptionsOfTheUri() {
        MockEndpoint mock = getMockEndpoint("mock:foo?expectedCount=2&assertPeriod=50&resultWaitTime=3000"
                                            + "&resultMinimumWaitTime=10&sleepForEmptyTest=20&retainFirst=1&retainLast=3");

        mock.setExpectedMessageCount(5);
        mock.setAssertPeriod(500);
        mock.setResultWaitTime(100);
        mock.setResultMinimumWaitTime(100);
        mock.setSleepForEmptyTest(200);
        mock.setRetainFirst(10);
        mock.setRetainLast(30);

        MockEndpoint.resetMocks(context);

        assertEquals(2, mock.getExpectedCount());
        assertEquals(50, mock.getAssertPeriod());
        assertEquals(3000, mock.getResultWaitTime());
        assertEquals(10, mock.getResultMinimumWaitTime());
        assertEquals(20, mock.getSleepForEmptyTest());
        assertEquals(1, mock.getRetainFirst());
        assertEquals(3, mock.getRetainLast());
    }

    @Test
    public void testResetWithoutUriOptions() {
        MockEndpoint mock = getMockEndpoint("mock:bar");

        mock.setExpectedMessageCount(5);
        mock.setAssertPeriod(500);
        mock.setResultWaitTime(100);
        mock.setResultMinimumWaitTime(100);
        mock.setSleepForEmptyTest(200);
        mock.setRetainFirst(10);
        mock.setRetainLast(30);

        mock.reset();

        assertEquals(-1, mock.getExpectedCount());
        assertEquals(0, mock.getAssertPeriod());
        assertEquals(0, mock.getResultWaitTime());
        assertEquals(0, mock.getResultMinimumWaitTime());
        assertEquals(0, mock.getSleepForEmptyTest());
        assertEquals(-1, mock.getRetainFirst());
        assertEquals(-1, mock.getRetainLast());
    }

    @Test
    public void testResetKeepsTheExpectedCountOfTheUri() throws Exception {
        String uri = "mock:count?expectedCount=2&resultWaitTime=100";
        MockEndpoint mock = getMockEndpoint(uri);
        mock.setExpectedMessageCount(1);
        template.sendBody(uri, "A");
        mock.assertIsSatisfied();

        mock.reset();

        // expects 2 messages again, as set in the uri
        template.sendBody(uri, "B");
        AssertionError error = assertThrows(AssertionError.class, mock::assertIsSatisfied);
        assertTrue(error.getMessage().contains("Received message count. Expected: <2> but was: <1>"), error.getMessage());

        template.sendBody(uri, "C");
        mock.assertIsSatisfied();
    }

    @Test
    public void testResetKeepsRetainedExchangesLimit() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:retain?retainFirst=1");
        mock.reset();

        mock.expectedMessageCount(3);
        template.sendBody("mock:retain?retainFirst=1", "A");
        template.sendBody("mock:retain?retainFirst=1", "B");
        template.sendBody("mock:retain?retainFirst=1", "C");
        mock.assertIsSatisfied();

        assertEquals(1, mock.getReceivedExchanges().size());
        assertEquals("A", mock.getReceivedExchanges().get(0).getMessage().getBody());
    }
}
