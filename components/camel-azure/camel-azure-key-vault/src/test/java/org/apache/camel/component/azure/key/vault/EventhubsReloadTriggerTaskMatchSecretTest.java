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
package org.apache.camel.component.azure.key.vault;

import java.lang.reflect.Field;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The secrets of the Azure vault configuration are separated by a comma, with or without spaces around it.
 */
class EventhubsReloadTriggerTaskMatchSecretTest {

    @Test
    void testMatchSecretTrimsTheConfiguredNamesAndSkipsEmptyOnes() throws Exception {
        EventhubsReloadTriggerTask task = new EventhubsReloadTriggerTask();
        Field secrets = EventhubsReloadTriggerTask.class.getDeclaredField("secrets");
        secrets.setAccessible(true);
        secrets.set(task, "alpha,, beta");
        assertTrue(task.matchSecret("beta"));
        assertFalse(task.matchSecret("other"));
    }
}
