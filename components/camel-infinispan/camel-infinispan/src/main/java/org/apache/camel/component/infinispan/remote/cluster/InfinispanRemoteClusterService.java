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
package org.apache.camel.component.infinispan.remote.cluster;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.camel.component.infinispan.cluster.InfinispanClusterService;
import org.apache.camel.component.infinispan.cluster.InfinispanClusterView;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.JdkService;
import org.apache.camel.util.ObjectHelper;
import org.infinispan.client.hotrod.RemoteCacheManager;
import org.infinispan.client.hotrod.configuration.Configuration;

@JdkService("cluster-service-infinispan")
@Metadata(label = "bean",
          description = "Elects a leader among the cluster members with a leader key in a cache of a remote Infinispan"
                        + " server, accessed with the Hot Rod client, the cache named after the cluster namespace.",
          annotations = { "interfaceName=org.apache.camel.cluster.CamelClusterService" })
@Configurer(metadataOnly = true)
public class InfinispanRemoteClusterService extends InfinispanClusterService {

    @Metadata(description = "The id of this cluster member, stored as the value of the leader key of the cache while this"
                            + " member is the leader. Must be unique among the cluster members: two members"
                            + " with the same id can be the leader at the same time. A random id is generated when not set.")
    private String id;
    @Metadata(label = "advanced",
              description = "The location of a Hot Rod client properties file for the RemoteCacheManager that the cluster"
                            + " service creates, read from the classpath unless it has a prefix such as file:. Not used when"
                            + " cacheContainer or cacheContainerConfiguration is set.",
              supportFileReference = true)
    private String configurationUri;
    @Metadata(label = "advanced",
              description = "An existing configuration (InfinispanRemoteClusterConfiguration). When set, the other options"
                            + " of this cluster service, except id, are not used.")
    private InfinispanRemoteClusterConfiguration configuration;
    @Metadata(description = "An existing org.infinispan.client.hotrod.RemoteCacheManager to get the caches from. When set,"
                            + " the cluster service does not create a RemoteCacheManager, so the hosts, secure, username,"
                            + " password, saslMechanism, securityRealm, securityServerName, cacheContainerConfiguration,"
                            + " configurationUri and configurationProperties options are not used, and it does not stop it.")
    private RemoteCacheManager cacheContainer;
    @Metadata(label = "advanced",
              description = "The org.infinispan.client.hotrod.configuration.Configuration of the RemoteCacheManager that the"
                            + " cluster service creates when cacheContainer is not set. When set, the hosts, secure, username,"
                            + " password, saslMechanism, securityRealm, securityServerName, configurationUri and"
                            + " configurationProperties options are not used.")
    private Configuration cacheContainerConfiguration;
    @Metadata(description = "The lifespan of the leader key and of the membership entry of this member in the cache; they"
                            + " are refreshed every half lifespan, so a leader that stops refreshing loses the leadership when"
                            + " its key expires. In the unit of lifespanTimeUnit, must be greater than 0.",
              defaultValue = "30")
    private long lifespan;
    @Metadata(description = "The time unit of lifespan.", defaultValue = "SECONDS",
              enums = "NANOSECONDS,MICROSECONDS,MILLISECONDS,SECONDS,MINUTES,HOURS,DAYS")
    private TimeUnit lifespanTimeUnit;
    @Metadata(description = "The Hot Rod servers to connect to, as host or host:port separated by semicolons, for example"
                            + " server1:11222;server2:11222. The port defaults to 11222. Not used when cacheContainer or"
                            + " cacheContainerConfiguration is set.")
    private String hosts;
    @Metadata(label = "security",
              description = "Whether the Hot Rod client authenticates with the Infinispan server, with the username and"
                            + " password options, which are then required, and the saslMechanism, securityRealm and"
                            + " securityServerName options. Not used when cacheContainer or cacheContainerConfiguration is"
                            + " set.")
    private boolean secure;
    @Metadata(label = "security",
              description = "The username to authenticate with the Infinispan server. Only used when secure is true.")
    private String username;
    @Metadata(label = "security",
              description = "The password to authenticate with the Infinispan server. Only used when secure is true.",
              security = "secret")
    private String password;
    @Metadata(label = "security",
              description = "The server name of the SASL authentication. If not set, the Hot Rod client uses infinispan."
                            + " Only used when secure is true.")
    private String securityServerName;
    @Metadata(label = "security",
              description = "The SASL mechanism of the authentication, for example SCRAM-SHA-512. If not set, the Hot Rod"
                            + " client uses SCRAM-SHA-256. Only used when secure is true.")
    private String saslMechanism;
    @Metadata(label = "security",
              description = "The name of the security realm of the user. If not set, the Hot Rod client uses default. Only"
                            + " used when secure is true.")
    private String securityRealm;
    @Metadata(label = "advanced",
              description = "Hot Rod client configuration properties for the RemoteCacheManager that the cluster service"
                            + " creates, for example socket_timeout=15000. The prefix infinispan.client.hotrod. is added to a"
                            + " key that does not have it. They take precedence over the properties of the configurationUri"
                            + " file. Not used when cacheContainer or cacheContainerConfiguration is set.")
    private Map<String, String> configurationProperties;

    public InfinispanRemoteClusterService() {
    }

    public InfinispanRemoteClusterService(InfinispanRemoteClusterConfiguration configuration) {
        this.configuration = configuration.clone();
    }

    // *********************************************
    // Properties
    // *********************************************

    @Override
    public void setId(String id) {
        super.setId(id);
        this.id = id;
    }

    @Override
    public String getId() {
        return super.getId();
    }

    public String getConfigurationUri() {
        return configurationUri;
    }

    public void setConfigurationUri(String configurationUri) {
        this.configurationUri = configurationUri;
    }

    public InfinispanRemoteClusterConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(InfinispanRemoteClusterConfiguration configuration) {
        this.configuration = configuration;
    }

    public RemoteCacheManager getCacheContainer() {
        return cacheContainer;
    }

    public void setCacheContainer(RemoteCacheManager cacheContainer) {
        this.cacheContainer = cacheContainer;
    }

    public Configuration getCacheContainerConfiguration() {
        return cacheContainerConfiguration;
    }

    public void setCacheContainerConfiguration(Configuration cacheContainerConfiguration) {
        this.cacheContainerConfiguration = cacheContainerConfiguration;
    }

    public long getLifespan() {
        return lifespan;
    }

    public void setLifespan(long lifespan) {
        this.lifespan = lifespan;
    }

    public TimeUnit getLifespanTimeUnit() {
        return lifespanTimeUnit;
    }

    public void setLifespanTimeUnit(TimeUnit lifespanTimeUnit) {
        this.lifespanTimeUnit = lifespanTimeUnit;
    }

    public String getHosts() {
        return hosts;
    }

    public void setHosts(String hosts) {
        this.hosts = hosts;
    }

    public boolean isSecure() {
        return secure;
    }

    public void setSecure(boolean secure) {
        this.secure = secure;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getSecurityServerName() {
        return securityServerName;
    }

    public void setSecurityServerName(String securityServerName) {
        this.securityServerName = securityServerName;
    }

    public String getSaslMechanism() {
        return saslMechanism;
    }

    public void setSaslMechanism(String saslMechanism) {
        this.saslMechanism = saslMechanism;
    }

    public String getSecurityRealm() {
        return securityRealm;
    }

    public void setSecurityRealm(String securityRealm) {
        this.securityRealm = securityRealm;
    }

    public Map<String, String> getConfigurationProperties() {
        return configurationProperties;
    }

    public void setConfigurationProperties(Map<String, String> configurationProperties) {
        this.configurationProperties = configurationProperties;
    }

    // *********************************************
    // Impl
    // *********************************************

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (configuration == null) {
            configuration = new InfinispanRemoteClusterConfiguration();
            configuration.setConfigurationUri(configurationUri);
            configuration.setCacheContainer(cacheContainer);
            configuration.setCacheContainerConfiguration(cacheContainerConfiguration);
            configuration.setConfigurationProperties(configurationProperties);
            if (lifespan != 0) {
                configuration.setLifespan(lifespan);
            }
            if (lifespanTimeUnit != null) {
                configuration.setLifespanTimeUnit(lifespanTimeUnit);
            }
            configuration.setHosts(hosts);
            configuration.setSecure(secure);
            configuration.setUsername(username);
            configuration.setPassword(password);
            configuration.setSecurityServerName(securityServerName);
            configuration.setSecurityRealm(securityRealm);
            configuration.setSaslMechanism(saslMechanism);
        }
    }

    @Override
    protected InfinispanClusterView createView(String namespace) throws Exception {
        // Validate parameters
        ObjectHelper.notNull(getCamelContext(), "Camel Context");
        ObjectHelper.notNull(getId(), "Cluster ID");
        ObjectHelper.notNull(configuration, "Configuration");

        return new InfinispanRemoteClusterView(this, configuration, namespace);
    }
}
