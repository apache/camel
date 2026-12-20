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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.util.Map;

class TraceEntry implements StepOrder.Step {
    String pid;
    String uid;
    String exchangeId;
    String timestamp;
    String routeId;
    String nodeId;
    String nodeShortName;
    String nodeLabel;
    String location;
    String processor;
    String direction;
    String status;
    String threadName;
    boolean first;
    boolean last;
    boolean failed;
    boolean remoteEndpoint;
    boolean stubEndpoint;
    int nodeLevel;
    long elapsed;
    long epochMs;
    String body;
    String bodyType;
    /** The body as JSON when it was data (a Map or a List), from Camel 4.25 on (CAMEL-28612); else null. */
    String bodyJson;
    long bodySize = -1;
    String bodyPreview;
    Map<String, Object> headers;
    Map<String, String> headerTypes;
    Map<String, Object> exchangeProperties;
    Map<String, String> exchangePropertyTypes;
    Map<String, Object> exchangeVariables;
    Map<String, String> exchangeVariableTypes;
    String exception;
    int inlineDepth;

    @Override
    public String exchangeId() {
        return exchangeId;
    }

    @Override
    public boolean isFirst() {
        return first;
    }

    @Override
    public String routeId() {
        return routeId;
    }

    @Override
    public String nodeLabel() {
        return nodeLabel;
    }

    @Override
    public String nodeShortName() {
        return nodeShortName;
    }

    @Override
    public void setInlineDepth(int depth) {
        inlineDepth = depth;
    }
}
