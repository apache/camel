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
package org.apache.camel.impl.console;

import org.apache.camel.console.DevConsole;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class JvmDevConsoleTest extends AbstractDevConsoleTest {

    @Test
    public void testJvmConsole() {
        DevConsole con = assertConsoleExists("jvm", "jvm");

        JsonObject out = callJson(con);
        assertNotNull(out.getString("vmName"));
        assertNotNull(out.getString("vmVersion"));
        assertNotNull(out.getString("vmVendor"));
        assertNotNull(out.getString("vmUptime"));
        assertNotNull(out.get("pid"));

        JsonArray classpath = out.getJsonArray("classpath");
        assertNotNull(classpath);
        assertTrue(classpath.size() > 0);
    }

    @Test
    public void testJvmConsoleWithoutClasspath() {
        JvmDevConsole con = (JvmDevConsole) assertConsoleExists("jvm", "jvm");
        con.setShowClasspath(false);
        try {
            JsonObject out = callJson(con);
            assertNotNull(out.getString("vmName"));
            assertFalse(out.containsKey("classpath"));
            assertFalse(out.containsKey("bootClasspath"));

            String text = callText(con);
            assertTrue(text.contains("Java Name:"), text);
            assertFalse(text.contains("Classpath:"), text);
        } finally {
            // the console instance is shared by the context
            con.setShowClasspath(true);
        }
    }
}
