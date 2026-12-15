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
package org.apache.camel.component.zookeepermaster;

import org.apache.camel.component.zookeepermaster.group.Group;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.curator.framework.CuratorFramework;

public abstract class ZookeeperComponentSupport extends DefaultComponent {

    private final ZookeeperGroupSupport zookeeperGroupSupport = new ZookeeperGroupSupport();

    // use for component documentation
    @Metadata(label = "advanced",
              description = "A started CuratorFramework client to connect to ZooKeeper with, instead of the client that the"
                            + " component creates from zooKeeperUrl, zooKeeperPassword and maximumConnectionTimeout."
                            + " When not set, a CuratorFramework bean named curator in the registry is used, if there is"
                            + " one. The component does not close a client it did not create.")
    private CuratorFramework curator;
    @Metadata(defaultValue = "10000",
              description = "The connection timeout, in milliseconds, of the CuratorFramework client that the component"
                            + " creates: how long a ZooKeeper operation waits for the connection to the ensemble before it"
                            + " fails with a connection loss. The session timeout is not set and stays at the Curator"
                            + " default (60 seconds). Not used when the curator option or a curator bean is used.")
    private int maximumConnectionTimeout = 10 * 1000;
    @Metadata(defaultValue = "localhost:2181",
              description = "The connect string of the ZooKeeper ensemble: a comma-separated list of host:port pairs,"
                            + " such as zk1:2181,zk2:2181,zk3:2181. When not set, the ZOOKEEPER_URL environment variable,"
                            + " then the ZK_CLIENT_SERVICE_HOST and ZK_CLIENT_SERVICE_PORT environment variables, then the"
                            + " zookeeper.url system property are used, and localhost:2181 at last. Not used when the"
                            + " curator option or a curator bean is used.")
    private String zooKeeperUrl;
    @Metadata(label = "security", security = "secret",
              description = "The password that the client authenticates to ZooKeeper with, using the digest scheme and the"
                            + " user name fabric (auth info fabric:password). When not set, the zookeeper.password system"
                            + " property is used. The znodes the component creates get the open ACL of Curator"
                            + " (world:anyone), so the password does not protect them. Not used when the curator option or"
                            + " a curator bean is used.")
    private String zooKeeperPassword;

    public Group<CamelNodeState> createGroup(String path) {
        return zookeeperGroupSupport.createGroup(path);
    }

    public CuratorFramework getCurator() {
        return zookeeperGroupSupport.getCurator();
    }

    /**
     * A started CuratorFramework client to connect to ZooKeeper with, instead of the client that the component creates
     * from zooKeeperUrl, zooKeeperPassword and maximumConnectionTimeout. When not set, a CuratorFramework bean named
     * curator in the registry is used, if there is one. The component does not close a client it did not create.
     */
    public void setCurator(CuratorFramework curator) {
        zookeeperGroupSupport.setCurator(curator);
    }

    public int getMaximumConnectionTimeout() {
        return zookeeperGroupSupport.getMaximumConnectionTimeout();
    }

    /**
     * The connection timeout, in milliseconds, of the CuratorFramework client that the component creates: how long a
     * ZooKeeper operation waits for the connection to the ensemble before it fails with a connection loss. The session
     * timeout is not set and stays at the Curator default (60 seconds). Not used when the curator option or a curator
     * bean is used.
     */
    public void setMaximumConnectionTimeout(int maximumConnectionTimeout) {
        zookeeperGroupSupport.setMaximumConnectionTimeout(maximumConnectionTimeout);
    }

    public String getZooKeeperUrl() {
        return zookeeperGroupSupport.getZooKeeperUrl();
    }

    /**
     * The connect string of the ZooKeeper ensemble: a comma-separated list of host:port pairs, such as
     * zk1:2181,zk2:2181,zk3:2181. When not set, the ZOOKEEPER_URL environment variable, then the ZK_CLIENT_SERVICE_HOST
     * and ZK_CLIENT_SERVICE_PORT environment variables, then the zookeeper.url system property are used, and
     * localhost:2181 at last. Not used when the curator option or a curator bean is used.
     */
    public void setZooKeeperUrl(String zooKeeperUrl) {
        zookeeperGroupSupport.setZooKeeperUrl(zooKeeperUrl);
    }

    public String getZooKeeperPassword() {
        return zookeeperGroupSupport.getZooKeeperPassword();
    }

    /**
     * The password that the client authenticates to ZooKeeper with, using the digest scheme and the user name fabric
     * (auth info fabric:password). When not set, the zookeeper.password system property is used. The znodes the
     * component creates get the open ACL of Curator (world:anyone), so the password does not protect them. Not used
     * when the curator option or a curator bean is used.
     */
    public void setZooKeeperPassword(String zooKeeperPassword) {
        zookeeperGroupSupport.setZooKeeperPassword(zooKeeperPassword);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        zookeeperGroupSupport.setCamelContext(getCamelContext());
        ServiceHelper.startService(zookeeperGroupSupport);
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        ServiceHelper.stopAndShutdownServices(zookeeperGroupSupport);
    }

}
