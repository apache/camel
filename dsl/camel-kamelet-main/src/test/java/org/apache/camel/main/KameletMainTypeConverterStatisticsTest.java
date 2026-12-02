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
package org.apache.camel.main;

import org.apache.camel.CamelContext;
import org.apache.camel.spi.TypeConverterRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class KameletMainTypeConverterStatisticsTest {

    @Test
    public void testTypeConverterStatisticsEnabled() throws Exception {
        // the statistics of the type converter registry are chosen when the registry is created, by build(): the
        // CamelContext must not be built before Main has read camel.main.typeConverterStatisticsEnabled
        KameletMain main = new KameletMain();
        main.setDownload(false);
        main.addInitialProperty("camel.main.typeConverterStatisticsEnabled", "true");
        main.start();
        try {
            CamelContext context = main.getCamelContext();
            assertTrue(context.isTypeConverterStatisticsEnabled());

            TypeConverterRegistry.Statistics statistics = context.getTypeConverterRegistry().getStatistics();
            long before = statistics.getAttemptCounter();
            for (int i = 0; i < 10; i++) {
                context.getTypeConverter().convertTo(int.class, String.valueOf(i));
            }
            assertEquals(10, statistics.getAttemptCounter() - before);
        } finally {
            main.stop();
        }
    }
}
