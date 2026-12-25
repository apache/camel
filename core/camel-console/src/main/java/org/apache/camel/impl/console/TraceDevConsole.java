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
import java.util.Queue;
import java.util.concurrent.LinkedBlockingQueue;

import org.apache.camel.spi.BacklogTracer;
import org.apache.camel.spi.BacklogTracerEventMessage;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "trace", displayName = "Camel Tracing",
            description = "Shows the status and settings of the message tracer, enables or disables it, and dumps the traced messages",
            readOnly = false)
@Configurer(extended = true)
public class TraceDevConsole extends AbstractDevConsole {

    public record Response(
            @Metadata(description = "Whether tracing is enabled (only present when a backlog tracer is available)") Boolean enabled,
            @Metadata(description = "The traced messages, as opaque JSON objects (only present when dumping)") List<Map<String, Object>> traces,
            @Metadata(description = "Whether the tracer is in standby: installed and ready to be enabled at runtime (only present when not dumping)") Boolean standby,
            @Metadata(description = "Total number of traced messages (only present when not dumping)") Long counter,
            @Metadata(description = "Maximum number of traced messages the tracer keeps in its backlog (only present when not dumping)") Integer backlogSize,
            @Metadata(description = "Number of traced messages currently in the backlog (only present when not dumping)") Long queueSize,
            @Metadata(description = "Whether messages are removed from the backlog when dumped (only present when not dumping)") Boolean removeOnDump,
            @Metadata(description = "The predicate that selects the messages to trace, in the simple language unless prefixed by a language name such as jq: (only present when configured)") String traceFilter,
            @Metadata(description = "Comma-separated patterns of the route or node ids to trace (only present when configured)") String tracePattern,
            @Metadata(description = "Whether rests are traced (only present when not dumping)") Boolean traceRests,
            @Metadata(description = "Whether route templates/Kamelets are traced (only present when not dumping)") Boolean traceTemplates,
            @Metadata(description = "Maximum number of characters of the message body to include in a traced message (only present when not dumping)") Integer bodyMaxChars,
            @Metadata(description = "Whether file-based message bodies are included (only present when not dumping)") Boolean bodyIncludeFiles,
            @Metadata(description = "Whether streaming message bodies are included (only present when not dumping)") Boolean bodyIncludeStreams,
            @Metadata(description = "Whether exchange properties are included (only present when not dumping)") Boolean includeExchangeProperties,
            @Metadata(description = "Whether exchange variables are included (only present when not dumping)") Boolean includeExchangeVariables,
            @Metadata(description = "Whether the metadata of the attachments is included (only present when not dumping)") Boolean includeAttachments,
            @Metadata(description = "Whether exceptions are included (only present when not dumping)") Boolean includeException) {
    }

    @Metadata(defaultValue = "100",
              description = "Maximum number of the latest traced messages the console keeps for dumping (between 50 and 1000)")
    private int capacity = 100;

    /**
     * Set to true to enable the tracer, or false to disable it (ignored when dump is true)
     */
    @Metadata(label = "query",
              description = "Set to true to enable the tracer, or false to disable it (ignored when dump is true)",
              javaType = "java.lang.String", enums = "true,false")
    public static final String ENABLED = "enabled";

    /**
     * Set to true to return the traced messages instead of the tracer status (the console keeps the latest messages, up
     * to its capacity)
     */
    @Metadata(label = "query",
              description = "Set to true to return the traced messages instead of the tracer status (the console keeps the latest messages, up to its capacity)",
              javaType = "java.lang.String", enums = "true,false")
    public static final String DUMP = "dump";

    private volatile Queue<BacklogTracerEventMessage> queue;

    public TraceDevConsole() {
        super("camel", "trace", "Camel Tracing",
              "Shows the status and settings of the message tracer, enables or disables it, and dumps the traced messages");
    }

    public int getCapacity() {
        return capacity;
    }

    public void setCapacity(int capacity) {
        Queue<BacklogTracerEventMessage> q = queue;
        if (q != null) {
            // Camel Main configures the console after the registry has started it: resize its buffers (an entry
            // added meanwhile may be lost, which only matters while configuring)
            ConsoleHelper.checkCapacity(capacity, 50);
            this.queue = ConsoleHelper.resize(q, capacity);
        }
        this.capacity = capacity;
    }

    @Override
    protected void doInit() throws Exception {
        ConsoleHelper.checkCapacity(capacity, 50);
        this.queue = new LinkedBlockingQueue<>(capacity);
    }

    protected String doCallText(Map<String, Object> options) {
        StringBuilder sb = new StringBuilder();
        String enabled = optionString(options, ENABLED);
        String dump = optionString(options, DUMP);

        BacklogTracer tracer = getCamelContext().getCamelContextExtension().getContextPlugin(BacklogTracer.class);
        if (tracer != null) {
            if ("true".equalsIgnoreCase(dump)) {
                Queue<BacklogTracerEventMessage> q = queue;
                for (BacklogTracerEventMessage t : tracer.dumpAllTracedMessages()) {
                    ConsoleHelper.offerLast(q, t);
                }
                for (BacklogTracerEventMessage t : q) {
                    String json = t.toJSon(0);
                    sb.append(json).append("\n");
                }
            } else {
                if ("true".equalsIgnoreCase(enabled)) {
                    tracer.setEnabled(true);
                } else if ("false".equalsIgnoreCase(enabled)) {
                    tracer.setEnabled(false);
                }
                sb.append("Enabled: ").append(tracer.isEnabled()).append("\n");
                sb.append("Standby: ").append(tracer.isStandby()).append("\n");
                sb.append("Trace Counter: ").append(tracer.getTraceCounter()).append("\n");
                sb.append("Backlog Size: ").append(tracer.getBacklogSize()).append("\n");
                sb.append("Queue Size: ").append(tracer.getQueueSize()).append("\n");
                sb.append("Remove On Dump: ").append(tracer.isRemoveOnDump()).append("\n");
                if (tracer.getTraceFilter() != null) {
                    sb.append("Trace Filter: ").append(tracer.getTraceFilter()).append("\n");
                }
                if (tracer.getTracePattern() != null) {
                    sb.append("Trace Pattern: ").append(tracer.getTracePattern()).append("\n");
                }
                sb.append("Trace Rests: ").append(tracer.isTraceRests()).append("\n");
                sb.append("Trace Templates: ").append(tracer.isTraceTemplates()).append("\n");
                sb.append("Body Max Chars: ").append(tracer.getBodyMaxChars()).append("\n");
                sb.append("Body Include Files: ").append(tracer.isBodyIncludeFiles()).append("\n");
                sb.append("Body Include Streams: ").append(tracer.isBodyIncludeStreams()).append("\n");
                sb.append("Include Exchange Properties: ").append(tracer.isIncludeExchangeProperties()).append("\n");
                sb.append("Include Exchange Variables: ").append(tracer.isIncludeExchangeVariables()).append("\n");
                sb.append("Include Attachments: ").append(tracer.isIncludeAttachments()).append("\n");
                sb.append("Include Exception: ").append(tracer.isIncludeException()).append("\n");
            }
        }

        return sb.toString();
    }

    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        String enabled = optionString(options, ENABLED);
        String dump = optionString(options, DUMP);

        Response response = new Response(
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);

        BacklogTracer tracer = getCamelContext().getCamelContextExtension().getContextPlugin(BacklogTracer.class);
        if (tracer != null) {
            if ("true".equalsIgnoreCase(dump)) {
                Queue<BacklogTracerEventMessage> q = queue;
                for (BacklogTracerEventMessage t : tracer.dumpAllTracedMessages()) {
                    ConsoleHelper.offerLast(q, t);
                }
                List<Map<String, Object>> traces = new ArrayList<>();
                for (BacklogTracerEventMessage t : q) {
                    traces.add((JsonObject) t.asJSon());
                }
                response = new Response(
                        tracer.isEnabled(), traces, null, null, null, null, null, null, null, null, null, null, null,
                        null, null, null, null, null);
            } else {
                if ("true".equalsIgnoreCase(enabled)) {
                    tracer.setEnabled(true);
                } else if ("false".equalsIgnoreCase(enabled)) {
                    tracer.setEnabled(false);
                }
                response = new Response(
                        tracer.isEnabled(), null, tracer.isStandby(), tracer.getTraceCounter(),
                        tracer.getBacklogSize(), tracer.getQueueSize(), tracer.isRemoveOnDump(),
                        tracer.getTraceFilter(), tracer.getTracePattern(), tracer.isTraceRests(),
                        tracer.isTraceTemplates(), tracer.getBodyMaxChars(), tracer.isBodyIncludeFiles(),
                        tracer.isBodyIncludeStreams(), tracer.isIncludeExchangeProperties(),
                        tracer.isIncludeExchangeVariables(), tracer.isIncludeAttachments(), tracer.isIncludeException());
            }
        }

        return JsonRecordSupport.toJsonObject(response);
    }

}
