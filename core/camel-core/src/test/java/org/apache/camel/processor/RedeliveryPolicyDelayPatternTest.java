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
package org.apache.camel.processor;

import org.apache.camel.processor.errorhandler.RedeliveryPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class RedeliveryPolicyDelayPatternTest {

    private final RedeliveryPolicy policy = new RedeliveryPolicy();

    @Test
    public void testDelayPattern() {
        policy.setDelayPattern("3:1000;5:3000;10:5000;20:10000");

        assertEquals(0, policy.calculateRedeliveryDelay(0, 0));
        assertEquals(0, policy.calculateRedeliveryDelay(0, 1));
        assertEquals(0, policy.calculateRedeliveryDelay(0, 2));
        assertEquals(1000, policy.calculateRedeliveryDelay(0, 3));
        assertEquals(1000, policy.calculateRedeliveryDelay(0, 4));
        assertEquals(3000, policy.calculateRedeliveryDelay(0, 5));
        assertEquals(3000, policy.calculateRedeliveryDelay(0, 5));
        assertEquals(3000, policy.calculateRedeliveryDelay(0, 6));
        assertEquals(3000, policy.calculateRedeliveryDelay(0, 7));
        assertEquals(3000, policy.calculateRedeliveryDelay(0, 8));
        assertEquals(3000, policy.calculateRedeliveryDelay(0, 9));
        assertEquals(5000, policy.calculateRedeliveryDelay(0, 10));
        assertEquals(5000, policy.calculateRedeliveryDelay(0, 11));
        assertEquals(5000, policy.calculateRedeliveryDelay(0, 15));
        assertEquals(5000, policy.calculateRedeliveryDelay(0, 19));
        assertEquals(10000, policy.calculateRedeliveryDelay(0, 20));
        assertEquals(10000, policy.calculateRedeliveryDelay(0, 21));
        assertEquals(10000, policy.calculateRedeliveryDelay(0, 25));
        assertEquals(10000, policy.calculateRedeliveryDelay(0, 50));
        assertEquals(10000, policy.calculateRedeliveryDelay(0, 100));
    }

    @Test
    public void testDelayPatternJavadocExample() {
        // the example in the javadoc of RedeliveryPolicy
        policy.setDelayPattern("5:1000;10:5000;20:20000");

        assertEquals(0, policy.calculateRedeliveryDelay(0, 0));
        assertEquals(0, policy.calculateRedeliveryDelay(0, 4));
        assertEquals(1000, policy.calculateRedeliveryDelay(0, 5));
        assertEquals(1000, policy.calculateRedeliveryDelay(0, 9));
        assertEquals(5000, policy.calculateRedeliveryDelay(0, 10));
        assertEquals(5000, policy.calculateRedeliveryDelay(0, 19));
        assertEquals(20000, policy.calculateRedeliveryDelay(0, 20));
        assertEquals(20000, policy.calculateRedeliveryDelay(0, 100));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "5:1000,10:5000", "5:1s", "1000", "5:", ":1000", "5:1000:10", "5:1000; 10:5000", "5:1000;;10:5000",
            "10:5000;5:1000", "0:1000;10:5000;5:2000" })
    public void testInvalidDelayPattern(String pattern) {
        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> policy.setDelayPattern(pattern));
        assertTrue(e.getMessage().contains("delayPattern: " + pattern + "."), e.getMessage());
        assertTrue(e.getMessage().contains("limit:delay;limit2:delay2"), e.getMessage());
    }

    @Test
    public void testDelayPatternTrailingSeparator() {
        policy.setDelayPattern("1:1000;5:3000;");

        assertEquals(1000, policy.calculateRedeliveryDelay(0, 1));
        assertEquals(3000, policy.calculateRedeliveryDelay(0, 5));
    }

    @Test
    public void testDelayPatternSameLimitUsesLast() {
        policy.setDelayPattern("1:1000;1:2000;5:3000");

        assertEquals(2000, policy.calculateRedeliveryDelay(0, 1));
        assertEquals(3000, policy.calculateRedeliveryDelay(0, 5));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", " " })
    public void testNoDelayPattern(String pattern) {
        policy.setDelayPattern(pattern);

        // uses the redeliveryDelay
        assertEquals(1000, policy.calculateRedeliveryDelay(0, 1));
    }

    @Test
    public void testDelayPatternIgnoresMaximumRedeliveryDelay() {
        policy.setMaximumRedeliveryDelay(2000);
        policy.setDelayPattern("1:1000;5:3000");

        assertEquals(3000, policy.calculateRedeliveryDelay(0, 5));
    }
}
