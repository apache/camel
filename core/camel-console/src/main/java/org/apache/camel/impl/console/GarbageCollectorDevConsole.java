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

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "gc", displayName = "Garbage Collector",
            description = "The JVM garbage collectors, with the number of collections, the time spent collecting and the memory pools they manage")
@Configurer(extended = true)
public class GarbageCollectorDevConsole extends AbstractDevConsole {

    public record CollectorEntry(
            @Metadata(description = "The garbage collector name") String name,
            @Metadata(description = "Total number of collections since the JVM started") long collectionCount,
            @Metadata(description = "Approximate total time spent collecting since the JVM started, in milliseconds") long collectionTime,
            @Metadata(description = "Comma separated list of memory pool names managed by this collector") String memoryPoolNames) {
    }

    public record Response(@Metadata(description = "The garbage collectors") List<CollectorEntry> garbageCollectors) {
    }

    public GarbageCollectorDevConsole() {
        super("jvm", "gc", "Garbage Collector",
              "The JVM garbage collectors, with the number of collections, the time spent collecting and the memory pools they manage");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        StringBuilder sb = new StringBuilder();

        List<GarbageCollectorMXBean> gcs = ManagementFactory.getGarbageCollectorMXBeans();
        if (gcs != null && !gcs.isEmpty()) {
            for (GarbageCollectorMXBean gc : gcs) {
                sb.append(String.format("%n    %s: %s (%s ms)", gc.getName(), gc.getCollectionCount(), gc.getCollectionTime()));
            }
        }

        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        List<CollectorEntry> entries = new ArrayList<>();

        List<GarbageCollectorMXBean> gcs = ManagementFactory.getGarbageCollectorMXBeans();
        if (gcs != null && !gcs.isEmpty()) {
            for (GarbageCollectorMXBean gc : gcs) {
                entries.add(new CollectorEntry(
                        gc.getName(), gc.getCollectionCount(), gc.getCollectionTime(),
                        String.join(",", Arrays.asList(gc.getMemoryPoolNames()))));
            }
        }

        Response response = new Response(entries);
        return JsonRecordSupport.toJsonObject(response);
    }
}
