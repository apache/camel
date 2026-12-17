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
package org.apache.camel.dsl.jbang.core.commands.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ToolLimitsTest {

    @Test
    void noValueGivesTheDefault() {
        assertEquals(50, ToolLimits.limit("limit", null, 50));
        assertEquals(50, ToolLimits.limit("limit", " ", 50));
    }

    @Test
    void zeroOrNegativeGivesTheDefault() {
        assertEquals(50, ToolLimits.limit("limit", "0", 50));
        assertEquals(50, ToolLimits.limit("limit", "-1", 50));
    }

    @Test
    void aNumberIsTrimmed() {
        assertEquals(5, ToolLimits.limit("limit", " 5 ", 50));
    }

    @Test
    void aNonNumberIsAToolError() {
        ToolExecutionException e = assertThrows(ToolExecutionException.class, () -> ToolLimits.limit("limit", "abc", 50));
        assertEquals("limit must be a whole number, got: abc", e.getMessage());
    }
}
