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
package org.apache.camel.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecretRotationRetryPolicyTest {

    @Test
    void defaultsToTenAttempts() {
        assertEquals(10, SecretRotationRetryPolicy.parseMaxReloadAttempts(null, null));
    }

    @Test
    void systemPropertyTakesPrecedenceOverEnvironment() {
        assertEquals(3, SecretRotationRetryPolicy.parseMaxReloadAttempts("3", "7"));
    }

    @Test
    void environmentIsUsedWhenSystemPropertyIsBlank() {
        assertEquals(7, SecretRotationRetryPolicy.parseMaxReloadAttempts(" ", "7"));
    }

    @Test
    void rejectsNonPositiveOrNonNumericValues() {
        assertThrows(IllegalArgumentException.class, () -> SecretRotationRetryPolicy.parseMaxReloadAttempts("0", null));
        assertThrows(IllegalArgumentException.class, () -> SecretRotationRetryPolicy.parseMaxReloadAttempts("many", null));
    }

    @Test
    void detectsExhaustionAndSaturatesCounter() {
        String previous = System.getProperty(SecretRotationRetryPolicy.MAX_RELOAD_ATTEMPTS_PROPERTY);
        System.setProperty(SecretRotationRetryPolicy.MAX_RELOAD_ATTEMPTS_PROPERTY, "2");
        try {
            assertFalse(SecretRotationRetryPolicy.isExhausted(1));
            assertTrue(SecretRotationRetryPolicy.isExhausted(2));
            assertEquals(Integer.MAX_VALUE, SecretRotationRetryPolicy.increment(Integer.MAX_VALUE));
        } finally {
            if (previous == null) {
                System.clearProperty(SecretRotationRetryPolicy.MAX_RELOAD_ATTEMPTS_PROPERTY);
            } else {
                System.setProperty(SecretRotationRetryPolicy.MAX_RELOAD_ATTEMPTS_PROPERTY, previous);
            }
        }
    }
}
