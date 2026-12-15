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

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.Endpoint;
import org.apache.camel.component.jgroups.raft.utils.NopStateMachine;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.jgroups.raft.RaftHandle;
import org.jgroups.raft.StateMachine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Component providing support for JGroups-raft leader election and shared state machine implementation
 * ({@code org.jgroups.raft.RaftHandle}).
 */
@Component("jgroups-raft")
public class JGroupsRaftComponent extends DefaultComponent {
    private static final Logger LOG = LoggerFactory.getLogger(JGroupsRaftComponent.class);

    @UriParam
    @Metadata(defaultValue = "null",
              description = "To use a custom org.jgroups.raft.RaftHandle for all the endpoints of this component. When set,"
                            + " the raftId, channelProperties and stateMachine options are not used. The component closes"
                            + " its channel and its log when the component stops.")
    private RaftHandle raftHandle;
    @UriParam
    @Metadata(defaultValue = "NopStateMachine",
              description = "The org.jgroups.raft.StateMachine that applies the committed log entries, for the RaftHandle"
                            + " that each endpoint creates. The default NopStateMachine ignores the entries and returns an"
                            + " empty byte array. Not used when the raftHandle option is set.")
    private StateMachine stateMachine = new NopStateMachine();
    @UriParam
    @Metadata(required = true,
              description = "The Raft ID of this member, which also names the JChannel. A member whose ID is not in the"
                            + " members attribute of RAFT in the channel configuration is a Learner, which does not vote. If"
                            + " not set, the raft_id of the channel configuration is used. Not used when the raftHandle"
                            + " option is set.")
    private String raftId;
    @UriParam
    @Metadata(defaultValue = "raft.xml",
              description = "The JGroups XML configuration of the JChannel that each endpoint creates, as a file, a URL or a"
                            + " classpath resource. If not set, the raft.xml in the camel-jgroups-raft JAR is used, and a WARN"
                            + " is logged when an endpoint starts. That raft.xml is a sample for development and tests: it"
                            + " uses UDP multicast without authentication or encryption, and lists A as the only RAFT member."
                            + " In production, set your own configuration, with AUTH and SYM_ENCRYPT or ASYM_ENCRYPT, and the"
                            + " members of the cluster in the members attribute of RAFT. Not used when the raftHandle option"
                            + " is set.")
    private String channelProperties;

    // the connected producers and consumers of each RaftHandle that the endpoints did not create (such as the
    // raftHandle of this component), as several endpoints use such a handle
    private final Map<RaftHandle, Integer> sharedHandleUsers = new IdentityHashMap<>();
    // the handles that the endpoints did not create and connected, closed when this component stops
    private final Set<RaftHandle> sharedHandles = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Lock sharedHandleLock = new ReentrantLock();

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) {
        return new JGroupsRaftEndpoint(
                uri, remaining, this, raftId, channelProperties, stateMachine, raftHandle);
    }

    public RaftHandle getRaftHandle() {
        return raftHandle;
    }

    /**
     * To use a custom org.jgroups.raft.RaftHandle for all the endpoints of this component. When set, the raftId,
     * channelProperties and stateMachine options are not used. The component closes its channel and its log when the
     * component stops.
     */
    public void setRaftHandle(RaftHandle raftHandle) {
        this.raftHandle = raftHandle;
    }

    public StateMachine getStateMachine() {
        return stateMachine;
    }

    /**
     * The org.jgroups.raft.StateMachine that applies the committed log entries, for the RaftHandle that each endpoint
     * creates. The default NopStateMachine ignores the entries and returns an empty byte array. Not used when the
     * raftHandle option is set.
     */
    public void setStateMachine(StateMachine stateMachine) {
        this.stateMachine = stateMachine;
    }

    public String getRaftId() {
        return raftId;
    }

    /**
     * The Raft ID of this member, which also names the JChannel. A member whose ID is not in the members attribute of
     * RAFT in the channel configuration is a Learner, which does not vote. If not set, the raft_id of the channel
     * configuration is used. Not used when the raftHandle option is set.
     */
    public void setRaftId(String raftId) {
        this.raftId = raftId;
    }

    public String getChannelProperties() {
        return channelProperties;
    }

    /**
     * The JGroups XML configuration of the JChannel that each endpoint creates, as a file, a URL or a classpath
     * resource. If not set, the raft.xml in the camel-jgroups-raft JAR is used, and a WARN is logged when an endpoint
     * starts. That raft.xml is a sample for development and tests: it uses UDP multicast without authentication or
     * encryption, and lists A as the only RAFT member. In production, set your own configuration, with AUTH and
     * SYM_ENCRYPT or ASYM_ENCRYPT, and the members of the cluster in the members attribute of RAFT. Not used when the
     * raftHandle option is set.
     */
    public void setChannelProperties(String channelProperties) {
        this.channelProperties = channelProperties;
    }

    /**
     * Connects a RaftHandle that several endpoints can use, for a producer or a consumer of one of them.
     */
    void connectSharedHandle(RaftHandle sharedHandle, String clusterName) throws Exception {
        sharedHandleLock.lock();
        try {
            sharedHandle.channel().connect(clusterName);
            sharedHandleUsers.merge(sharedHandle, 1, Integer::sum);
            sharedHandles.add(sharedHandle);
        } finally {
            sharedHandleLock.unlock();
        }
    }

    /**
     * Disconnects a RaftHandle that several endpoints can use, when its last producer or consumer stops.
     */
    void disconnectSharedHandle(RaftHandle sharedHandle) {
        sharedHandleLock.lock();
        try {
            Integer users = sharedHandleUsers.get(sharedHandle);
            if (users == null) {
                return;
            }
            if (users > 1) {
                sharedHandleUsers.put(sharedHandle, users - 1);
            } else {
                sharedHandleUsers.remove(sharedHandle);
                LOG.trace("Disconnecting JGroupsraft Channel {}", sharedHandle.channel());
                sharedHandle.channel().disconnect();
            }
        } finally {
            sharedHandleLock.unlock();
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        List<RaftHandle> handles;
        sharedHandleLock.lock();
        try {
            handles = new ArrayList<>(sharedHandles);
            sharedHandleUsers.clear();
            sharedHandles.clear();
        } finally {
            sharedHandleLock.unlock();
        }
        // the raftHandle of the component is used by all its endpoints, so it is closed with the component, as is a
        // handle given to an endpoint
        if (raftHandle != null && !handles.contains(raftHandle)) {
            handles.add(raftHandle);
        }
        for (RaftHandle handle : handles) {
            // each handle is closed, also when closing another one fails
            try {
                if (handle.channel() != null) {
                    handle.channel().close();
                }
            } catch (Exception e) {
                LOG.warn("Error closing the channel of the RaftHandle {}: {}", handle, e.getMessage(), e);
            }
            try {
                if (handle.log() != null) {
                    handle.log().close();
                }
            } catch (Exception e) {
                LOG.warn("Error closing the log of the RaftHandle {}: {}", handle, e.getMessage(), e);
            }
        }
    }

    //TODO: implement a org.jgroups.protocols.raft.StateMachine as a Camel Consumer.
}
