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

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.console.DevConsole;
import org.apache.camel.spi.ReloadStrategy;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class ReloadDevConsoleTest extends ContextTestSupport {

    @Test
    public void testReloadConsoleText() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("reload");
        Assertions.assertNotNull(con);
        Assertions.assertEquals("camel", con.getGroup());
        Assertions.assertEquals("reload", con.getId());

        String out = (String) con.call(DevConsole.MediaType.TEXT);
        Assertions.assertNotNull(out);
    }

    @Test
    public void testReloadConsoleJsonNoStrategy() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("reload");
        Assertions.assertNotNull(con);

        // no ReloadStrategy is registered by default, so the response is empty
        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON);
        Assertions.assertNotNull(out);
        Assertions.assertTrue(out.isEmpty());
    }

    @Test
    public void testReloadConsoleTrigger() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("reload");
        Assertions.assertNotNull(con);

        Map<String, Object> options = new HashMap<>();
        options.put(ReloadDevConsole.RELOAD, "true");

        // status is reported regardless of whether any ReloadStrategy is registered
        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON, options);
        Assertions.assertNotNull(out);
        Assertions.assertEquals("reloading", out.getString("status"));
        Assertions.assertFalse(out.containsKey("reloadStrategies"));
    }

    @Test
    public void testReloadConsoleWaitReportsFailedWhenReloadThrows() throws Exception {
        // the strategy throws without counting the failure, so only the outcome of the reload task tells it failed
        context.addService(new ThrowingReloadStrategy());
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("reload");

        Map<String, Object> options = new HashMap<>();
        options.put(ReloadDevConsole.RELOAD, "true");
        options.put(ReloadDevConsole.RELOAD_WAIT, "true");

        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON, options);
        Assertions.assertEquals("failed", out.getString("status"));

        String text = (String) con.call(DevConsole.MediaType.TEXT, options);
        Assertions.assertTrue(text.contains("Status: Reload failed"), text);
    }

    private static class ThrowingReloadStrategy extends ServiceSupport implements ReloadStrategy {

        private CamelContext camelContext;

        @Override
        public void onReload(Object source) {
            throw new IllegalStateException("Reload failed on purpose");
        }

        @Override
        public int getReloadCounter() {
            return 0;
        }

        @Override
        public int getFailedCounter() {
            return 0;
        }

        @Override
        public void resetCounters() {
            // noop
        }

        @Override
        public Exception getLastError() {
            return null;
        }

        @Override
        public CamelContext getCamelContext() {
            return camelContext;
        }

        @Override
        public void setCamelContext(CamelContext camelContext) {
            this.camelContext = camelContext;
        }
    }
}
