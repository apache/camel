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
package org.apache.camel.component.infinispan.remote;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.infinispan.InfinispanConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.infinispan.api.annotations.indexing.option.VectorSimilarity;
import org.infinispan.client.hotrod.Flag;
import org.infinispan.client.hotrod.RemoteCacheManager;
import org.infinispan.client.hotrod.configuration.Configuration;

@UriParams
public class InfinispanRemoteConfiguration extends InfinispanConfiguration implements Cloneable {
    @UriParam(description = "The Hot Rod servers to connect to, as host or host:port separated by semicolons, for example"
                            + " server1:11222;server2:11222. The port defaults to 11222. Required unless cacheContainer or"
                            + " cacheContainerConfiguration is set, and not used then.")
    private String hosts;
    @UriParam(label = "common,security", defaultValue = "false",
              description = "Whether the Hot Rod client authenticates with the Infinispan server, with the username and"
                            + " password options, which are then required, and the saslMechanism, securityRealm and"
                            + " securityServerName options. Not used when cacheContainer or cacheContainerConfiguration is"
                            + " set.")
    private boolean secure;
    @UriParam(label = "common,security",
              description = "The username to authenticate with the Infinispan server. Only used when secure is true.")
    private String username;
    @UriParam(label = "common,security", security = "secret",
              description = "The password to authenticate with the Infinispan server. Only used when secure is true.")
    private String password;
    @UriParam(label = "common,security",
              description = "The SASL mechanism of the authentication, for example SCRAM-SHA-512. If not set, the Hot Rod"
                            + " client uses SCRAM-SHA-256. Only used when secure is true.")
    private String saslMechanism;
    @UriParam(label = "common,security",
              description = "The name of the security realm of the user. If not set, the Hot Rod client uses default. Only"
                            + " used when secure is true.")
    private String securityRealm;
    @UriParam(label = "common,security",
              description = "The server name of the SASL authentication. If not set, the Hot Rod client uses infinispan."
                            + " Only used when secure is true.")
    private String securityServerName;
    @Metadata(autowired = true)
    @UriParam(label = "advanced",
              description = "The org.infinispan.client.hotrod.configuration.Configuration of the RemoteCacheManager that"
                            + " Camel creates when cacheContainer is not set. When set, the hosts, secure, username, password,"
                            + " saslMechanism, securityRealm, securityServerName, configurationUri and"
                            + " configurationProperties options are not used.")
    private Configuration cacheContainerConfiguration;
    @Metadata(autowired = true)
    @UriParam(label = "advanced",
              description = "To use a custom org.infinispan.client.hotrod.RemoteCacheManager. When set or autowired, Camel"
                            + " does not create a RemoteCacheManager, so the hosts, secure, username, password,"
                            + " saslMechanism, securityRealm, securityServerName, cacheContainerConfiguration,"
                            + " configurationUri and configurationProperties options are not used, and Camel does not stop"
                            + " it.")
    private RemoteCacheManager cacheContainer;
    @UriParam(label = "advanced",
              description = "Hot Rod client configuration properties for the RemoteCacheManager that Camel creates, for"
                            + " example socket_timeout=15000. The prefix infinispan.client.hotrod. is added to a key that"
                            + " does not have it. They take precedence over the properties of the configurationUri file. Not"
                            + " used when cacheContainer or cacheContainerConfiguration is set.")
    private Map<String, String> configurationProperties;
    @UriParam(label = "consumer",
              description = "The comma-separated names of the Hot Rod client event types that the consumer passes on to the"
                            + " route: CLIENT_CACHE_ENTRY_CREATED, CLIENT_CACHE_ENTRY_MODIFIED, CLIENT_CACHE_ENTRY_REMOVED,"
                            + " CLIENT_CACHE_ENTRY_EXPIRED and CLIENT_CACHE_FAILOVER. If not set, the consumer passes on all"
                            + " of them. Not used when customListener or queryBuilder is set.")
    private String eventTypes;
    @UriParam(label = "consumer",
              description = "To use a custom listener, a subclass of"
                            + " org.apache.camel.component.infinispan.remote.InfinispanRemoteCustomListener annotated with"
                            + " the Hot Rod @ClientListener annotation, that the consumer registers on the cache in place of"
                            + " its own listener. The eventTypes option is not used then. Not used when queryBuilder is set.")
    private InfinispanRemoteCustomListener customListener;
    @UriParam(label = "advanced", javaType = "java.lang.String",
              description = "A comma-separated list of names of org.infinispan.client.hotrod.Flag, for example"
                            + " FORCE_RETURN_VALUE, that the endpoint applies to each cache that it uses.")
    private Flag[] flags;
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether to set up the embedding store, which stores the vector embeddings of"
                            + " camel-langchain4j-embeddings in the cache and searches them with a kNN query. Camel then"
                            + " requires embeddingStoreDimension, sets the ProtoStream marshaller of the embedding type on the"
                            + " RemoteCacheManager that it creates, and registers the schema of the embedding type (see"
                            + " embeddingStoreRegisterSchema). Only takes effect when camel-langchain4j-embeddings is on the"
                            + " classpath.")
    private boolean embeddingStoreEnabled = true;
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether Camel registers the Protobuf schema of the embedding type on the Infinispan server when"
                            + " it starts. Set it to false when the schema is already registered. Only used when the embedding"
                            + " store is enabled.")
    private boolean embeddingStoreRegisterSchema = true;
    @UriParam(label = "producer,advanced",
              description = "The number of dimensions of the vector embeddings, which must be equal to the dimension of the"
                            + " embedding model that creates them. It is used in the schema and the default"
                            + " embeddingStoreTypeName. Required, and greater than 0, when the embedding store is enabled.")
    private int embeddingStoreDimension;
    @UriParam(label = "producer,advanced", defaultValue = "COSINE",
              description = "The similarity function of the vector field in the schema of the embedding type, which the kNN"
                            + " query uses to compare the embeddings.")
    private VectorSimilarity embeddingStoreVectorSimilarity = VectorSimilarity.COSINE;
    @UriParam(label = "producer,advanced", defaultValue = "3",
              description = "The k of the kNN query of the embedding store: the number of nearest embeddings that the QUERY"
                            + " operation returns for the vector query of the infinispan:embeddings transformer.")
    private int embeddingStoreDistance = 3;
    @UriParam(label = "producer,advanced",
              description = "The name of the Protobuf message type of the embeddings, which the schema, the marshaller and"
                            + " the kNN query use. If not set, it is CamelInfinispanRemoteEmbedding followed by the"
                            + " embeddingStoreDimension, for example CamelInfinispanRemoteEmbedding384.")
    private String embeddingStoreTypeName;
    @UriParam(label = "producer,advanced", defaultValue = "60s", javaType = "java.time.Duration",
              description = "How long Camel retries, once a second, to register the schema of the embedding type while the"
                            + " Infinispan server is not ready, for example when Camel and the server start at the same time."
                            + " Camel fails to start when the time runs out.")
    private Duration embeddingStoreSchemaRegistrationTimeout = Duration.ofSeconds(60);

    public Configuration getCacheContainerConfiguration() {
        return cacheContainerConfiguration;
    }

    /**
     * The org.infinispan.client.hotrod.configuration.Configuration of the RemoteCacheManager that Camel creates when
     * cacheContainer is not set. When set, the hosts, secure, username, password, saslMechanism, securityRealm,
     * securityServerName, configurationUri and configurationProperties options are not used.
     */
    public void setCacheContainerConfiguration(Configuration cacheContainerConfiguration) {
        this.cacheContainerConfiguration = cacheContainerConfiguration;
    }

    public RemoteCacheManager getCacheContainer() {
        return cacheContainer;
    }

    /**
     * To use a custom org.infinispan.client.hotrod.RemoteCacheManager. When set or autowired, Camel does not create a
     * RemoteCacheManager, so the hosts, secure, username, password, saslMechanism, securityRealm, securityServerName,
     * cacheContainerConfiguration, configurationUri and configurationProperties options are not used, and Camel does
     * not stop it.
     */
    public void setCacheContainer(RemoteCacheManager cacheContainer) {
        this.cacheContainer = cacheContainer;
    }

    public String getHosts() {
        return hosts;
    }

    /**
     * The Hot Rod servers to connect to, as host or host:port separated by semicolons, for example
     * server1:11222;server2:11222. The port defaults to 11222. Required unless cacheContainer or
     * cacheContainerConfiguration is set, and not used then.
     */
    public void setHosts(String hosts) {
        this.hosts = hosts;
    }

    public boolean isSecure() {
        return secure;
    }

    /**
     * Whether the Hot Rod client authenticates with the Infinispan server, with the username and password options,
     * which are then required, and the saslMechanism, securityRealm and securityServerName options. Not used when
     * cacheContainer or cacheContainerConfiguration is set.
     */
    public void setSecure(boolean secure) {
        this.secure = secure;
    }

    public String getUsername() {
        return username;
    }

    /**
     * The username to authenticate with the Infinispan server. Only used when secure is true.
     */
    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    /**
     * The password to authenticate with the Infinispan server. Only used when secure is true.
     */
    public void setPassword(String password) {
        this.password = password;
    }

    public String getSaslMechanism() {
        return saslMechanism;
    }

    /**
     * The SASL mechanism of the authentication, for example SCRAM-SHA-512. If not set, the Hot Rod client uses
     * SCRAM-SHA-256. Only used when secure is true.
     */
    public void setSaslMechanism(String saslMechanism) {
        this.saslMechanism = saslMechanism;
    }

    public String getSecurityRealm() {
        return securityRealm;
    }

    /**
     * The name of the security realm of the user. If not set, the Hot Rod client uses default. Only used when secure is
     * true.
     */
    public void setSecurityRealm(String securityRealm) {
        this.securityRealm = securityRealm;
    }

    public String getSecurityServerName() {
        return securityServerName;
    }

    /**
     * The server name of the SASL authentication. If not set, the Hot Rod client uses infinispan. Only used when secure
     * is true.
     */
    public void setSecurityServerName(String securityServerName) {
        this.securityServerName = securityServerName;
    }

    public Map<String, String> getConfigurationProperties() {
        return configurationProperties;
    }

    /**
     * Hot Rod client configuration properties for the RemoteCacheManager that Camel creates, for example
     * socket_timeout=15000. The prefix infinispan.client.hotrod. is added to a key that does not have it. They take
     * precedence over the properties of the configurationUri file. Not used when cacheContainer or
     * cacheContainerConfiguration is set.
     */
    public void setConfigurationProperties(Map<String, String> configurationProperties) {
        this.configurationProperties = configurationProperties;
    }

    /**
     * Adds an implementation specific property for the CacheManager
     */
    public void addConfigurationProperty(String key, String value) {
        if (this.configurationProperties == null) {
            this.configurationProperties = new HashMap<>();
        }

        this.configurationProperties.put(key, value);
    }

    public String getEventTypes() {
        return eventTypes;
    }

    /**
     * The comma-separated names of the Hot Rod client event types that the consumer passes on to the route:
     * CLIENT_CACHE_ENTRY_CREATED, CLIENT_CACHE_ENTRY_MODIFIED, CLIENT_CACHE_ENTRY_REMOVED, CLIENT_CACHE_ENTRY_EXPIRED
     * and CLIENT_CACHE_FAILOVER. If not set, the consumer passes on all of them. Not used when customListener or
     * queryBuilder is set.
     */
    public void setEventTypes(String eventTypes) {
        this.eventTypes = eventTypes;
    }

    public InfinispanRemoteCustomListener getCustomListener() {
        return customListener;
    }

    /**
     * To use a custom listener, a subclass of
     * org.apache.camel.component.infinispan.remote.InfinispanRemoteCustomListener annotated with the Hot Rod
     * &#64;ClientListener annotation, that the consumer registers on the cache in place of its own listener. The
     * eventTypes option is not used then. Not used when queryBuilder is set.
     */
    public void setCustomListener(InfinispanRemoteCustomListener customListener) {
        this.customListener = customListener;
    }

    public boolean hasCustomListener() {
        return customListener != null;
    }

    public Flag[] getFlags() {
        return flags;
    }

    /**
     * A comma-separated list of names of org.infinispan.client.hotrod.Flag, for example FORCE_RETURN_VALUE, that the
     * endpoint applies to each cache that it uses.
     */
    public void setFlags(String flagsAsString) {
        String[] flagsArray = flagsAsString.split(",");
        this.flags = new Flag[flagsArray.length];

        for (int i = 0; i < flagsArray.length; i++) {
            this.flags[i] = Flag.valueOf(flagsArray[i]);
        }
    }

    /**
     * A comma-separated list of names of org.infinispan.client.hotrod.Flag, for example FORCE_RETURN_VALUE, that the
     * endpoint applies to each cache that it uses.
     */
    public void setFlags(Flag... flags) {
        this.flags = flags;
    }

    public boolean hasFlags() {
        return flags != null && flags.length > 0;
    }

    /**
     * The number of dimensions of the vector embeddings, which must be equal to the dimension of the embedding model
     * that creates them. It is used in the schema and the default embeddingStoreTypeName. Required, and greater than 0,
     * when the embedding store is enabled.
     */
    public void setEmbeddingStoreDimension(int embeddingStoreDimension) {
        this.embeddingStoreDimension = embeddingStoreDimension;
    }

    public long getEmbeddingStoreDimension() {
        return embeddingStoreDimension;
    }

    /**
     * The similarity function of the vector field in the schema of the embedding type, which the kNN query uses to
     * compare the embeddings.
     */
    public void setEmbeddingStoreVectorSimilarity(VectorSimilarity embeddingStoreVectorSimilarity) {
        this.embeddingStoreVectorSimilarity = embeddingStoreVectorSimilarity;
    }

    public VectorSimilarity getEmbeddingStoreVectorSimilarity() {
        return embeddingStoreVectorSimilarity;
    }

    /**
     * Whether to set up the embedding store, which stores the vector embeddings of camel-langchain4j-embeddings in the
     * cache and searches them with a kNN query. Camel then requires embeddingStoreDimension, sets the ProtoStream
     * marshaller of the embedding type on the RemoteCacheManager that it creates, and registers the schema of the
     * embedding type (see embeddingStoreRegisterSchema). Only takes effect when camel-langchain4j-embeddings is on the
     * classpath.
     */
    public void setEmbeddingStoreEnabled(boolean embeddingStoreEnabled) {
        this.embeddingStoreEnabled = embeddingStoreEnabled;
    }

    public boolean isEmbeddingStoreEnabled() {
        return embeddingStoreEnabled;
    }

    /**
     * Whether Camel registers the Protobuf schema of the embedding type on the Infinispan server when it starts. Set it
     * to false when the schema is already registered. Only used when the embedding store is enabled.
     */
    public void setEmbeddingStoreRegisterSchema(boolean embeddingStoreRegisterSchema) {
        this.embeddingStoreRegisterSchema = embeddingStoreRegisterSchema;
    }

    public boolean isEmbeddingStoreRegisterSchema() {
        return embeddingStoreRegisterSchema;
    }

    /**
     * The k of the kNN query of the embedding store: the number of nearest embeddings that the QUERY operation returns
     * for the vector query of the infinispan:embeddings transformer.
     */
    public void setEmbeddingStoreDistance(int embeddingStoreDistance) {
        this.embeddingStoreDistance = embeddingStoreDistance;
    }

    public int getEmbeddingStoreDistance() {
        return embeddingStoreDistance;
    }

    /**
     * The name of the Protobuf message type of the embeddings, which the schema, the marshaller and the kNN query use.
     * If not set, it is CamelInfinispanRemoteEmbedding followed by the embeddingStoreDimension, for example
     * CamelInfinispanRemoteEmbedding384.
     */
    public void setEmbeddingStoreTypeName(String embeddingStoreTypeName) {
        this.embeddingStoreTypeName = embeddingStoreTypeName;
    }

    public String getEmbeddingStoreTypeName() {
        return embeddingStoreTypeName;
    }

    public Duration getEmbeddingStoreSchemaRegistrationTimeout() {
        return embeddingStoreSchemaRegistrationTimeout;
    }

    /**
     * How long Camel retries, once a second, to register the schema of the embedding type while the Infinispan server
     * is not ready, for example when Camel and the server start at the same time. Camel fails to start when the time
     * runs out.
     */
    public void setEmbeddingStoreSchemaRegistrationTimeout(Duration embeddingStoreSchemaRegistrationTimeout) {
        this.embeddingStoreSchemaRegistrationTimeout = embeddingStoreSchemaRegistrationTimeout;
    }

    @Override
    public InfinispanRemoteConfiguration clone() {
        try {
            return (InfinispanRemoteConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
