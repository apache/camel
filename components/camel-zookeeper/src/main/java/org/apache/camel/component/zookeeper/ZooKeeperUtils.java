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
package org.apache.camel.component.zookeeper;

import java.util.List;

import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.component.zookeeper.operations.WatchedEventProvider;
import org.apache.camel.component.zookeeper.operations.ZooKeeperOperation;
import org.apache.zookeeper.CreateMode;
import org.apache.zookeeper.WatchedEvent;
import org.apache.zookeeper.ZooDefs.Ids;
import org.apache.zookeeper.data.ACL;

/**
 * <code>ZooKeeperUtils</code> contains static utility functions mostly for retrieving optional message properties from
 * Message headers.
 */
public final class ZooKeeperUtils {

    private static final String VALID_MODES
            = ": use PERSISTENT, PERSISTENT_SEQUENTIAL, EPHEMERAL or EPHEMERAL_SEQUENTIAL";

    private ZooKeeperUtils() {
    }

    /**
     * Pulls a createMode flag from the header keyed by {@link ZooKeeperMessage#ZOOKEEPER_CREATE_MODE} in the given
     * message and attempts to parse a {@link CreateMode} from it.
     *
     * @param  message                  the message that may contain a ZOOKEEPER_CREATE_MODE header.
     * @return                          the parsed {@link CreateMode}, or the default mode if there is no header.
     * @throws IllegalArgumentException if the header is not a {@link CreateMode} or the name of one
     */
    public static CreateMode getCreateMode(Message message, CreateMode defaultMode) {
        Object value = message.getHeader(ZooKeeperMessage.ZOOKEEPER_CREATE_MODE);
        if (value == null) {
            return defaultMode;
        }
        CreateMode mode = null;
        try {
            mode = message.getHeader(ZooKeeperMessage.ZOOKEEPER_CREATE_MODE, CreateMode.class);
        } catch (Exception e) {
            // not the name of a create mode, reported below
        }
        if (mode == null) {
            throw new IllegalArgumentException(
                    "Unknown create mode '" + value + "' in header " + ZooKeeperMessage.ZOOKEEPER_CREATE_MODE + VALID_MODES);
        }
        return mode;
    }

    /**
     * Parses the name of a {@link CreateMode}.
     *
     * @param  modeHeader               the name of the mode, such as PERSISTENT
     * @return                          the parsed {@link CreateMode}, or the default mode if the name is null.
     * @throws IllegalArgumentException if the name is not the name of a {@link CreateMode}
     */
    public static CreateMode getCreateModeFromString(String modeHeader, CreateMode defaultMode) {
        if (modeHeader == null) {
            return defaultMode;
        }
        try {
            return CreateMode.valueOf(modeHeader);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown create mode '" + modeHeader + "'" + VALID_MODES, e);
        }
    }

    /**
     * Pulls the target node from the header keyed by {@link ZooKeeperMessage#ZOOKEEPER_NODE}. This node is then
     * typically used in place of the configured node extracted from the endpoint uri.
     *
     * @param  message the message that may contain a ZOOKEEPER_NODE header.
     * @return         the node property or null if the header was null
     */
    public static String getNodeFromMessage(Message message, String defaultNode) {
        return getZookeeperProperty(message, ZooKeeperMessage.ZOOKEEPER_NODE, defaultNode, String.class);
    }

    public static Integer getVersionFromMessage(Message message) {
        return getZookeeperProperty(message, ZooKeeperMessage.ZOOKEEPER_NODE_VERSION, -1, Integer.class);
    }

    /**
     * The body of the message as the data to store in a znode. A null body is stored as no data; a body that cannot be
     * converted to bytes fails rather than storing no data.
     *
     * @throws InvalidPayloadException if the body cannot be converted to bytes
     */
    public static byte[] getPayloadFromExchange(Exchange exchange) throws InvalidPayloadException {
        Message in = exchange.getIn();
        return in.getBody() == null ? null : in.getMandatoryBody(byte[].class);
    }

    @SuppressWarnings("unchecked")
    public static List<ACL> getAclListFromMessage(Message in) {
        return getZookeeperProperty(in, ZooKeeperMessage.ZOOKEEPER_ACL, Ids.OPEN_ACL_UNSAFE, List.class);
    }

    public static <T> T getZookeeperProperty(Message m, String propertyName, T defaultValue, Class<? extends T> type) {
        T value = m.getHeader(propertyName, type);
        if (value == null) {
            value = defaultValue;
        }
        return value;
    }

    public static WatchedEvent getWatchedEvent(ZooKeeperOperation<?> zooKeeperOperation) {
        WatchedEvent watchedEvent = null;
        if (zooKeeperOperation instanceof WatchedEventProvider watchedEventProvider) {
            watchedEvent = watchedEventProvider.getWatchedEvent();
        }
        return watchedEvent;
    }

    public static boolean hasWatchedEvent(ZooKeeperOperation<?> zooKeeperOperation) {
        return getWatchedEvent(zooKeeperOperation) != null;
    }
}
