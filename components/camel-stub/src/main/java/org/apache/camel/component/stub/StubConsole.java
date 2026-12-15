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
package org.apache.camel.component.stub;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

import org.apache.camel.Exchange;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.MessageHelper;
import org.apache.camel.support.PatternHelper;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "stub",
            description = "Lists the queues of the stub endpoints with their size, and optionally their messages")
public class StubConsole extends AbstractDevConsole {

    public record QueueEntry(
            @Metadata(description = "The queue name") String name,
            @Metadata(description = "The endpoint URI") String endpointUri,
            @Metadata(description = "The maximum queue size") int max,
            @Metadata(description = "The current queue size") int size,
            @Metadata(description = "The browsed messages (only present when browsing is enabled and there are any)") List<Map<String, Object>> messages) {
    }

    public record Response(@Metadata(description = "The stub queues") List<QueueEntry> queues) {
    }

    /**
     * Only lists the queues whose name matches: exactly, by a pattern ending with *, or by a regular expression (case
     * insensitive)
     */
    @Metadata(label = "query",
              description = "Only lists the queues whose name matches: exactly, by a pattern ending with *, or by a regular expression (case insensitive)",
              javaType = "java.lang.String")
    public static final String FILTER = "filter";

    /**
     * The maximum number of messages to list per queue, the latest ones (0 or negative for all)
     */
    @Metadata(label = "query",
              description = "The maximum number of messages to list per queue, the latest ones (0 or negative for all)",
              javaType = "java.lang.Integer")
    public static final String LIMIT = "limit";

    /**
     * The format of the messages in the text output: xml (the default) or json. The JSON output always uses json
     */
    @Metadata(label = "query",
              description = "The format of the messages in the text output: xml (the default) or json. The JSON output always uses json",
              javaType = "java.lang.String", enums = "xml,json")
    public static final String FORMAT = "format";

    /**
     * Whether to include the messages of each queue
     */
    @Metadata(label = "query", description = "Whether to include the messages of each queue", defaultValue = "false",
              javaType = "java.lang.Boolean")
    public static final String BROWSE = "browse";

    public StubConsole() {
        super("camel", "stub", "Stub", "Lists the queues of the stub endpoints with their size, and optionally their messages");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        String filter = optionString(options, FILTER);
        final int max = optionInt(options, LIMIT, Integer.MAX_VALUE);
        final boolean dump = optionBoolean(options, BROWSE, false);

        StringBuilder sb = new StringBuilder();

        List<StubEndpoint> list = getCamelContext().getEndpoints()
                .stream()
                .filter(e -> e instanceof StubEndpoint)
                .map(StubEndpoint.class::cast)
                .filter(e -> accept(e.getName(), filter))
                .toList();

        Set<String> names = new HashSet<>();
        for (StubEndpoint se : list) {
            String name = se.getName();
            if (names.contains(name)) {
                // queue may be shared between endpoints so only print once
                continue;
            } else {
                names.add(name);
            }

            sb.append(String.format("Queue: %s (max: %d, size: %d)%n", name, se.getSize(), se.getCurrentQueueSize()));

            if (dump) {
                Queue<Exchange> q = se.getQueue();
                List<Exchange> copy = new ArrayList<>(q);
                if (max > 0 && copy.size() > max) {
                    // the latest messages
                    copy = copy.subList(copy.size() - max, copy.size());
                }
                for (Exchange exchange : copy) {
                    // dump to xml or json
                    try {
                        String format = optionString(options, FORMAT);
                        String msg = null;
                        if (format == null || "xml".equals(format)) {
                            msg = MessageHelper.dumpAsXml(exchange.getMessage(), true, 4);
                        } else if ("json".equals(format)) {
                            msg = MessageHelper.dumpAsJSon(exchange.getMessage(), true, 4);
                        }
                        if (msg != null) {
                            sb.append("\n").append(msg).append("\n");
                        }
                    } catch (Exception e) {
                        // ignore
                    }
                }
            }
        }

        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        String filter = optionString(options, FILTER);
        final int max = optionInt(options, LIMIT, Integer.MAX_VALUE);
        final boolean dump = optionBoolean(options, BROWSE, false);

        List<QueueEntry> queues = new ArrayList<>();

        List<StubEndpoint> list = getCamelContext().getEndpoints()
                .stream().filter(e -> e instanceof StubEndpoint)
                .map(StubEndpoint.class::cast)
                .filter(e -> accept(e.getName(), filter))
                .toList();

        Set<String> names = new HashSet<>();
        for (StubEndpoint se : list) {
            String name = se.getName();
            if (names.contains(name)) {
                // queue may be shared between endpoints so only print once
                continue;
            } else {
                names.add(name);
            }

            // browse messages
            List<Map<String, Object>> messages = null;
            if (dump) {
                List<Map<String, Object>> arr = new ArrayList<>();

                Queue<Exchange> q = se.getQueue();
                List<Exchange> copy = new ArrayList<>(q);
                if (max > 0 && copy.size() > max) {
                    // the latest messages
                    copy = copy.subList(copy.size() - max, copy.size());
                }
                for (Exchange exchange : copy) {
                    try {
                        JsonObject msg
                                = MessageHelper.dumpAsJSonObject(exchange.getMessage(), false, true, true, true, false, true,
                                        128 * 1024);
                        arr.add(msg);
                    } catch (Exception e) {
                        // ignore
                    }
                }
                messages = arr.isEmpty() ? null : arr;
            }
            queues.add(new QueueEntry(name, se.getEndpointUri(), se.getSize(), se.getCurrentQueueSize(), messages));
        }

        Response response = new Response(queues);
        return JsonRecordSupport.toJsonObject(response);
    }

    private static boolean accept(String name, String filter) {
        if (filter == null || filter.isBlank()) {
            return true;
        }

        return PatternHelper.matchPattern(name, filter);
    }

}
