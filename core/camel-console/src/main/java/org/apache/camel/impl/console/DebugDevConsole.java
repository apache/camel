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

import java.io.LineNumberReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.camel.Exchange;
import org.apache.camel.ExchangePropertyKey;
import org.apache.camel.MessageHistory;
import org.apache.camel.NamedRoute;
import org.apache.camel.NoTypeConversionAvailableException;
import org.apache.camel.Route;
import org.apache.camel.TypeConversionException;
import org.apache.camel.spi.BacklogDebugger;
import org.apache.camel.spi.BacklogTracerEventMessage;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.Resource;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.CamelContextHelper;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StopWatch;
import org.apache.camel.util.StringHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.JsonRecordSupport;
import org.apache.camel.util.json.Jsoner;

@DevConsole(name = "debug",
            description = "The route debugger: its settings, breakpoints and the messages suspended at a breakpoint, with source code and message history, and commands to add breakpoints, step and resume",
            readOnly = false)
public class DebugDevConsole extends AbstractDevConsole {

    public record BreakpointEntry(
            @Metadata(description = "The ID of the node the breakpoint is on") String nodeId,
            @Metadata(description = "Whether a message is suspended at this breakpoint now") boolean suspended) {
    }

    public record Response(
            @Metadata(description = "The Camel version (only present when a backlog debugger is available)") String version,
            @Metadata(description = "Whether the debugger is enabled (only present when a backlog debugger is available)") Boolean enabled,
            @Metadata(description = "Whether the debugger is in standby: installed at startup, ready to be enabled (only present when a backlog debugger is available)") Boolean standby,
            @Metadata(description = "Whether the debugger suspends the messages until a remote debugger (such as an IDE) attaches (only present when a backlog debugger is available)") Boolean suspendedMode,
            @Metadata(description = "Maximum time in seconds a message stays suspended at a breakpoint before it continues on its own (only present when a backlog debugger is available)") Long fallbackTimeout,
            @Metadata(description = "The logging level of the debugger activity (only present when a backlog debugger is available)") String loggingLevel,
            @Metadata(description = "Whether exchange properties are included (only present when a backlog debugger is available)") Boolean includeExchangeProperties,
            @Metadata(description = "Whether file-based message bodies are included (only present when a backlog debugger is available)") Boolean includeFiles,
            @Metadata(description = "Whether streaming message bodies are included (only present when a backlog debugger is available)") Boolean includeStreams,
            @Metadata(description = "Maximum number of characters of the message body in the suspended messages; 0 or negative means no limit (only present when a backlog debugger is available)") Integer maxChars,
            @Metadata(description = "Total number of times a breakpoint or a step has been hit (only present when a backlog debugger is available)") Long debugCounter,
            @Metadata(description = "Whether the debugger is stepping through the route one node at a time (only present when a backlog debugger is available)") Boolean singleStepMode,
            @Metadata(description = "The configured breakpoints (only present when there are any)") List<BreakpointEntry> breakpoints,
            @Metadata(description = "The suspended breakpoint messages, as opaque JSON objects enriched with source code and message history (only present when there are any)") List<Map<String, Object>> suspended) {
    }

    /**
     * The debugger command to run: enable, disable, attach, detach, resume, step, stepover, skipover, add, remove,
     * setbody, removebody, setheader, removeheader, setvariable, removevariable, setproperty or removeproperty (case
     * insensitive). When set, the command runs and the console returns no state
     */
    @Metadata(label = "query",
              description = "The debugger command to run: enable, disable, attach, detach, resume, step, stepover, skipover, add, remove, setbody, removebody, setheader, removeheader, setvariable, removevariable, setproperty or removeproperty (case insensitive). When set, the command runs and the console returns no state",
              javaType = "java.lang.String")
    public static final String COMMAND = "command";
    /**
     * The node ID of the breakpoint, for the add, remove and step commands. remove without a breakpoint removes all
     * breakpoints. For the commands that change the suspended message (setbody, setheader, setvariable, setproperty and
     * their remove commands): the node where the message is suspended, which can be left out when only one message is
     * suspended
     */
    @Metadata(label = "query",
              description = "The node ID of the breakpoint, for the add, remove and step commands. remove without a breakpoint removes all breakpoints. For the commands that change the suspended message (setbody, setheader, setvariable, setproperty and their remove commands): the node where the message is suspended, which can be left out when only one message is suspended",
              javaType = "java.lang.String")
    public static final String BREAKPOINT = "breakpoint";
    /**
     * The name of the header, variable or exchange property, for the setheader, removeheader, setvariable,
     * removevariable, setproperty and removeproperty commands
     */
    @Metadata(label = "query",
              description = "The name of the header, variable or exchange property, for the setheader, removeheader, setvariable, removevariable, setproperty and removeproperty commands",
              javaType = "java.lang.String")
    public static final String NAME = "name";
    /**
     * The new value, for the setbody, setheader, setvariable and setproperty commands
     */
    @Metadata(label = "query", description = "The new value, for the setbody, setheader, setvariable and setproperty commands",
              javaType = "java.lang.String")
    public static final String VALUE = "value";
    /**
     * The Java type to convert the value to, for the setbody, setheader, setvariable and setproperty commands, such as
     * java.lang.Integer. Without it the value is a String
     */
    @Metadata(label = "query",
              description = "The Java type to convert the value to, for the setbody, setheader, setvariable and setproperty commands, such as java.lang.Integer. Without it the value is a String",
              javaType = "java.lang.String")
    public static final String TYPE = "type";
    /**
     * For the step command without a breakpoint, in single-step mode: the position in the message history to step
     * forward to. 0 or unset steps once
     */
    @Metadata(label = "query",
              description = "For the step command without a breakpoint, in single-step mode: the position in the message history to step forward to. 0 or unset steps once",
              javaType = "java.lang.Integer")
    public static final String POSITION = "position";
    /**
     * Number of source code lines around each suspended breakpoint to include; 0 leaves the source code out
     */
    @Metadata(label = "query",
              description = "Number of source code lines around each suspended breakpoint to include; 0 leaves the source code out",
              javaType = "java.lang.Integer", defaultValue = "5")
    public static final String CODE_LIMIT = "codeLimit";
    /**
     * Whether to include the message history of each suspended message
     */
    @Metadata(label = "query", description = "Whether to include the message history of each suspended message",
              javaType = "java.lang.Boolean",
              defaultValue = "true")
    public static final String HISTORY = "history";

    public DebugDevConsole() {
        super("camel", "debug", "Debug",
              "The route debugger: its settings, breakpoints and the messages suspended at a breakpoint, with source code and message history, and commands to add breakpoints, step and resume");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        String command = optionString(options, COMMAND);
        String breakpoint = optionString(options, BREAKPOINT);
        int num = optionInt(options, POSITION, 0);

        if (ObjectHelper.isNotEmpty(command)) {
            doCommand(command, breakpoint, num, options);
            return "";
        }

        StringBuilder sb = new StringBuilder();

        BacklogDebugger backlog = getCamelContext().hasService(BacklogDebugger.class);
        if (backlog != null) {
            sb.append("Settings:");
            sb.append(String.format("%n    Enabled: %s", backlog.isEnabled()));
            sb.append(String.format("%n    Standby: %s", backlog.isStandby()));
            sb.append(String.format("%n    Suspended Mode: %s", backlog.isSuspendMode()));
            sb.append(String.format("%n    Fallback Timeout: %ss", backlog.getFallbackTimeout())); // is in seconds
            sb.append(String.format("%n    Logging Level: %s", backlog.getLoggingLevel()));
            sb.append(String.format("%n    Include Exchange Properties: %s", backlog.isIncludeExchangeProperties()));
            sb.append(String.format("%n    Include Files: %s", backlog.isBodyIncludeFiles()));
            sb.append(String.format("%n    Include Streams: %s", backlog.isBodyIncludeStreams()));
            sb.append(String.format("%n    Max Chars: %s", backlog.getBodyMaxChars()));

            sb.append("\n\nBreakpoints:");
            sb.append(String.format("%n    Debug Counter: %s", backlog.getDebugCounter()));
            sb.append(String.format("%n    Single Step Mode: %s", backlog.isSingleStepMode()));
            for (String n : backlog.getBreakpoints()) {
                boolean suspended = backlog.getSuspendedBreakpointNodeIds().contains(n);
                if (suspended) {
                    sb.append(String.format("%n    Breakpoint: %s (suspended)", n));
                } else {
                    sb.append(String.format("%n    Breakpoint: %s", n));
                }
            }
            sb.append("\n\nSuspended:");
            for (String n : backlog.getSuspendedBreakpointNodeIds()) {
                sb.append(String.format("%n    Node: %s (suspended)", n));
                BacklogTracerEventMessage trace = backlog.getSuspendedBreakpointMessage(n);
                if (trace != null) {
                    sb.append("\n");
                    sb.append(trace.toXml(4));
                    sb.append("\n");
                }
            }
        }

        return sb.toString();
    }

    private void doCommand(String command, String breakpoint, int position, Map<String, Object> options) {
        BacklogDebugger backlog = getCamelContext().hasService(BacklogDebugger.class);
        if (backlog == null) {
            return;
        }

        if ("enable".equalsIgnoreCase(command)) {
            backlog.enableDebugger();
        } else if ("disable".equalsIgnoreCase(command)) {
            backlog.disableDebugger();
        } else if ("attach".equalsIgnoreCase(command)) {
            backlog.attach();
        } else if ("detach".equalsIgnoreCase(command)) {
            backlog.detach();
        } else if ("resume".equalsIgnoreCase(command)) {
            backlog.resumeAll();
        } else if ("step".equalsIgnoreCase(command)) {
            if (ObjectHelper.isNotEmpty(breakpoint)) {
                backlog.stepBreakpoint(breakpoint);
            } else {
                if (position < 1 || !stepToPosition(backlog, position)) {
                    // if we cannot successfully step to a position we must do a step
                    backlog.stepBreakpoint();
                }
            }
        } else if ("stepover".equalsIgnoreCase(command)) {
            backlog.stepOver();
        } else if ("skipover".equalsIgnoreCase(command)) {
            backlog.skipOver();
        } else if (EDIT_COMMANDS.contains(command.toLowerCase(Locale.ROOT))) {
            doEditCommand(backlog, command.toLowerCase(Locale.ROOT), breakpoint, options);
        } else if ("add".equalsIgnoreCase(command) && ObjectHelper.isNotEmpty(breakpoint)) {
            backlog.addBreakpoint(breakpoint);
        } else if ("remove".equalsIgnoreCase(command)) {
            if (ObjectHelper.isNotEmpty(breakpoint)) {
                backlog.removeBreakpoint(breakpoint);
            } else {
                backlog.removeAllBreakpoints();
            }
        }
    }

    // the commands that change the suspended message (CAMEL-22358)
    private static final Set<String> EDIT_COMMANDS = Set.of("setbody", "removebody", "setheader", "removeheader",
            "setvariable", "removevariable", "setproperty", "removeproperty");

    /**
     * Changes the message suspended at a breakpoint (CAMEL-22358).
     *
     * @throws IllegalArgumentException when no message is suspended at the node, an option is missing, or the value
     *                                  cannot be converted to the type
     */
    private void doEditCommand(BacklogDebugger backlog, String command, String breakpoint, Map<String, Object> options) {
        String nodeId = breakpoint;
        if (ObjectHelper.isEmpty(nodeId)) {
            Set<String> ids = backlog.getSuspendedBreakpointNodeIds();
            if (ids.size() != 1) {
                throw new IllegalArgumentException(
                        "The breakpoint option is required to " + command + " when " + ids.size()
                                                   + " messages are suspended");
            }
            nodeId = ids.iterator().next();
        }
        Exchange exchange = backlog.getSuspendedExchange(nodeId);
        if (exchange == null) {
            throw new IllegalArgumentException("No message is suspended at node " + nodeId);
        }
        String name = optionString(options, NAME);
        String value = optionString(options, VALUE);
        Class<?> type = resolveType(optionString(options, TYPE));
        if (!command.endsWith("body") && ObjectHelper.isEmpty(name)) {
            throw new IllegalArgumentException("The name option is required to " + command);
        }
        try {
            // convert here, as the debugger converts a variable or exchange property to the type of its old value
            switch (command) {
                case "setbody" -> backlog.setMessageBodyOnBreakpoint(nodeId, convert(exchange, type, value));
                case "removebody" -> backlog.removeMessageBodyOnBreakpoint(nodeId);
                case "setheader" -> backlog.setMessageHeaderOnBreakpoint(nodeId, name, convert(exchange, type, value));
                case "removeheader" -> backlog.removeMessageHeaderOnBreakpoint(nodeId, name);
                case "setvariable" ->
                    backlog.setExchangeVariableOnBreakpoint(nodeId, name, convert(exchange, type, value), null);
                case "removevariable" -> backlog.removeExchangeVariableOnBreakpoint(nodeId, name);
                case "setproperty" ->
                    backlog.setExchangePropertyOnBreakpoint(nodeId, name, convert(exchange, type, value), null);
                default -> backlog.removeExchangePropertyOnBreakpoint(nodeId, name);
            }
        } catch (NoTypeConversionAvailableException | TypeConversionException e) {
            throw new IllegalArgumentException(
                    "Cannot convert the value to " + type.getName() + ": " + e.getMessage(), e);
        }
    }

    private static Object convert(Exchange exchange, Class<?> type, String value)
            throws NoTypeConversionAvailableException {
        if (type == null || value == null || type == String.class) {
            return value;
        }
        return exchange.getContext().getTypeConverter().mandatoryConvertTo(type, exchange, value);
    }

    private Class<?> resolveType(String type) {
        if (ObjectHelper.isEmpty(type) || "null".equals(type)) {
            return null;
        }
        // the debugger shows the canonical name, which is byte[] for a byte array
        if ("byte[]".equals(type)) {
            return byte[].class;
        }
        Class<?> answer = getCamelContext().getClassResolver().resolveClass(type);
        if (answer == null) {
            throw new IllegalArgumentException("Cannot find the class of type " + type);
        }
        return answer;
    }

    private boolean stepToPosition(BacklogDebugger backlog, int position) {
        if (position < 1) {
            return false;
        }
        if (!backlog.isSingleStepMode()) {
            return false;
        }
        if (backlog.getSuspendedBreakpointNodeIds().size() != 1) {
            return false;
        }
        String id = backlog.getSuspendedBreakpointNodeIds().iterator().next();
        Exchange exchange = backlog.getSuspendedExchange(id);
        if (exchange == null) {
            return false;
        }
        List<MessageHistory> list = exchange.getProperty(ExchangePropertyKey.MESSAGE_HISTORY, List.class);
        if (list == null) {
            return false;
        }
        int diff = position - list.size() + 1;
        if (diff <= 0) {
            return false;
        }

        StopWatch watch = new StopWatch();
        for (int i = 0; i < diff; i++) {
            // if there are no suspended then exit
            if (backlog.getSuspendedBreakpointNodeIds().isEmpty()) {
                return true;
            }
            // stop when we hit last
            id = backlog.getSuspendedBreakpointNodeIds().iterator().next();
            var msg = backlog.getSuspendedBreakpointMessage(id);
            if (msg.isLast()) {
                return true;
            }

            // go to next and wait for debugger to suspend again
            watch.restart();
            backlog.stepBreakpoint();
            while (backlog.isSingleStepMode() && backlog.getSuspendedBreakpointNodeIds().isEmpty()) {
                if (watch.taken() > 10000) {
                    return false;
                }
                try {
                    Thread.sleep(10);
                } catch (Exception e) {
                    // ignore
                }
            }
        }
        return true;
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        String command = optionString(options, COMMAND);
        String breakpoint = optionString(options, BREAKPOINT);
        int codeLimit = optionInt(options, CODE_LIMIT, 5);
        boolean history = optionBoolean(options, HISTORY, true);
        int num = optionInt(options, POSITION, 0);

        if (ObjectHelper.isNotEmpty(command)) {
            doCommand(command, breakpoint, num, options);
            Response empty = new Response(
                    null, null, null, null, null, null, null, null, null, null, null, null, null, null);
            return JsonRecordSupport.toJsonObject(empty);
        }

        String version = null;
        Boolean enabled = null;
        Boolean standby = null;
        Boolean suspendedMode = null;
        Long fallbackTimeout = null;
        String loggingLevel = null;
        Boolean includeExchangeProperties = null;
        Boolean includeFiles = null;
        Boolean includeStreams = null;
        Integer maxChars = null;
        Long debugCounter = null;
        Boolean singleStepMode = null;
        List<BreakpointEntry> breakpoints = null;
        List<Map<String, Object>> suspended = null;

        BacklogDebugger backlog = getCamelContext().hasService(BacklogDebugger.class);
        if (backlog != null) {
            version = getCamelContext().getVersion();
            enabled = backlog.isEnabled();
            standby = backlog.isStandby();
            suspendedMode = backlog.isSuspendMode();
            fallbackTimeout = backlog.getFallbackTimeout();
            loggingLevel = backlog.getLoggingLevel();
            includeExchangeProperties = backlog.isIncludeExchangeProperties();
            includeFiles = backlog.isBodyIncludeFiles();
            includeStreams = backlog.isBodyIncludeStreams();
            maxChars = backlog.getBodyMaxChars();
            debugCounter = backlog.getDebugCounter();
            singleStepMode = backlog.isSingleStepMode();

            List<BreakpointEntry> bps = new ArrayList<>();
            for (String n : backlog.getBreakpoints()) {
                boolean sus = backlog.getSuspendedBreakpointNodeIds().contains(n);
                bps.add(new BreakpointEntry(n, sus));
            }
            breakpoints = bps.isEmpty() ? null : bps;

            List<Map<String, Object>> susp = new ArrayList<>();
            for (String n : backlog.getSuspendedBreakpointNodeIds()) {
                BacklogTracerEventMessage t = backlog.getSuspendedBreakpointMessage(n);
                if (t != null) {
                    JsonObject to = (JsonObject) t.asJSon();

                    // enrich with source code +/- lines around location
                    int limit = codeLimit;
                    if (limit > 0) {
                        String rid = to.getString("routeId");
                        String loc = to.getString("location");
                        if (rid != null) {
                            JsonArray code = enrichSourceCode(rid, loc, limit);
                            if (code != null && !code.isEmpty()) {
                                to.put("code", code);
                            }
                        }
                    }
                    // enrich with message history
                    if (history) {
                        List<JsonObject> steps = enrichHistory(backlog, n);
                        if (!steps.isEmpty()) {
                            to.put("history", steps);
                        }
                    }
                    susp.add(to);
                }
            }
            suspended = susp.isEmpty() ? null : susp;
        }

        Response response = new Response(
                version, enabled, standby, suspendedMode, fallbackTimeout, loggingLevel, includeExchangeProperties,
                includeFiles, includeStreams, maxChars, debugCounter, singleStepMode, breakpoints, suspended);
        return JsonRecordSupport.toJsonObject(response);
    }

    private List<JsonObject> enrichHistory(BacklogDebugger backlog, String id) {
        List<JsonObject> arr = new ArrayList<>();

        Exchange exchange = backlog.getSuspendedExchange(id);
        if (exchange == null) {
            return arr;
        }
        List<MessageHistory> list = exchange.getProperty(ExchangePropertyKey.MESSAGE_HISTORY, List.class);
        if (list == null) {
            return arr;
        }

        int counter = 0;
        for (MessageHistory h : list) {
            JsonObject jo = new JsonObject();

            if (h.getNode() != null) {
                NamedRoute nr = CamelContextHelper.getRoute(h.getNode());
                if (nr != null) {
                    // skip debugging inside rest-dsl (just a tiny facade) or kamelets / route-templates
                    boolean skip = nr.isCreatedFromRest() || nr.isCreatedFromTemplate();
                    if (skip) {
                        continue;
                    }
                }
            }
            jo.put("index", counter++);
            if (h.getRouteId() != null) {
                jo.put("routeId", h.getRouteId());
            }
            jo.put("elapsed", h.getElapsed());
            if (h.getBodyType() != null) {
                jo.put("bodyType", h.getBodyType());
            }
            if (h.getBodySize() >= 0) {
                jo.put("bodySize", h.getBodySize());
            }
            jo.put("acceptDebugger", h.isAcceptDebugger());
            jo.put("skipOver", h.isDebugSkipOver());
            if (h.getNode() != null) {
                jo.put("nodeId", h.getNode().getId());
                jo.put("nodeShortName", h.getNode().getShortName());
                jo.put("nodeLabel", h.getNode().getLabel());
                jo.put("level", h.getNode().getLevel());
                if (h.getNode().getLocation() != null) {
                    String loc = h.getNode().getLocation();
                    // strip schema
                    if (loc.contains(":")) {
                        loc = StringHelper.after(loc, ":");
                    }
                    jo.put("location", loc);
                }
                if (h.getNode().getLineNumber() != -1) {
                    jo.put("line", h.getNode().getLineNumber());
                }
                String t = ConsoleHelper.loadSourceLine(getCamelContext(), h.getNode().getLocation(),
                        h.getNode().getLineNumber());
                if (t != null) {
                    jo.put("code", Jsoner.escape(t));
                }
            }
            arr.add(jo);
        }

        return arr;
    }

    private JsonArray enrichSourceCode(String routeId, String location, int lines) {
        Route route = getCamelContext().getRoute(routeId);
        if (route == null) {
            return null;
        }
        Resource resource = route.getSourceResource();
        if (resource == null) {
            return null;
        }

        JsonArray code = new JsonArray();

        location = StringHelper.afterLast(location, ":");
        int line = 0;
        try {
            if (location != null) {
                line = Integer.parseInt(location);
            }
            LineNumberReader reader = new LineNumberReader(resource.getReader());
            for (int i = 1; i <= line + lines; i++) {
                String t = reader.readLine();
                if (t != null) {
                    int low = line - lines + 2; // grab more of the following code than previous code (+2)
                    int high = line + lines + 1 + 2;
                    if (i >= low && i <= high) {
                        JsonObject c = new JsonObject();
                        c.put("line", i);
                        if (line == i) {
                            c.put("match", true);
                        }
                        c.put("code", Jsoner.escape(t));
                        code.add(c);
                    }
                }
            }
            IOHelper.close(reader);
        } catch (Exception e) {
            // ignore
        }

        return code;
    }
}
