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
package org.apache.camel.component.consul.cluster;

import java.time.Duration;
import java.time.temporal.ChronoUnit;

import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.JdkService;
import org.apache.camel.support.cluster.AbstractCamelClusterService;
import org.apache.camel.support.jsse.SSLContextParameters;
import org.apache.camel.util.ObjectHelper;

@JdkService("cluster-service-consul")
@Metadata(label = "bean",
          description = "Elects a leader among the cluster members with a lock on a key of the Consul key/value store, held"
                        + " by a Consul session of each member.",
          annotations = { "interfaceName=org.apache.camel.cluster.CamelClusterService" })
@Configurer(metadataOnly = true)
public final class ConsulClusterService extends AbstractCamelClusterService<ConsulClusterView> {

    @Metadata(description = "The id of this cluster service. Consul identifies the cluster members and the leader by the ids"
                            + " of their Consul sessions, not by this id.",
              required = true)
    private String id;
    @Metadata(description = "The URL of the Consul agent, such as http://localhost:8500 (the default of the Consul client"
                            + " when not set). Use an https URL to connect with sslContextParameters.")
    private String url;
    @Metadata(description = "The key prefix in the Consul key/value store under which each cluster namespace has its lock"
                            + " key, named rootPath/namespace.",
              defaultValue = "/camel")
    private String rootPath;
    @Metadata(description = "The datacenter passed to all Consul operations: the blocking watch query that watches"
                            + " the lock key, session operations (createSession, renewSession, destroySession),"
                            + " and key-value operations (acquireLock, releaseLock). When not set, the datacenter"
                            + " of the Consul agent is used. Consul sessions are local to a datacenter, so this"
                            + " option must name the same datacenter as the Consul agent's node. Setting it to a"
                            + " remote datacenter will cause session creation to fail.")
    private String datacenter;
    @Metadata(label = "security", description = "The SSL configuration of the HTTPS connection to the Consul agent.")
    private SSLContextParameters sslContextParameters;
    @Metadata(label = "security",
              description = "The ACL token that the client sends with each request to Consul, in the X-Consul-Token header.",
              security = "secret")
    private String aclToken;
    @Metadata(label = "security",
              description = "The user name for HTTP basic authentication to the Consul agent. Used only together with"
                            + " password.",
              security = "secret")
    private String userName;
    @Metadata(label = "security",
              description = "The password for HTTP basic authentication to the Consul agent. Used only together with"
                            + " userName.",
              security = "secret")
    private String password;
    @Metadata(description = "The connect timeout in milliseconds of the HTTP client. When not set or 0, the default of the"
                            + " OkHttp client (10 seconds) applies.")
    private int connectTimeout;
    @Metadata(label = "advanced",
              description = "The read timeout in milliseconds of the HTTP client. When not set or 0, the default of the"
                            + " OkHttp client (10 seconds) applies; the Consul client extends it for the blocking query"
                            + " that watches the lock key.")
    private int readTimeout;
    @Metadata(label = "advanced",
              description = "The write timeout in milliseconds of the HTTP client. When not set or 0, the default of the"
                            + " OkHttp client (10 seconds) applies.")
    private int writeTimeout;
    @Metadata(description = "The time to live in seconds of the Consul session of this member. When the session is not"
                            + " renewed within it, Consul invalidates the session and releases the lock it holds, so another"
                            + " member can take the leadership. Consul accepts 10 to 86400 seconds.",
              defaultValue = "60")
    private int sessionTtl;
    @Metadata(description = "The lock delay in seconds of the Consul session: after Consul invalidates the session, no"
                            + " session can acquire the lock it held for this time. Consul accepts 0 to 60 seconds.",
              defaultValue = "5")
    private int sessionLockDelay;
    @Metadata(description = "The time in seconds to wait before watching again after a failed query. The session is renewed"
                            + " before each watch attempt, so keep it well below sessionTtl.",
              defaultValue = "5")
    private int sessionRefreshInterval;
    @Metadata(label = "advanced",
              description = "The wait time in seconds of the blocking query that watches the lock key. The session is"
                            + " renewed after each answer; keep it well below sessionTtl.",
              defaultValue = "10")
    private int blockSeconds;
    @Metadata(label = "advanced",
              description = "An existing configuration (ConsulClusterConfiguration). When set, the other options of this"
                            + " cluster service are not used.")
    private ConsulClusterConfiguration configuration;

    public ConsulClusterService() {
    }

    public ConsulClusterService(ConsulClusterConfiguration configuration) {
        this.configuration = configuration.copy();
    }

    // *********************************************
    // Properties
    // *********************************************

    @Override
    public String getId() {
        return super.getId();
    }

    @Override
    public void setId(String id) {
        this.id = id;
        super.setId(id);
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getRootPath() {
        return rootPath;
    }

    public void setRootPath(String rootPath) {
        this.rootPath = rootPath;
    }

    public String getDatacenter() {
        return datacenter;
    }

    public void setDatacenter(String datacenter) {
        this.datacenter = datacenter;
    }

    public SSLContextParameters getSslContextParameters() {
        return sslContextParameters;
    }

    public void setSslContextParameters(SSLContextParameters sslContextParameters) {
        this.sslContextParameters = sslContextParameters;
    }

    public String getAclToken() {
        return aclToken;
    }

    public void setAclToken(String aclToken) {
        this.aclToken = aclToken;
    }

    public String getUserName() {
        return userName;
    }

    public void setUserName(String userName) {
        this.userName = userName;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public int getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(int connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public int getReadTimeout() {
        return readTimeout;
    }

    public void setReadTimeout(int readTimeout) {
        this.readTimeout = readTimeout;
    }

    public int getWriteTimeout() {
        return writeTimeout;
    }

    public void setWriteTimeout(int writeTimeout) {
        this.writeTimeout = writeTimeout;
    }

    public int getSessionTtl() {
        return sessionTtl;
    }

    public void setSessionTtl(int sessionTtl) {
        this.sessionTtl = sessionTtl;
    }

    public int getSessionLockDelay() {
        return sessionLockDelay;
    }

    public void setSessionLockDelay(int sessionLockDelay) {
        this.sessionLockDelay = sessionLockDelay;
    }

    public int getSessionRefreshInterval() {
        return sessionRefreshInterval;
    }

    public void setSessionRefreshInterval(int sessionRefreshInterval) {
        this.sessionRefreshInterval = sessionRefreshInterval;
    }

    public int getBlockSeconds() {
        return blockSeconds;
    }

    public void setBlockSeconds(int blockSeconds) {
        this.blockSeconds = blockSeconds;
    }

    public ConsulClusterConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(ConsulClusterConfiguration configuration) {
        this.configuration = configuration;
    }

    // *********************************************
    //
    // *********************************************

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (configuration == null) {
            configuration = new ConsulClusterConfiguration();
            if (rootPath != null) {
                configuration.setRootPath(rootPath);
            }
            configuration.setUrl(url);
            configuration.setDatacenter(datacenter);
            configuration.setSslContextParameters(sslContextParameters);
            configuration.setAclToken(aclToken);
            configuration.setUserName(userName);
            configuration.setPassword(password);
            if (connectTimeout > 0) {
                configuration.setConnectTimeout(Duration.of(connectTimeout, ChronoUnit.MILLIS));
            }
            if (readTimeout > 0) {
                configuration.setReadTimeout(Duration.of(readTimeout, ChronoUnit.MILLIS));
            }
            if (writeTimeout > 0) {
                configuration.setWriteTimeout(Duration.of(writeTimeout, ChronoUnit.MILLIS));
            }
            if (sessionTtl != 0) {
                configuration.setSessionTtl(sessionTtl);
            }
            if (sessionLockDelay != 0) {
                configuration.setSessionLockDelay(sessionLockDelay);
            }
            if (sessionRefreshInterval != 0) {
                configuration.setSessionRefreshInterval(sessionRefreshInterval);
            }
            if (blockSeconds != 0) {
                configuration.setBlockSeconds(blockSeconds);
            }
        }
    }

    @Override
    protected ConsulClusterView createView(String namespace) throws Exception {
        // Validate parameters
        ObjectHelper.notNull(getCamelContext(), "Camel Context");
        ObjectHelper.notNull(configuration.getRootPath(), "Consul root path");

        return new ConsulClusterView(this, configuration, namespace);
    }
}
