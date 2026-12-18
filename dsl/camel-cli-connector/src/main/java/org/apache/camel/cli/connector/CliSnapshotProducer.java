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
package org.apache.camel.cli.connector;

import org.apache.camel.util.json.JsonObject;

/**
 * Collects the snapshots a transport periodically sends to the tool.
 * <p>
 * Each method returns <code>null</code> when the snapshot is not available (the dev console is not on the classpath).
 * The trace and receive snapshots return every message still held by Camel; a transport that sends them incrementally
 * keeps track of the last <code>uid</code> it has sent.
 * <p>
 * The methods may be called from another thread than {@link CliActionDispatcher}, while an action runs.
 *
 * @since 4.23
 */
public interface CliSnapshotProducer {

    /**
     * Status of the integration: runtime, context, routes, health, memory, and more.
     */
    JsonObject status() throws Exception;

    /**
     * The runtime section of the status (pid, platform, Java), cheap to collect.
     *
     * @since 4.23
     */
    default JsonObject runtime() throws Exception {
        return status().getMap("runtime");
    }

    /**
     * Traced messages (<code>traces</code> array, each with a <code>uid</code>).
     */
    JsonObject trace() throws Exception;

    /**
     * Debugger state.
     */
    JsonObject debug() throws Exception;

    /**
     * Message history of the last completed exchange.
     */
    JsonObject messageHistory() throws Exception;

    /**
     * Recent routing errors.
     */
    JsonObject errors() throws Exception;

    /**
     * Received messages (<code>messages</code> array, each with a <code>uid</code>).
     */
    JsonObject receive() throws Exception;

    /**
     * The last seconds of the timeline (what the routes did per second, the errors and the kept exchanges).
     */
    JsonObject timeline() throws Exception;
}
