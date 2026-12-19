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
package org.apache.camel.component.aws2.sqs;

import java.util.Map;

import org.apache.camel.component.aws.common.AwsExceptionUtil;
import org.apache.camel.health.HealthCheckResultBuilder;
import org.apache.camel.impl.health.AbstractHealthCheck;
import org.apache.camel.util.ObjectHelper;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

/**
 * Health check of an aws2-sqs producer: reads the QueueArn attribute of the queue that the producer sends to, which
 * checks the credentials, the connection to Amazon SQS and that the queue exists. It needs the sqs:GetQueueAttributes
 * permission on the queue.
 */
public class Sqs2ProducerHealthCheck extends AbstractHealthCheck {

    private final Sqs2Endpoint sqs2Endpoint;

    public Sqs2ProducerHealthCheck(Sqs2Endpoint sqs2Endpoint, String clientId) {
        super("camel", "producer:aws2-sqs-" + clientId);
        this.sqs2Endpoint = sqs2Endpoint;
    }

    @Override
    protected void doCall(HealthCheckResultBuilder builder, Map<String, Object> options) {
        Sqs2Configuration configuration = sqs2Endpoint.getConfiguration();
        try {
            if (ObjectHelper.isNotEmpty(configuration.getRegion())
                    && !SqsClient.serviceMetadata().regions().contains(Region.of(configuration.getRegion()))) {
                builder.message("The service is not supported in this region");
                builder.down();
                return;
            }
            // the same queue URL the producer sends to: it is looked up again when the queue did not exist at start
            String queueUrl = sqs2Endpoint.getQueueUrl();
            if (ObjectHelper.isEmpty(queueUrl)) {
                builder.message("The queue " + configuration.getQueueName() + " does not exist");
                builder.down();
                return;
            }
            sqs2Endpoint.getClient().getQueueAttributes(GetQueueAttributesRequest.builder()
                    .queueUrl(queueUrl)
                    .attributeNames(QueueAttributeName.QUEUE_ARN)
                    .build());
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
