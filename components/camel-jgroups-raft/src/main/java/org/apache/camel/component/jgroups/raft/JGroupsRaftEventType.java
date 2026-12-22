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
package org.apache.camel.component.jgroups.raft;

/**
 * The values of the CamelJGroupsRaftEventType header. The consumer sends only LEADER and FOLLOWER (with
 * enableRoleChangeEvents).
 */
public enum JGroupsRaftEventType {
    LEADER,
    FOLLOWER,
    /**
     * @deprecated never sent: the log entries are applied by the StateMachine of the component (stateMachine option),
     *             not by the consumer. It will be removed in a future release.
     */
    @Deprecated
    APPLY,
    /**
     * @deprecated never sent: the snapshot is read by the StateMachine of the component (stateMachine option), not by
     *             the consumer. It will be removed in a future release.
     */
    @Deprecated
    READ_CONTENT_FROM,
    /**
     * @deprecated never sent: the snapshot is written by the StateMachine of the component (stateMachine option), not
     *             by the consumer. It will be removed in a future release.
     */
    @Deprecated
    WRITE_CONTENT_TO
}
