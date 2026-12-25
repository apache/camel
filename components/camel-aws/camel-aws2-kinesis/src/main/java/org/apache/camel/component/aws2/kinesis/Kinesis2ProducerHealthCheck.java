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
package org.apache.camel.component.aws2.kinesis;

import java.util.Map;

import org.apache.camel.component.aws.common.AwsExceptionUtil;
import org.apache.camel.health.HealthCheckResultBuilder;
import org.apache.camel.impl.health.AbstractHealthCheck;
import org.apache.camel.util.ObjectHelper;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.kinesis.KinesisClient;
import software.amazon.awssdk.services.kinesis.model.DescribeStreamSummaryRequest;
import software.amazon.awssdk.services.kinesis.model.StreamStatus;

/**
 * Health check of an aws2-kinesis producer: describes the stream that the producer writes to, which checks the
 * credentials, the connection to Amazon Kinesis and that the stream exists, and reports DOWN while the stream is being
 * created or deleted, as Kinesis then refuses records. It needs the kinesis:DescribeStreamSummary permission on the
 * stream.
 */
public class Kinesis2ProducerHealthCheck extends AbstractHealthCheck {

    public static final String STREAM_STATUS = "stream.status";

    private final Kinesis2Endpoint kinesis2Endpoint;
    private final KinesisConnection connection;

    public Kinesis2ProducerHealthCheck(Kinesis2Endpoint kinesis2Endpoint, KinesisConnection connection, String clientId) {
        super("camel", "producer:aws2-kinesis-" + clientId);
        this.kinesis2Endpoint = kinesis2Endpoint;
        this.connection = connection;
    }

    @Override
    protected void doCall(HealthCheckResultBuilder builder, Map<String, Object> options) {
        Kinesis2Configuration configuration = kinesis2Endpoint.getConfiguration();
        try {
            // the region option is only used to build a client, not when a client is set or autowired
            if (configuration.getAmazonKinesisClient() == null && ObjectHelper.isNotEmpty(configuration.getRegion())
                    && !KinesisClient.serviceMetadata().regions().contains(Region.of(configuration.getRegion()))) {
                builder.message("The service is not supported in this region");
                builder.down();
                return;
            }
            // the same (synchronous) client the producer writes with
            StreamStatus status = connection.getClient(kinesis2Endpoint)
                    .describeStreamSummary(DescribeStreamSummaryRequest.builder()
                            .streamName(configuration.getStreamName())
                            .build())
                    .streamDescriptionSummary().streamStatus();
            if (status != null) {
                builder.detail(STREAM_STATUS, status.toString());
            }
            if (status == StreamStatus.CREATING || status == StreamStatus.DELETING) {
                builder.message("The stream " + configuration.getStreamName() + " is " + status);
                builder.down();
                return;
            }
        } catch (AwsServiceException e) {
            builder.message(e.getMessage());
            builder.error(e);
            if (ObjectHelper.isNotEmpty(e.statusCode())) {
                builder.detail(SERVICE_STATUS_CODE, e.statusCode());
            }
            String errorCode = AwsExceptionUtil.errorCode(e);
            if (ObjectHelper.isNotEmpty(errorCode)) {
                builder.detail(SERVICE_ERROR_CODE, errorCode);
            }
            builder.down();
            return;
        } catch (Exception e) {
            builder.error(e);
            builder.down();
            return;
        }
        builder.up();
    }

}
