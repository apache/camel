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

import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

/**
 * <code>ZookeeperConfiguration</code> encapsulates the configuration used to interact with a ZooKeeper cluster. Most
 * typically it is parsed from endpoint uri but may also be configured programmatically and applied to a
 * {@link ZooKeeperComponent}. A copy of this component's configuration will be injected into any
 * {@link ZooKeeperEndpoint}s the component creates.
 */
@UriParams
public class ZooKeeperConfiguration implements Cloneable {

    @UriPath(description = "The ZooKeeper servers to connect to, as a comma-separated list of host:port, such as"
                           + " zk1:2181,zk2:2181. The ZooKeeper client uses port 2181 for a host without a port.")
    @Metadata(required = true)
    private String serverUrls;
    private List<String> servers;
    @UriPath(description = "The absolute path of the znode, such as /camel/config. The consumer reads and watches this"
                           + " znode; the producer writes or deletes it, unless the CamelZooKeeperNode header names"
                           + " another path.")
    @Metadata(required = true)
    private String path;
    @UriParam(defaultValue = "5000",
              description = "The ZooKeeper session timeout in milliseconds that the client asks for: when the servers"
                            + " hear nothing from the client for this long, the session expires and its ephemeral znodes"
                            + " are deleted. The server keeps the value within its bounds, by default 2 to 20 times its"
                            + " tickTime. The client also derives its connect timeout per server (this value divided by"
                            + " the number of servers) and its read timeout (two thirds of this value) from it. How long"
                            + " Camel waits for the client to connect is set by connectTimeout.")
    private int timeout = 5000;
    @UriParam(defaultValue = "10000",
              description = "How long, in milliseconds, to wait for the connection to the ZooKeeper servers, at start and"
                            + " after a session expired, before failing. At start the route fails to start. After a"
                            + " session expired, the exchange of the producer fails, and the consumer tries again after"
                            + " the backoff. 0 or less fails at startup.")
    private int connectTimeout = 10000;
    @UriParam(label = "consumer", defaultValue = "5000",
              description = "The delay in milliseconds after the consumer failed to read or watch the znode (for"
                            + " example because the session expired) before it starts again: it opens a new session"
                            + " when the previous one can no longer be used, and reads the znode again.")
    private long backoff = 5000;
    @UriParam(label = "consumer",
              description = "Whether the consumer keeps watching the znode: it sends the data (or the child list) again"
                            + " each time it changes, and after a delete it waits for the znode to be created again."
                            + " Without it, the consumer sends the data (or the child list) once, waiting for the znode"
                            + " to be created if it does not exist yet; only a delete of the znode before its next change"
                            + " still sends a message (see sendEmptyMessageOnDelete).")
    private boolean repeat;
    @UriParam(description = "Whether to use the names of the child znodes (a List of String) instead of the data. The"
                            + " consumer sends the child names of the znode, and with repeat again each time a child is"
                            + " created or deleted. The producer, for an InOut exchange, sets the body to the child names"
                            + " of the endpoint path after the write or delete.")
    private boolean listChildren;
    @UriParam(label = "producer",
              description = "Whether the producer creates the znode when a write finds that it does not exist. The new"
                            + " znode gets the body as data, the create mode of the createMode option (or of the"
                            + " CamelZookeeperCreateMode header) and the ACL of the"
                            + " CamelZookeeperAcl header (by default OPEN_ACL_UNSAFE, which gives anyone all"
                            + " permissions). Missing parent znodes are created as PERSISTENT znodes with OPEN_ACL_UNSAFE."
                            + " A DELETE never creates a znode.")
    private boolean create;
    @UriParam(label = "producer", enums = "PERSISTENT,PERSISTENT_SEQUENTIAL,EPHEMERAL,EPHEMERAL_SEQUENTIAL",
              defaultValue = "EPHEMERAL",
              description = "The create mode of a znode that the producer creates (see create). An EPHEMERAL znode is"
                            + " deleted when the session of the endpoint ends, such as when the route stops; with a"
                            + " SEQUENTIAL mode ZooKeeper appends a sequence number to the name, and each write creates"
                            + " a new znode. When this option is not set, the CamelZookeeperCreateMode header decides,"
                            + " and EPHEMERAL is used when there is no header either. An unknown mode fails the"
                            + " start of the endpoint.")
    private String createMode;
    @UriParam(label = "consumer", defaultValue = "true",
              description = "Whether the consumer sends a message without a body when the znode is deleted, with the"
                            + " CamelZookeeperEventType header set to NodeDeleted. Does not apply with listChildren.")
    private boolean sendEmptyMessageOnDelete = true;

    public void addZookeeperServer(String server) {
        if (servers == null) {
            servers = new ArrayList<>();
        }
        servers.add(server);
    }

    public ZooKeeperConfiguration copy() {
        try {
            ZooKeeperConfiguration answer = (ZooKeeperConfiguration) clone();
            // each copy has its own list, so the hosts of one endpoint URI are not added to the shared configuration
            if (servers != null) {
                answer.servers = new ArrayList<>(servers);
            }
            return answer;
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    public List<String> getServers() {
        return servers;
    }

    public String getServerUrls() {
        if (servers != null) {
            StringJoiner serversBuilder = new StringJoiner(",");
            for (String server : servers) {
                serversBuilder.add(server);
            }
            return serversBuilder.toString();
        }
        return null;
    }

    /**
     * The zookeeper server hosts
     */
    public void setServers(List<String> servers) {
        this.servers = servers;
    }

    public int getTimeout() {
        return timeout;
    }

    /**
     * The ZooKeeper session timeout in milliseconds that the client asks for: when the servers hear nothing from the
     * client for this long, the session expires and its ephemeral znodes are deleted. The server keeps the value within
     * its bounds, by default 2 to 20 times its tickTime. The client also derives its connect timeout per server (this
     * value divided by the number of servers) and its read timeout (two thirds of this value) from it. How long Camel
     * waits for the client to connect is set by connectTimeout.
     */
    public void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    public int getConnectTimeout() {
        return connectTimeout;
    }

    /**
     * How long, in milliseconds, to wait for the connection to the ZooKeeper servers, at start and after a session
     * expired, before failing. At start the route fails to start. After a session expired, the exchange of the producer
     * fails, and the consumer tries again after the backoff. 0 or less fails at startup.
     */
    public void setConnectTimeout(int connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public boolean isListChildren() {
        return listChildren;
    }

    /**
     * Whether to use the names of the child znodes (a List of String) instead of the data. The consumer sends the child
     * names of the znode, and with repeat again each time a child is created or deleted. The producer, for an InOut
     * exchange, sets the body to the child names of the endpoint path after the write or delete.
     */
    public void setListChildren(boolean listChildren) {
        this.listChildren = listChildren;
    }

    public String getConnectString() {
        StringBuilder b = new StringBuilder();
        for (String server : servers) {
            b.append(server).append(",");
        }
        b.setLength(b.length() - 1);
        return b.toString();
    }

    /**
     * The absolute path of the znode, such as /camel/config. The consumer reads and watches this znode; the producer
     * writes or deletes it, unless the CamelZooKeeperNode header names another path.
     */
    public void setPath(String path) {
        this.path = path;
    }

    public String getPath() {
        return path;
    }

    public boolean isRepeat() {
        return repeat;
    }

    /**
     * Whether the consumer keeps watching the znode: it sends the data (or the child list) again each time it changes,
     * and after a delete it waits for the znode to be created again. Without it, the consumer sends the data (or the
     * child list) once, waiting for the znode to be created if it does not exist yet; only a delete of the znode before
     * its next change still sends a message (see sendEmptyMessageOnDelete).
     */
    public void setRepeat(boolean repeat) {
        this.repeat = repeat;
    }

    public long getBackoff() {
        return backoff;
    }

    /**
     * The delay in milliseconds after the consumer failed to read or watch the znode (for example because the session
     * expired) before it starts again: it opens a new session when the previous one can no longer be used, and reads
     * the znode again.
     */
    public void setBackoff(long backoff) {
        this.backoff = backoff;
    }

    public boolean isCreate() {
        return create;
    }

    /**
     * Whether the producer creates the znode when a write finds that it does not exist. The new znode gets the body as
     * data, the create mode of the createMode option (or of the CamelZookeeperCreateMode header) and the ACL of the
     * CamelZookeeperAcl header (by default OPEN_ACL_UNSAFE, which gives anyone all permissions). Missing parent znodes
     * are created as PERSISTENT znodes with OPEN_ACL_UNSAFE. A DELETE never creates a znode.
     */
    public void setCreate(boolean shouldCreate) {
        this.create = shouldCreate;
    }

    public String getCreateMode() {
        return createMode;
    }

    /**
     * The create mode of a znode that the producer creates (see create). An EPHEMERAL znode is deleted when the session
     * of the endpoint ends, such as when the route stops; with a SEQUENTIAL mode ZooKeeper appends a sequence number to
     * the name, and each write creates a new znode. When this option is not set, the CamelZookeeperCreateMode header
     * decides, and EPHEMERAL is used when there is no header either. An unknown mode fails the start of the endpoint.
     */
    public void setCreateMode(String createMode) {
        this.createMode = createMode;
    }

    public boolean isSendEmptyMessageOnDelete() {
        return sendEmptyMessageOnDelete;
    }

    /**
     * Whether the consumer sends a message without a body when the znode is deleted, with the CamelZookeeperEventType
     * header set to NodeDeleted. Does not apply with listChildren.
     */
    public void setSendEmptyMessageOnDelete(boolean sendEmptyMessageOnDelete) {
        this.sendEmptyMessageOnDelete = sendEmptyMessageOnDelete;
    }

}
