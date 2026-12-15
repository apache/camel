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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.camel.console.DevConsole;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckRegistry;
import org.apache.camel.health.HealthCheckResultBuilder;
import org.apache.camel.impl.health.AbstractHealthCheck;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

public class HealthDevConsoleTest extends AbstractDevConsoleTest {

    @Test
    public void testHealthConsole() {
        DevConsole con = assertConsoleExists("health", "camel");

        JsonObject out = callJson(con);
        assertNotNull(out.getBoolean("up"));
        assertNotNull(out.getBoolean("ready"));
        assertNotNull(out.getBoolean("live"));

        JsonArray checks = out.getJsonArray("checks");
        assertNotNull(checks);
        for (Object check : checks) {
            JsonObject jo = (JsonObject) check;
            assertNotNull(jo.getString("id"));
            assertNotNull(jo.getBoolean("up"));
            assertNotNull(jo.getString("state"));
        }
    }

    @Test
    public void testCheckThatIsBothReadinessAndLivenessIsListedOnce() {
        HealthCheckRegistry registry = HealthCheckRegistry.get(context);
        assertNotNull(registry);
        registry.register(new BothKindsCheck("both", null));

        List<JsonObject> checks = checksWithId(callJson(assertConsoleExists("health", "camel")), "both");
        assertEquals(1, checks.size());
        assertEquals("UP", checks.get(0).getString("state"));
        // camel get health narrows a check to the kind in its details, so a merged check must not say only one of them
        JsonObject details = (JsonObject) checks.get(0).get("details");
        assertEquals("ALL", details.getString(HealthCheck.CHECK_KIND));
    }

    @Test
    public void testCheckListedOnceKeepsTheResultThatIsNotUp() {
        // the check is UP as a readiness check but DOWN as a liveness check: listed once, as DOWN
        HealthCheckRegistry registry = HealthCheckRegistry.get(context);
        registry.register(new BothKindsCheck("notLive", HealthCheck.Kind.LIVENESS));

        JsonObject out = callJson(assertConsoleExists("health", "camel"));
        List<JsonObject> checks = checksWithId(out, "notLive");
        assertEquals(1, checks.size(), out.toJson());
        assertEquals("DOWN", checks.get(0).getString("state"), out.toJson());
    }

    @Test
    public void testCheckListedOnceKeepsDownRatherThanUnknown() {
        // UNKNOWN as a readiness check (which is invoked first) and DOWN as a liveness check: the failure must show
        HealthCheckRegistry registry = HealthCheckRegistry.get(context);
        registry.register(new AbstractHealthCheck("test", "unknownReady") {
            @Override
            public boolean isLiveness() {
                return true;
            }

            @Override
            protected void doCall(HealthCheckResultBuilder builder, Map<String, Object> options) {
                if (HealthCheck.Kind.LIVENESS.equals(options.get(HealthCheck.CHECK_KIND))) {
                    builder.down();
                } else {
                    builder.unknown();
                }
            }
        });

        JsonObject out = callJson(assertConsoleExists("health", "camel"));
        List<JsonObject> checks = checksWithId(out, "unknownReady");
        assertEquals(1, checks.size(), out.toJson());
        assertEquals("DOWN", checks.get(0).getString("state"), out.toJson());
    }

    private static List<JsonObject> checksWithId(JsonObject out, String id) {
        List<JsonObject> answer = new ArrayList<>();
        for (Object check : out.getJsonArray("checks")) {
            JsonObject jo = (JsonObject) check;
            if (id.equals(jo.getString("id"))) {
                answer.add(jo);
            }
        }
        return answer;
    }

    /**
     * A check that is both a readiness and a liveness check (as the context check is), and is DOWN only for the given
     * kind.
     */
    private static final class BothKindsCheck extends AbstractHealthCheck {

        private final HealthCheck.Kind downKind;

        BothKindsCheck(String id, HealthCheck.Kind downKind) {
            super("test", id);
            this.downKind = downKind;
        }

        @Override
        public boolean isLiveness() {
            // a health check is only a readiness check by default
            return true;
        }

        @Override
        protected void doCall(HealthCheckResultBuilder builder, Map<String, Object> options) {
            if (downKind != null && downKind.name().equals(String.valueOf(options.get(HealthCheck.CHECK_KIND)))) {
                builder.down();
            } else {
                builder.up();
            }
        }
    }
}
