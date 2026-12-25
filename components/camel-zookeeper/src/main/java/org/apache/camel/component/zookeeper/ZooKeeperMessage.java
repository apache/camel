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

import java.util.Collections;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Message;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.DefaultMessage;
import org.apache.zookeeper.WatchedEvent;
import org.apache.zookeeper.data.Stat;

/**
 * <code>ZooKeeperMessage</code> is a {@link org.apache.camel.Message} representing interactions with a ZooKeeper
 * service. It contains a number of optional Header Constants that are used by the Producer and consumer mechanisms to
 * finely control these interactions.
 */
public class ZooKeeperMessage extends DefaultMessage {

    /**
     * The path of the znode. The producer writes or deletes the znode of this path instead of the path of the endpoint.
     * The consumer sets it to the path of the znode that the message comes from.
     */
    @Metadata(description = "The path of the znode. The producer writes or deletes the znode of this path instead of"
                            + " the path of the endpoint. The consumer sets it to the path of the znode that the message"
                            + " comes from.",
              javaType = "String")
    public static final String ZOOKEEPER_NODE = "CamelZooKeeperNode";
    /**
     * The version that the znode must have for the producer to write or delete it; with another version the exchange
     * fails with a BadVersionException. -1 matches any version. The consumer gives the version in the
     * CamelZookeeperStatistics header instead.
     */
    @Metadata(description = "The version that the znode must have for the producer to write or delete it; with another"
                            + " version the exchange fails with a BadVersionException. -1 matches any version. The"
                            + " consumer gives the version in the CamelZookeeperStatistics header instead.",
              javaType = "Integer", defaultValue = "-1")
    public static final String ZOOKEEPER_NODE_VERSION = "CamelZooKeeperVersion";

    public static final String ZOOKEEPER_ERROR_CODE = "CamelZooKeeperErrorCode";
    /**
     * The ACL of a znode that the producer creates (see the create option). The default Ids.OPEN_ACL_UNSAFE gives
     * anyone all permissions on the znode. Not used when the znode already exists, nor for the parent znodes that are
     * created, which always get OPEN_ACL_UNSAFE.
     */
    @Metadata(description = "The ACL of a znode that the producer creates (see the create option). The default"
                            + " Ids.OPEN_ACL_UNSAFE gives anyone all permissions on the znode. Not used when the znode"
                            + " already exists, nor for the parent znodes that are created, which always get"
                            + " OPEN_ACL_UNSAFE.",
              javaType = "List<org.apache.zookeeper.data.ACL>", defaultValue = "Ids.OPEN_ACL_UNSAFE")
    public static final String ZOOKEEPER_ACL = "CamelZookeeperAcl";
    /**
     * The create mode of a znode that the producer creates (see the create option), as a CreateMode or its name, such
     * as PERSISTENT. Only used when the createMode option is not set; no header means EPHEMERAL, and an unknown name
     * fails the exchange.
     */
    @Metadata(description = "The create mode of a znode that the producer creates (see the create option), as a"
                            + " CreateMode or its name, such as PERSISTENT. Only used when the createMode option is not"
                            + " set; no header means EPHEMERAL, and an unknown name fails the exchange.",
              javaType = "org.apache.zookeeper.CreateMode or String")
    public static final String ZOOKEEPER_CREATE_MODE = "CamelZookeeperCreateMode";
    /**
     * The Stat of the znode that ZooKeeper returned for the read or write, with the metadata of the znode such as its
     * version, data length, number of children and modification time. The consumer sets it for each message, and the
     * producer for an InOut exchange. It is empty for a znode that the producer created, and not set after a delete.
     */
    @Metadata(description = "The Stat of the znode that ZooKeeper returned for the read or write, with the metadata of"
                            + " the znode such as its version, data length, number of children and modification time."
                            + " The consumer sets it for each message, and the producer for an InOut exchange. It is"
                            + " empty for a znode that the producer created, and not set after a delete.",
              javaType = "org.apache.zookeeper.data.Stat")
    public static final String ZOOKEEPER_STATISTICS = "CamelZookeeperStatistics";
    /**
     * The type of the ZooKeeper watch event that made the consumer send this message, such as NodeCreated,
     * NodeDataChanged, NodeChildrenChanged or NodeDeleted. Not set when the consumer reads a znode that already existed
     * when it started.
     */
    @Metadata(description = "The type of the ZooKeeper watch event that made the consumer send this message, such as"
                            + " NodeCreated, NodeDataChanged, NodeChildrenChanged or NodeDeleted. Not set when the"
                            + " consumer reads a znode that already existed when it started.",
              javaType = "org.apache.zookeeper.Watcher.Event.EventType")
    public static final String ZOOKEEPER_EVENT_TYPE = "CamelZookeeperEventType";
    /**
     * The operation of the producer: DELETE deletes the znode, which fails with a NotEmptyException when it has child
     * znodes. Any other value, or no header, writes the body as the data of the znode.
     */
    @Metadata(label = "producer",
              description = "The operation of the producer: DELETE deletes the znode, which fails with a"
                            + " NotEmptyException when it has child znodes. Any other value, or no header, writes the"
                            + " body as the data of the znode.",
              javaType = "String")
    public static final String ZOOKEEPER_OPERATION = "CamelZookeeperOperation";

    public ZooKeeperMessage(CamelContext camelContext) {
        super(camelContext);
    }

    public ZooKeeperMessage(CamelContext camelContext, String node, Stat statistics, WatchedEvent watchedEvent) {
        this(camelContext, node, statistics, Collections.<String, Object> emptyMap(), watchedEvent);
    }

    public ZooKeeperMessage(CamelContext camelContext, String node, Stat statistics, Map<String, Object> headers) {
        this(camelContext, node, statistics, headers, null);
    }

    public ZooKeeperMessage(CamelContext camelContext, String node, Stat statistics, Map<String, Object> headers,
                            WatchedEvent watchedEvent) {
        super(camelContext);
        setHeaders(headers);
        this.setHeader(ZOOKEEPER_NODE, node);
        this.setHeader(ZOOKEEPER_STATISTICS, statistics);
        if (watchedEvent != null) {
            this.setHeader(ZOOKEEPER_EVENT_TYPE, watchedEvent.getType());
        }
    }

    public static Stat getStatistics(Message message) {
        Stat stats = null;
        if (message != null) {
            stats = message.getHeader(ZOOKEEPER_STATISTICS, Stat.class);
        }
        return stats;
    }

    public static String getPath(Message message) {
        String path = null;
        if (message != null) {
            path = message.getHeader(ZOOKEEPER_NODE, String.class);
        }
        return path;
    }

    @Override
    public DefaultMessage newInstance() {
        return new ZooKeeperMessage(getCamelContext());
    }
}
