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
package org.apache.camel.component.google.pubsub;

import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import com.google.api.gax.core.CredentialsProvider;
import com.google.api.gax.core.FixedCredentialsProvider;
import com.google.api.gax.core.NoCredentialsProvider;
import com.google.api.gax.grpc.InstantiatingGrpcChannelProvider;
import com.google.api.gax.rpc.StatusCode;
import com.google.api.gax.rpc.TransportChannelProvider;
import com.google.auth.Credentials;
import com.google.cloud.pubsub.v1.MessageReceiver;
import com.google.cloud.pubsub.v1.Publisher;
import com.google.cloud.pubsub.v1.Subscriber;
import com.google.cloud.pubsub.v1.SubscriptionAdminClient;
import com.google.cloud.pubsub.v1.SubscriptionAdminSettings;
import com.google.cloud.pubsub.v1.stub.PublisherStubSettings;
import com.google.cloud.pubsub.v1.stub.SubscriberStub;
import com.google.cloud.pubsub.v1.stub.SubscriberStubSettings;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.cache.RemovalListener;
import io.grpc.ManagedChannelBuilder;
import org.apache.camel.Endpoint;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.google.common.GoogleCredentialsHelper;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.HeaderFilterStrategyComponent;
import org.apache.camel.util.StringHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Represents the component that manages {@link GooglePubsubEndpoint}.
 */
@Component("google-pubsub")
public class GooglePubsubComponent extends HeaderFilterStrategyComponent {
    private static final Logger LOG = LoggerFactory.getLogger(GooglePubsubComponent.class);

    @Metadata(label = "common",
              description = "The host and port of a local Pub/Sub emulator, such as localhost:8085. When set, the"
                            + " endpoints of the component connect to the emulator over a plain-text gRPC connection"
                            + " instead of to Google Cloud. Usually set together with authenticate=false.")
    private String endpoint;
    @Metadata(label = "common",
              description = "Whether to send credentials to Pub/Sub. Set it to false to connect without credentials, as"
                            + " the Pub/Sub emulator expects. The endpoints use this value unless they set their own.",
              defaultValue = "true")
    private boolean authenticate = true;
    @Metadata(label = "common",
              description = "The service account key (JSON key file) to use as credentials for the publisher and the"
                            + " subscriber. It is loaded from the classpath by default, but you can prefix it with"
                            + " classpath:, file:, or http: to load the resource from different systems. When not set,"
                            + " the Application Default Credentials are used. The endpoints use this value unless they"
                            + " set their own.")
    private String serviceAccountKey;
    @Metadata(label = "producer", defaultValue = "100",
              description = "The maximum number of producers to cache. This could be increased if you have producers for"
                            + " lots of different topics.")
    private int publisherCacheSize = 100;
    @Metadata(label = "producer", defaultValue = "180000",
              description = "How many milliseconds each producer stays alive in the cache.")
    private int publisherCacheTimeout = 180000;
    @Metadata(label = "producer,advanced", defaultValue = "60000",
              description = "How many milliseconds a producer is allowed to take to terminate.")
    private int publisherTerminationTimeout = 60000;
    @Metadata(label = "consumer",
              description = "A comma-separated list of status codes (names of com.google.api.gax.rpc.StatusCode.Code,"
                            + " such as DEADLINE_EXCEEDED) that the pull requests of synchronousPull also retry. The Pub/Sub"
                            + " client library already retries UNKNOWN, ABORTED, UNAVAILABLE and INTERNAL.")
    private String synchronousPullRetryableCodes;

    private Set<StatusCode.Code> parsedSynchronousPullRetryableCodes = Set.of();

    private RemovalListener<String, Publisher> removalListener = removal -> {
        Publisher publisher = removal.getValue();
        if (publisher == null) {
            return;
        }
        publisher.shutdown();
        try {
            publisher.awaitTermination(publisherTerminationTimeout, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeCamelException(e);
        } catch (Exception e) {
            throw new RuntimeCamelException(e);
        }
    };

    // built in doInit, so the configured size and timeout are used
    private Cache<String, Publisher> cachedPublishers;

    public GooglePubsubComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {

        String[] parts = remaining.split(":");

        if (parts.length < 2) {
            throw new IllegalArgumentException(
                    "Google PubSub Endpoint format \"projectId:destinationName[:subscriptionName]\"");
        }

        GooglePubsubEndpoint pubsubEndpoint = new GooglePubsubEndpoint(uri, this);
        pubsubEndpoint.setProjectId(parts[0]);
        pubsubEndpoint.setDestinationName(parts[1]);
        pubsubEndpoint.setServiceAccountKey(serviceAccountKey);
        pubsubEndpoint.setAuthenticate(authenticate);
        if (getHeaderFilterStrategy() != null) {
            pubsubEndpoint.setHeaderFilterStrategy(getHeaderFilterStrategy());
        }

        setProperties(pubsubEndpoint, parameters);

        return pubsubEndpoint;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        parsedSynchronousPullRetryableCodes = parseSynchronousPullRetryableCodes(synchronousPullRetryableCodes);
        cachedPublishers = CacheBuilder.newBuilder()
                .expireAfterWrite(publisherCacheTimeout, TimeUnit.MILLISECONDS)
                .maximumSize(publisherCacheSize)
                .removalListener(removalListener)
                .build();
    }

    @Override
    protected void doShutdown() throws Exception {
        if (cachedPublishers != null) {
            cachedPublishers.cleanUp();
            cachedPublishers.invalidateAll();
        }
        super.doShutdown();
    }

    public Publisher getPublisher(String topicName, GooglePubsubEndpoint googlePubsubEndpoint)
            throws ExecutionException {
        // a publisher is built from the settings of the endpoint (credentials, regional endpoint, ordering, retry),
        // so endpoints that publish to the same topic with other settings must not share it
        String key = topicName + " " + googlePubsubEndpoint.getEndpointUri();
        return cachedPublishers.get(key, () -> buildPublisher(topicName, googlePubsubEndpoint));
    }

    private Publisher buildPublisher(String topicName, GooglePubsubEndpoint googlePubsubEndpoint)
            throws IOException {
        Publisher.Builder builder = Publisher.newBuilder(topicName);
        if (StringHelper.trimToNull(endpoint) != null) {
            TransportChannelProvider channelProvider = InstantiatingGrpcChannelProvider.newBuilder()
                    .setEndpoint(endpoint)
                    .setChannelConfigurator(ManagedChannelBuilder::usePlaintext)
                    .build();
            builder.setChannelProvider(channelProvider);
        }
        builder.setCredentialsProvider(getCredentialsProvider(googlePubsubEndpoint));
        if (StringHelper.trimToNull(googlePubsubEndpoint.getPubsubEndpoint()) != null) {
            builder.setEndpoint(googlePubsubEndpoint.getPubsubEndpoint());
        }
        if (googlePubsubEndpoint.isMessageOrderingEnabled()) {
            builder.setEnableMessageOrdering(true);
            if (StringHelper.trimToNull(googlePubsubEndpoint.getPubsubEndpoint()) == null) {
                LOG.warn("In conjunction with enabling message ordering the pubsubEndpoint should be set. "
                         + "Message ordering is only guaranteed when send to the same region.");
            }
        }
        if (googlePubsubEndpoint.getRetry() != null) {
            builder.setRetrySettings(googlePubsubEndpoint.getRetry());
        }
        return builder.build();
    }

    public Subscriber getSubscriber(
            String subscriptionName, MessageReceiver messageReceiver, GooglePubsubEndpoint googlePubsubEndpoint)
            throws IOException {
        Subscriber.Builder builder = Subscriber.newBuilder(subscriptionName, messageReceiver);
        if (StringHelper.trimToNull(endpoint) != null) {
            TransportChannelProvider channelProvider = InstantiatingGrpcChannelProvider.newBuilder()
                    .setEndpoint(endpoint)
                    .setChannelConfigurator(ManagedChannelBuilder::usePlaintext)
                    .build();
            builder.setChannelProvider(channelProvider);
        }
        builder.setCredentialsProvider(getCredentialsProvider(googlePubsubEndpoint));
        builder.setMaxAckExtensionPeriodDuration(Duration.ofSeconds(googlePubsubEndpoint.getMaxAckExtensionPeriod()));
        return builder.build();
    }

    public SubscriberStub getSubscriberStub(GooglePubsubEndpoint googlePubsubEndpoint) throws IOException {
        return createSubscriberStubSettingsBuilder(googlePubsubEndpoint).build().createStub();
    }

    SubscriberStubSettings.Builder createSubscriberStubSettingsBuilder(GooglePubsubEndpoint googlePubsubEndpoint)
            throws IOException {
        SubscriberStubSettings.Builder builder = SubscriberStubSettings.newBuilder().setTransportChannelProvider(
                SubscriberStubSettings.defaultGrpcTransportProviderBuilder().build());

        if (!parsedSynchronousPullRetryableCodes.isEmpty()) {
            // retrieve the default retryable codes and add the ones specified as a component option
            Set<StatusCode.Code> retryableCodes = EnumSet.copyOf(builder.pullSettings().getRetryableCodes());
            retryableCodes.addAll(parsedSynchronousPullRetryableCodes);
            builder.pullSettings().setRetryableCodes(retryableCodes);
        }

        if (StringHelper.trimToNull(endpoint) != null) {
            TransportChannelProvider channelProvider = InstantiatingGrpcChannelProvider.newBuilder()
                    .setEndpoint(endpoint)
                    .setChannelConfigurator(ManagedChannelBuilder::usePlaintext)
                    .build();
            builder.setTransportChannelProvider(channelProvider);
        }
        builder.setCredentialsProvider(getCredentialsProvider(googlePubsubEndpoint));
        return builder;
    }

    public SubscriptionAdminClient getSubscriptionAdminClient(GooglePubsubEndpoint googlePubsubEndpoint) throws IOException {
        SubscriptionAdminSettings.Builder builder = SubscriptionAdminSettings.newBuilder();

        if (StringHelper.trimToNull(endpoint) != null) {
            TransportChannelProvider channelProvider = InstantiatingGrpcChannelProvider.newBuilder()
                    .setEndpoint(endpoint)
                    .setChannelConfigurator(ManagedChannelBuilder::usePlaintext)
                    .build();
            builder.setTransportChannelProvider(channelProvider);
        }
        builder.setCredentialsProvider(getCredentialsProvider(googlePubsubEndpoint));
        return SubscriptionAdminClient.create(builder.build());
    }

    private CredentialsProvider getCredentialsProvider(GooglePubsubEndpoint endpoint) throws IOException {
        if (!endpoint.isAuthenticate()) {
            return NoCredentialsProvider.create();
        }

        Credentials credentials = GoogleCredentialsHelper.getCredentials(
                getCamelContext(), endpoint, PublisherStubSettings.getDefaultServiceScopes());
        return FixedCredentialsProvider.create(credentials);
    }

    public String getEndpoint() {
        return endpoint;
    }

    /**
     * The host and port of a local Pub/Sub emulator, such as localhost:8085. When set, the endpoints of the component
     * connect to the emulator over a plain-text gRPC connection instead of to Google Cloud. Usually set together with
     * authenticate=false.
     */
    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public int getPublisherCacheSize() {
        return publisherCacheSize;
    }

    /**
     * The maximum number of producers to cache. This could be increased if you have producers for lots of different
     * topics.
     */
    public void setPublisherCacheSize(int publisherCacheSize) {
        this.publisherCacheSize = publisherCacheSize;
    }

    public int getPublisherCacheTimeout() {
        return publisherCacheTimeout;
    }

    /**
     * How many milliseconds each producer stays alive in the cache.
     */
    public void setPublisherCacheTimeout(int publisherCacheTimeout) {
        this.publisherCacheTimeout = publisherCacheTimeout;
    }

    public int getPublisherTerminationTimeout() {
        return publisherTerminationTimeout;
    }

    /**
     * How many milliseconds a producer is allowed to take to terminate.
     */
    public void setPublisherTerminationTimeout(int publisherTerminationTimeout) {
        this.publisherTerminationTimeout = publisherTerminationTimeout;
    }

    public boolean isAuthenticate() {
        return authenticate;
    }

    /**
     * Whether to send credentials to Pub/Sub. Set it to false to connect without credentials, as the Pub/Sub emulator
     * expects. The endpoints use this value unless they set their own.
     */
    public void setAuthenticate(boolean authenticate) {
        this.authenticate = authenticate;
    }

    public String getServiceAccountKey() {
        return serviceAccountKey;
    }

    /**
     * The service account key (JSON key file) to use as credentials for the publisher and the subscriber. It is loaded
     * from the classpath by default, but you can prefix it with classpath:, file:, or http: to load the resource from
     * different systems. When not set, the Application Default Credentials are used. The endpoints use this value
     * unless they set their own.
     */
    public void setServiceAccountKey(String serviceAccountKey) {
        this.serviceAccountKey = serviceAccountKey;
    }

    public String getSynchronousPullRetryableCodes() {
        return synchronousPullRetryableCodes;
    }

    /**
     * A comma-separated list of status codes (names of com.google.api.gax.rpc.StatusCode.Code, such as
     * DEADLINE_EXCEEDED) that the pull requests of synchronousPull also retry. The Pub/Sub client library already
     * retries UNKNOWN, ABORTED, UNAVAILABLE and INTERNAL.
     */
    public void setSynchronousPullRetryableCodes(String synchronousPullRetryableCodes) {
        this.parsedSynchronousPullRetryableCodes = parseSynchronousPullRetryableCodes(synchronousPullRetryableCodes);
        this.synchronousPullRetryableCodes = synchronousPullRetryableCodes;
    }

    private static Set<StatusCode.Code> parseSynchronousPullRetryableCodes(String codes) {
        if (codes == null || codes.isBlank()) {
            return Set.of();
        }
        Set<StatusCode.Code> parsed = EnumSet.noneOf(StatusCode.Code.class);
        for (String entry : codes.split(",")) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                parsed.add(StatusCode.Code.valueOf(trimmed));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        "Invalid status code '" + trimmed + "' in synchronousPullRetryableCodes: '" + codes
                                                   + "'. Accepted values (case-sensitive, upper case): "
                                                   + Arrays.toString(StatusCode.Code.values()),
                        e);
            }
        }
        return parsed.isEmpty() ? Set.of() : Collections.unmodifiableSet(parsed);
    }
}
