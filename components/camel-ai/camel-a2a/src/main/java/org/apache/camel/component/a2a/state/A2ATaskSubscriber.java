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
package org.apache.camel.component.a2a.state;

import org.apache.camel.component.a2a.model.StreamResponse;

/**
 * Subscriber interface for receiving task update events from the {@link A2ATaskStore}. Implementations handle specific
 * delivery mechanisms such as SSE streaming or push webhooks.
 */
public interface A2ATaskSubscriber {

    /**
     * Called when a task event occurs (status update, artifact update, or message).
     * <p>
     * Camel delivers committed events in order for each task. A write can return while another thread is delivering an
     * earlier event. Return promptly: a blocked callback delays later events and stream closure for that task.
     * Different tasks can invoke the same subscriber concurrently.
     *
     * @param taskId the task ID
     * @param event  the stream response event
     */
    void onEvent(String taskId, StreamResponse event);
}
