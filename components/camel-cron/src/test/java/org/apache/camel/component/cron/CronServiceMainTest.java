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
package org.apache.camel.component.cron;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.main.Main;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The cronService option in the configuration of Camel Main.
 */
public class CronServiceMainTest {

    @Test
    void cronServiceInTheConfiguration() {
        Main main = createMain("other", true);
        try {
            main.start();

            CronComponent cron = main.getCamelContext().getComponent("cron", CronComponent.class);
            assertInstanceOf(OtherCamelCronService.class, cron.getService());
        } finally {
            main.stop();
        }
    }

    @Test
    void wrongCronServiceInTheConfigurationFailsTheStart() {
        assertWrongCronServiceFails(true);
    }

    @Test
    void wrongCronServiceInTheConfigurationFailsTheStartWithoutARoute() {
        assertWrongCronServiceFails(false);
    }

    private static void assertWrongCronServiceFails(boolean route) {
        Main main = createMain("nosuch", route);
        try {
            Throwable cause = assertThrows(Exception.class, main::start);
            while (cause.getCause() != null) {
                cause = cause.getCause();
            }
            assertInstanceOf(IllegalArgumentException.class, cause);
            assertTrue(cause.getMessage().contains("Cannot find the CamelCronService nosuch"), cause.getMessage());
        } finally {
            main.stop();
        }
    }

    private static Main createMain(String cronService, boolean route) {
        Main main = new Main();
        main.addInitialProperty("camel.component.cron.cron-service", cronService);
        if (route) {
            main.configure().addRoutesBuilder(new RouteBuilder() {
                @Override
                public void configure() {
                    from("cron:tab?schedule=0/1 * * * * ?").to("log:cron");
                }
            });
        }
        return main;
    }
}
