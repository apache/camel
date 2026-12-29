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
package org.apache.camel.component.aws2.firehose;

import org.apache.camel.spi.Metadata;

public interface KinesisFirehose2Constants {

    /**
     * Set by the producer after it sent a single record: the ID that Firehose gave the record.
     */
    @Metadata(description = "Set by the producer after it sent a single record: the ID that Firehose gave the record.",
              javaType = "String")
    String RECORD_ID = "CamelAwsKinesisFirehoseRecordId";
    /**
     * The operation to perform, which overrides the operation option: sendBatchRecord, createDeliveryStream,
     * deleteDeliveryStream, describeDeliveryStream or updateDestination.
     */
    @Metadata(description = "The operation to perform, which overrides the operation option: sendBatchRecord,"
                            + " createDeliveryStream, deleteDeliveryStream, describeDeliveryStream or updateDestination.",
              javaType = "org.apache.camel.component.aws2.firehose.KinesisFirehose2Operations")
    String KINESIS_FIREHOSE_OPERATION = "CamelAwsKinesisFirehoseOperation";
    /**
     * The name of the delivery stream that the deleteDeliveryStream and describeDeliveryStream operations act on, when
     * the body is not their request. The other operations and the sending of a single record do not use it.
     */
    @Metadata(description = "The name of the delivery stream that the deleteDeliveryStream and describeDeliveryStream"
                            + " operations act on, when the body is not their request. The other operations and the sending"
                            + " of a single record do not use it.",
              javaType = "String")
    String KINESIS_FIREHOSE_STREAM_NAME = "CamelAwsKinesisFirehoseDeliveryStreamName";

    // Response metadata
    /**
     * Set after the createDeliveryStream and describeDeliveryStream operations: the ARN of the delivery stream.
     */
    @Metadata(label = "createDeliveryStream",
              description = "Set after the createDeliveryStream and describeDeliveryStream operations: the ARN of the"
                            + " delivery stream.",
              javaType = "String")
    String DELIVERY_STREAM_ARN = "CamelAwsKinesisFirehoseDeliveryStreamArn";
    /**
     * Set after the sendBatchRecord operation: the number of records that Firehose did not write (the FailedPutCount of
     * the response). The producer does not send them again, and the exchange does not fail.
     */
    @Metadata(label = "sendBatchRecord",
              description = "Set after the sendBatchRecord operation: the number of records that Firehose did not write"
                            + " (the FailedPutCount of the response). The producer does not send them again, and the"
                            + " exchange does not fail.",
              javaType = "Integer")
    String FAILED_RECORD_COUNT = "CamelAwsKinesisFirehoseFailedRecordCount";
    /**
     * Set after the sendBatchRecord operation: whether server-side encryption (SSE) was enabled for the PutRecordBatch
     * request.
     */
    @Metadata(label = "sendBatchRecord",
              description = "Set after the sendBatchRecord operation: whether server-side encryption (SSE) was enabled for"
                            + " the PutRecordBatch request.",
              javaType = "Boolean")
    String ENCRYPTED = "CamelAwsKinesisFirehoseEncrypted";
    /**
     * Set after the describeDeliveryStream operation: the status of the delivery stream, such as CREATING, ACTIVE or
     * DELETING.
     */
    @Metadata(label = "describeDeliveryStream",
              description = "Set after the describeDeliveryStream operation: the status of the delivery stream, such as"
                            + " CREATING, ACTIVE or DELETING.",
              javaType = "String")
    String DELIVERY_STREAM_STATUS = "CamelAwsKinesisFirehoseDeliveryStreamStatus";
}
