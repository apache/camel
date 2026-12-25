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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MockFailFastResultMinimumWaitTimeTest extends ContextTestSupport {

    @Test
    public void testFailFastErrorIsReportedBeforeTheMinimumWaitTime() {
        MockEndpoint mock = getMockEndpoint("mock:foo?resultMinimumWaitTime=60000");
        mock.expectedBodiesReceived("A", "B");

        // the wrong first body fails fast, which releases the latch before the minimum wait time
        template.sendBody("mock:foo?resultMinimumWaitTime=60000", "X");

        AssertionError error = assertThrows(AssertionError.class, mock::assertIsSatisfied);
        assertFalse(error.getMessage().contains("Expected minimum"), error.getMessage());
        assertTrue(error.getMessage().contains("Expected: <A> but was: <X>"), error.getMessage());
    }
}
