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

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS SQS module
 */
public interface Sqs2Constants {

    /**
     * The message system attributes of the received message that the attributeNames option asks for, as a map from the
     * attribute name to its value. Each one is also set as a header of its own name, such as SentTimestamp.
     */
    @Metadata(label = "consumer",
              description = "The message system attributes of the received message that the attributeNames option asks"
                            + " for, as a map from the attribute name to its value. Each one is also set as a header of its"
                            + " own name, such as SentTimestamp.",
              javaType = "Map<software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName, String>")
    String ATTRIBUTES = "CamelAwsSqsAttributes";
    /**
     * The message attributes of the received message that the messageAttributeNames option asks for, as a map from the
     * attribute name to the MessageAttributeValue of the AWS SDK. Each one is also set as a header of its own name,
     * unless the headerFilterStrategy filters it.
     */
    @Metadata(label = "consumer",
              description = "The message attributes of the received message that the messageAttributeNames option asks"
                            + " for, as a map from the attribute name to the MessageAttributeValue of the AWS SDK. Each one is"
                            + " also set as a header of its own name, unless the headerFilterStrategy filters it.",
              javaType = "Map<String, software.amazon.awssdk.services.sqs.model.MessageAttributeValue>")
    String MESSAGE_ATTRIBUTES = "CamelAwsSqsMessageAttributes";
    /**
     * The MD5 digest of the body, as a hex string: of the received message, or the one that Amazon SQS computed for the
     * message that the producer sent.
     */
    @Metadata(description = "The MD5 digest of the body, as a hex string: of the received message, or the one that Amazon"
                            + " SQS computed for the message that the producer sent.",
              javaType = "String")
    String MD5_OF_BODY = "CamelAwsSqsMD5OfBody";
    /**
     * The ID that Amazon SQS gave the message: the received message, or the message that the producer sent.
     */
    @Metadata(description = "The ID that Amazon SQS gave the message: the received message, or the message that the"
                            + " producer sent.",
              javaType = "String")
    String MESSAGE_ID = "CamelAwsSqsMessageId";
    /**
     * The receipt handle of the received message, which identifies this receive of it to delete the message or change
     * its visibility. The deleteMessage operation of the producer deletes the message of this receipt handle.
     */
    @Metadata(description = "The receipt handle of the received message, which identifies this receive of it to delete"
                            + " the message or change its visibility. The deleteMessage operation of the producer deletes"
                            + " the message of this receipt handle.",
              javaType = "String")
    String RECEIPT_HANDLE = "CamelAwsSqsReceiptHandle";
    /**
     * The delay in seconds, 0 to 900, before the sent message becomes visible to consumers. It replaces the
     * delaySeconds option, and is not used for a FIFO queue or when delayQueue is true.
     */
    @Metadata(label = "producer",
              description = "The delay in seconds, 0 to 900, before the sent message becomes visible to consumers. It"
                            + " replaces the delaySeconds option, and is not used for a FIFO queue or when delayQueue is"
                            + " true.",
              javaType = "Integer")
    String DELAY_HEADER = "CamelAwsSqsDelaySeconds";
    String MESSAGE_GROUP_ID_PROPERTY = "CamelAwsMessageGroupId";
    /**
     * The name of the queue that the producer operation uses, instead of the queue of the endpoint. It is a name, not
     * an ARN or a URL, in the region and account of the endpoint. The options of the endpoint, such as autoCreateQueue,
     * apply to this queue too. The header stays on the message, so remove it before the message is sent to another
     * aws2-sqs endpoint. toD sets and removes it by itself.
     */
    @Metadata(label = "producer",
              description = "The name of the queue that the producer operation uses, instead of the queue of the endpoint."
                            + " It is a name, not an ARN or a URL, in the region and account of the endpoint. The options of"
                            + " the endpoint, such as autoCreateQueue, apply to this queue too. The header stays on the"
                            + " message, so remove it before the message is sent to another aws2-sqs endpoint. toD sets and"
                            + " removes it by itself.",
              javaType = "String")
    String OVERRIDE_QUEUE_NAME = "CamelAwsSqsOverrideQueueName";
    /**
     * The prefix of the names of the queues that the listQueues operation returns.
     */
    @Metadata(description = "The prefix of the names of the queues that the listQueues operation returns.",
              javaType = "String")
    String SQS_QUEUE_PREFIX = "CamelAwsSqsPrefix";
    /**
     * The operation of the producer, which replaces the operation option.
     */
    @Metadata(description = "The operation of the producer, which replaces the operation option.",
              javaType = "org.apache.camel.component.aws2.sqs.Sqs2Operations")
    String SQS_OPERATION = "CamelAwsSqsOperation";
    String SQS_DELETE_FILTERED = "CamelAwsSqsDeleteFiltered";

    // Pagination constants
    /**
     * The pagination token of the listQueues operation: the token of the page to return, and after the operation the
     * token of the next page, or null if there is none.
     */
    @Metadata(label = "listQueues",
              description = "The pagination token of the listQueues operation: the token of the page to return, and"
                            + " after the operation the token of the next page, or null if there is none.",
              javaType = "String")
    String NEXT_TOKEN = "CamelAwsSqsNextToken";
    /**
     * The maximum number of queue URLs, 1 to 1,000, that the listQueues operation returns. Amazon SQS returns a token
     * for the next page only when it is set.
     */
    @Metadata(label = "listQueues",
              description = "The maximum number of queue URLs, 1 to 1,000, that the listQueues operation returns."
                            + " Amazon SQS returns a token for the next page only when it is set.",
              javaType = "Integer")
    String MAX_RESULTS = "CamelAwsSqsMaxResults";
    /**
     * Whether the listQueues operation has more queues to return, that is whether Amazon SQS returned a token for the
     * next page.
     */
    @Metadata(label = "listQueues",
              description = "Whether the listQueues operation has more queues to return, that is whether Amazon SQS"
                            + " returned a token for the next page.",
              javaType = "Boolean")
    String IS_TRUNCATED = "CamelAwsSqsIsTruncated";

    // Response metadata for FIFO queues
    /**
     * The sequence number that Amazon SQS gave the message that the producer sent to a FIFO queue; null for a standard
     * queue.
     */
    @Metadata(label = "producer",
              description = "The sequence number that Amazon SQS gave the message that the producer sent to a FIFO"
                            + " queue; null for a standard queue.",
              javaType = "String")
    String SEQUENCE_NUMBER = "CamelAwsSqsSequenceNumber";

    // Batch operation response metadata
    /**
     * The number of messages of the sendBatchMessage operation that Amazon SQS did not accept, over all its requests.
     */
    @Metadata(label = "sendBatchMessage",
              description = "The number of messages of the sendBatchMessage operation that Amazon SQS did not accept,"
                            + " over all its requests.",
              javaType = "Integer")
    String FAILED_MESSAGE_COUNT = "CamelAwsSqsFailedMessageCount";
    /**
     * The number of messages of the sendBatchMessage operation that Amazon SQS accepted, over all its requests.
     */
    @Metadata(label = "sendBatchMessage",
              description = "The number of messages of the sendBatchMessage operation that Amazon SQS accepted, over all"
                            + " its requests.",
              javaType = "Integer")
    String SUCCESSFUL_MESSAGE_COUNT = "CamelAwsSqsSuccessfulMessageCount";

    /**
     * The name of the queue the message was received from: the last part of the path of the queueUrl option when it is
     * set, otherwise the queue name of the endpoint.
     */
    @Metadata(label = "consumer",
              description = "The name of the queue the message was received from: the last part of the path of the"
                            + " queueUrl option when it is set, otherwise the queue name of the endpoint.",
              javaType = "String")
    String QUEUE_NAME = "CamelAwsSqsQueueName";
}
