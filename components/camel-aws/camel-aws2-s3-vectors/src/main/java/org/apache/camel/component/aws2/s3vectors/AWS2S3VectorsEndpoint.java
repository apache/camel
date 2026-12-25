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
package org.apache.camel.component.aws2.s3vectors;

import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.aws2.s3vectors.client.AWS2S3VectorsClientFactory;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.ScheduledPollEndpoint;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.s3vectors.S3VectorsClient;

/**
 * Store and query vector embeddings using AWS S3 Vectors with similarity search.
 */
@UriEndpoint(firstVersion = "4.17.0", scheme = "aws2-s3-vectors", title = "AWS S3 Vectors",
             syntax = "aws2-s3-vectors://vectorBucketName", category = { Category.CLOUD, Category.AI },
             headersClass = AWS2S3VectorsConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.POJO,
                                   javaType = "software.amazon.awssdk.services.s3vectors.model.QueryOutputVector",
                                   description = "One message per vector that the similarity search of consumerQueryVector"
                                                 + " finds and that was not sent before, as a QueryOutputVector of the AWS SDK"
                                                 + " with its key, its metadata and its distance, the key also in the"
                                                 + " CamelAwsS3VectorsVectorId header and the distance in the"
                                                 + " CamelAwsS3VectorsDistance header"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The vector of putVectors and queryVectors, unless the"
                                                + " CamelAwsS3VectorsVectorData or CamelAwsS3VectorsQueryVector header has it:"
                                                + " one vector as a List of numbers, a float[] or a double[]. Text such as a"
                                                + " JSON array fails, so unmarshal it first. The keys of getVectors and"
                                                + " deleteVectors: a String, a String[] or a List of Strings. When the body"
                                                + " holds no keys, they come from the CamelAwsS3VectorsVectorId header. The"
                                                + " other operations do not use the body"),
           producerOut = @BodyType(value = Carrier.POJO,
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "queryVectors", carriers = Carrier.LIST,
                                                          javaType = "java.util.List<software.amazon.awssdk.services.s3vectors.model.QueryOutputVector>"),
                                           @BodyType.When(option = "operation", value = "getVectors", carriers = Carrier.LIST,
                                                          javaType = "java.util.List<software.amazon.awssdk.services.s3vectors.model.GetOutputVector>"),
                                           @BodyType.When(option = "operation", value = "listVectorBuckets",
                                                          carriers = Carrier.LIST,
                                                          javaType = "java.util.List<software.amazon.awssdk.services.s3vectors.model.VectorBucketSummary>"),
                                           @BodyType.When(option = "operation", value = "listVectorIndexes",
                                                          carriers = Carrier.LIST,
                                                          javaType = "java.util.List<software.amazon.awssdk.services.s3vectors.model.IndexSummary>") },
                                   description = "The response of the AWS SDK for the operation, such as the PutVectorsResponse"
                                                 + " of putVectors, with the key of the vector in the CamelAwsS3VectorsVectorId"
                                                 + " header. A List for queryVectors, getVectors, listVectorBuckets and"
                                                 + " listVectorIndexes, the last two the first page only. The vectors of"
                                                 + " queryVectors hold their keys, their metadata and their distance, and the"
                                                 + " vectors of getVectors their keys, their data and their metadata"))
public class AWS2S3VectorsEndpoint extends ScheduledPollEndpoint implements EndpointServiceLocation {

    private static final Logger LOG = LoggerFactory.getLogger(AWS2S3VectorsEndpoint.class);

    private S3VectorsClient s3VectorsClient;

    @UriPath(description = "The name or the ARN of the vector bucket that the consumer and the producer operations use,"
                           + " except listVectorBuckets. The CamelAwsS3VectorsVectorBucketName header replaces it for one"
                           + " message of the producer.")
    @Metadata(required = true)
    private String vectorBucketName;
    @UriParam
    private AWS2S3VectorsConfiguration configuration;

    public AWS2S3VectorsEndpoint(String uri, Component comp, AWS2S3VectorsConfiguration configuration) {
        super(uri, comp);
        this.configuration = configuration;
    }

    @Override
    public String getServiceUrl() {
        if (!configuration.isOverrideEndpoint()) {
            return getServiceProtocol() + "." + configuration.getRegion() + ".amazonaws.com";
        } else if (ObjectHelper.isNotEmpty(configuration.getUriEndpointOverride())) {
            return configuration.getUriEndpointOverride();
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        return "s3vectors";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (ObjectHelper.isNotEmpty(configuration.getRegion())) {
            return Map.of("region", configuration.getRegion());
        }
        return null;
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        AWS2S3VectorsConsumer consumer = new AWS2S3VectorsConsumer(this, processor);
        configureConsumer(consumer);
        consumer.setMaxMessagesPerPoll(configuration.getMaxMessagesPerPoll());
        // the delay is a configuration option (it would otherwise shadow ScheduledPollEndpoint#delay and be
        // ignored), so propagate it to the consumer's scheduler
        consumer.setDelay(configuration.getDelay());
        return consumer;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new AWS2S3VectorsProducer(this);
    }

    @Override
    public AWS2S3VectorsComponent getComponent() {
        return (AWS2S3VectorsComponent) super.getComponent();
    }

    @Override
    public void doStart() throws Exception {
        super.doStart();

        s3VectorsClient = ObjectHelper.isNotEmpty(configuration.getS3VectorsClient())
                ? configuration.getS3VectorsClient()
                : AWS2S3VectorsClientFactory.getS3VectorsClient(configuration);

        LOG.trace("Using vector bucket [{}]", vectorBucketName);
    }

    @Override
    public void doStop() throws Exception {
        if (ObjectHelper.isEmpty(configuration.getS3VectorsClient())) {
            if (ObjectHelper.isNotEmpty(s3VectorsClient)) {
                s3VectorsClient.close();
            }
        }
        super.doStop();
    }

    public AWS2S3VectorsConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(AWS2S3VectorsConfiguration configuration) {
        this.configuration = configuration;
    }

    public S3VectorsClient getS3VectorsClient() {
        return s3VectorsClient;
    }

    public void setS3VectorsClient(S3VectorsClient s3VectorsClient) {
        this.s3VectorsClient = s3VectorsClient;
    }

    public String getVectorBucketName() {
        return vectorBucketName;
    }

    /**
     * The name or the ARN of the vector bucket that the consumer and the producer operations use, except
     * listVectorBuckets. The CamelAwsS3VectorsVectorBucketName header replaces it for one message of the producer.
     */
    public void setVectorBucketName(String vectorBucketName) {
        this.vectorBucketName = vectorBucketName;
    }
}
