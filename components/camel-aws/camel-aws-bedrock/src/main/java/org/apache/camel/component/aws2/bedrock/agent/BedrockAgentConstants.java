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
package org.apache.camel.component.aws2.bedrock.agent;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS Bedrock Agent module SDK v2
 */
public interface BedrockAgentConstants {
    /**
     * The operation that the producer performs. It replaces the operation option.
     */
    @Metadata(description = "The operation that the producer performs. It replaces the operation option.",
              javaType = "org.apache.camel.component.aws2.bedrock.agent.BedrockAgentOperations",
              label = "producer")
    String OPERATION = "CamelAwsBedrockAgentOperation";

    /**
     * The ID of the data source for the producer. It replaces the dataSourceId option.
     */
    @Metadata(description = "The ID of the data source for the producer. It replaces the dataSourceId option.",
              javaType = "String", label = "producer")
    String DATASOURCE_ID = "CamelAwsBedrockAgentDataSourceId";

    /**
     * The ID of the knowledge base for the producer. It replaces the knowledgeBaseId option.
     */
    @Metadata(description = "The ID of the knowledge base for the producer. It replaces the knowledgeBaseId option.",
              javaType = "String", label = "producer")
    String KNOWLEDGE_BASE_ID = "CamelAwsBedrockAgentKnowledgeBaseId";

    /**
     * The ID of the ingestion job for getIngestionJob. It replaces the ingestionJobId option.
     */
    @Metadata(description = "The ID of the ingestion job for getIngestionJob. It replaces the ingestionJobId option.",
              javaType = "String", label = "producer")
    String INGESTION_JOB_ID = "CamelAwsBedrockAgentIngestionJobId";

    /**
     * The status of the ingestion job, such as STARTING, IN_PROGRESS, COMPLETE or FAILED. Set by the consumer and by
     * getIngestionJob.
     */
    @Metadata(description = "The status of the ingestion job, such as STARTING, IN_PROGRESS, COMPLETE or FAILED. Set by the"
                            + " consumer and by getIngestionJob.",
              javaType = "software.amazon.awssdk.services.bedrockagent.model.IngestionJobStatus", label = "common")
    String INGESTION_JOB_STATUS = "CamelAwsBedrockAgentIngestionJobStatus";

    /**
     * The failure reasons of the ingestion job, set by the consumer and by the getIngestionJob operation when the job
     * has failure reasons
     */
    @Metadata(description = "The failure reasons of the ingestion job, set by the consumer and by the getIngestionJob operation when the job has failure reasons",
              javaType = "List<String>", label = "common")
    String INGESTION_JOB_FAILURE_REASONS = "CamelAwsBedrockAgentIngestionJobFailureReasons";

    /**
     * The maximum number of ingestion jobs that listIngestionJobs returns in one page. If not set, Amazon Bedrock uses
     * its default.
     */
    @Metadata(description = "The maximum number of ingestion jobs that listIngestionJobs returns in one page. If not set,"
                            + " Amazon Bedrock uses its default.",
              javaType = "Integer", label = "producer")
    String MAX_RESULTS = "CamelAwsBedrockAgentMaxResults";

    /**
     * The token of the next page of the ingestion jobs of listIngestionJobs. Set it to get that page; listIngestionJobs
     * sets it when there are more ingestion jobs, and removes it when there are none.
     */
    @Metadata(description = "The token of the next page of the ingestion jobs of listIngestionJobs. Set it to get that page;"
                            + " listIngestionJobs sets it when there are more ingestion jobs, and removes it when there are"
                            + " none.",
              javaType = "String", label = "producer")
    String NEXT_TOKEN = "CamelAwsBedrockAgentNextToken";
}
