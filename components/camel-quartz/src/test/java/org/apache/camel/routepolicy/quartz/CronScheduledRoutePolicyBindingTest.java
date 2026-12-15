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
package org.apache.camel.routepolicy.quartz;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.PropertyBindingSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies that both {@code timeZone} (backward-compat alias) and {@code timeZoneString} (catalog name) bind correctly
 * to {@link CronScheduledRoutePolicy} via {@link PropertyBindingSupport}.
 */
public class CronScheduledRoutePolicyBindingTest {

    @Test
    public void testBindViaTimeZoneString() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();

            CronScheduledRoutePolicy policy = new CronScheduledRoutePolicy();
            PropertyBindingSupport.build()
                    .withCamelContext(context)
                    .withTarget(policy)
                    .withProperty("timeZoneString", "Europe/Paris")
                    .bind();

            assertEquals("Europe/Paris", policy.getTimeZoneString());
            assertEquals("Europe/Paris", policy.getTimeZone());
        }
    }

    @Test
    public void testBindViaTimeZoneAlias() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();

            CronScheduledRoutePolicy policy = new CronScheduledRoutePolicy();
            PropertyBindingSupport.build()
                    .withCamelContext(context)
                    .withTarget(policy)
                    .withProperty("timeZone", "America/New_York")
                    .bind();

            assertEquals("America/New_York", policy.getTimeZoneString());
            assertEquals("America/New_York", policy.getTimeZone());
        }
    }
}
