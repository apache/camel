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
package org.apache.camel.component.aws2.athena;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS Athena module SDK v2.
 */
public interface Athena2Constants {

    // common
    /**
     * The operation to perform: getQueryExecution, getQueryResults, listQueryExecutions or startQueryExecution. It
     * takes precedence over the operation option.
     */
    @Metadata(label = "all",
              description = "The operation to perform: getQueryExecution, getQueryResults, listQueryExecutions or"
                            + " startQueryExecution. It takes precedence over the operation option.",
              javaType = "org.apache.camel.component.aws2.athena.Athena2Operations", defaultValue = "startQueryExecution")
    String OPERATION = "CamelAwsAthenaOperation";
    /**
     * The name of the database that the query runs in. It takes precedence over the database option.
     */
    @Metadata(label = "startQueryExecution",
              description = "The name of the database that the query runs in. It takes precedence over the database option.",
              javaType = "String")
    String DATABASE = "CamelAwsAthenaDatabase";
    /**
     * The ID of the query execution. getQueryExecution and getQueryResults read the query execution with this ID, and
     * it takes precedence over the queryExecutionId option. The three operations set it to the ID of the query
     * execution.
     */
    @Metadata(label = "getQueryExecution getQueryResults startQueryExecution",
              description = "The ID of the query execution. getQueryExecution and getQueryResults read the query execution"
                            + " with this ID, and it takes precedence over the queryExecutionId option. The three operations"
                            + " set it to the ID of the query execution.",
              javaType = "String")
    String QUERY_EXECUTION_ID = "CamelAwsAthenaQueryExecutionId";
    /**
     * The name of the workgroup that startQueryExecution runs the query in, and whose query executions
     * listQueryExecutions lists. It takes precedence over the workGroup option.
     */
    @Metadata(label = "listQueryExecutions startQueryExecution",
              description = "The name of the workgroup that startQueryExecution runs the query in, and whose query executions"
                            + " listQueryExecutions lists. It takes precedence over the workGroup option.",
              javaType = "String")
    String WORK_GROUP = "CamelAwsAthenaWorkGroup";
    /**
     * The token of the next page of results. getQueryResults with outputType SelectList and listQueryExecutions set it
     * from the response, null on the last page, and read it to get that page. It takes precedence over the nextToken
     * option.
     */
    @Metadata(label = "getQueryResults listQueryExecutions",
              description = "The token of the next page of results. getQueryResults with outputType SelectList and"
                            + " listQueryExecutions set it from the response, null on the last page, and read it to get that"
                            + " page. It takes precedence over the nextToken option.",
              javaType = "String")
    String NEXT_TOKEN = "CamelAwsAthenaNextToken";
    /**
     * The maximum number of results that one request returns: rows for getQueryResults (1 to 1000), query execution IDs
     * for listQueryExecutions (0 to 50). It takes precedence over the maxResults option.
     */
    @Metadata(label = "getQueryResults listQueryExecutions",
              description = "The maximum number of results that one request returns: rows for getQueryResults (1 to 1000),"
                            + " query execution IDs for listQueryExecutions (0 to 50). It takes precedence over the"
                            + " maxResults option.",
              javaType = "Integer")
    String MAX_RESULTS = "CamelAwsAthenaMaxResults";
    /**
     * Whether more results are available: true when the response has a next token, which is then in the
     * CamelAwsAthenaNextToken header. getQueryResults sets it only with outputType SelectList.
     */
    @Metadata(label = "getQueryResults listQueryExecutions",
              description = "Whether more results are available: true when the response has a next token, which is then in"
                            + " the CamelAwsAthenaNextToken header. getQueryResults sets it only with outputType SelectList.",
              javaType = "Boolean")
    String IS_TRUNCATED = "CamelAwsAthenaIsTruncated";
    /**
     * Whether to add an SQL comment line (starting with --) before the query, with the URI of the from endpoint, the
     * exchange ID and the route ID as JSON. It takes precedence over the includeTrace option.
     */
    @Metadata(label = "startQueryExecution",
              description = "Whether to add an SQL comment line (starting with --) before the query, with the URI of the from"
                            + " endpoint, the exchange ID and the route ID as JSON. It takes precedence over the includeTrace"
                            + " option.",
              javaType = "boolean")
    String INCLUDE_TRACE = "CamelAwsAthenaIncludeTrace";
    /**
     * The location in Amazon S3 where startQueryExecution stores the query results, such as s3://path/to/query/bucket/,
     * ending with a forward slash. It takes precedence over the outputLocation option. getQueryExecution,
     * getQueryResults with outputType S3Pointer, and startQueryExecution set it to the S3 location of the results file
     * of the query: null when the query has no result configuration, or when startQueryExecution does not wait for the
     * query (waitTimeout 0).
     */
    @Metadata(label = "getQueryExecution getQueryResults startQueryExecution",
              description = "The location in Amazon S3 where startQueryExecution stores the query results, such as"
                            + " s3://path/to/query/bucket/, ending with a forward slash. It takes precedence over the"
                            + " outputLocation option. getQueryExecution, getQueryResults with outputType S3Pointer, and"
                            + " startQueryExecution set it to the S3 location of the results file of the query: null when"
                            + " the query has no result configuration, or when startQueryExecution does not wait for the"
                            + " query (waitTimeout 0).",
              javaType = "String")
    String OUTPUT_LOCATION = "CamelAwsAthenaOutputLocation";
    /**
     * How getQueryResults returns the results: StreamList, SelectList or S3Pointer. It takes precedence over the
     * outputType option.
     */
    @Metadata(label = "getQueryResults",
              description = "How getQueryResults returns the results: StreamList, SelectList or S3Pointer. It takes precedence"
                            + " over the outputType option.",
              javaType = "org.apache.camel.component.aws2.athena.Athena2OutputType")
    String OUTPUT_TYPE = "CamelAwsAthenaOutputType";
    /**
     * The state of the query execution, such as QUEUED, RUNNING, SUCCEEDED, FAILED or CANCELLED. getQueryExecution,
     * getQueryResults with outputType S3Pointer, and startQueryExecution set it. startQueryExecution sets it to null
     * when it does not wait for the query (waitTimeout 0).
     */
    @Metadata(label = "getQueryExecution getQueryResults startQueryExecution",
              description = "The state of the query execution, such as QUEUED, RUNNING, SUCCEEDED, FAILED or CANCELLED."
                            + " getQueryExecution, getQueryResults with outputType S3Pointer, and startQueryExecution set it."
                            + " startQueryExecution sets it to null when it does not wait for the query (waitTimeout 0).",
              javaType = "software.amazon.awssdk.services.athena.model.QueryExecutionState")
    String QUERY_EXECUTION_STATE = "CamelAwsAthenaQueryExecutionState"; // read only

    // startQueryExecution
    /**
     * The idempotency token of the query, a unique case-sensitive string of 32 to 128 characters. For a token it has
     * seen before, Athena starts no new query and returns the same query execution ID. Sent unchanged on the first
     * attempt; on retries, a deterministic UUID derived from the token and the attempt number is used. It takes
     * precedence over the clientRequestToken option.
     */
    @Metadata(label = "startQueryExecution",
              description = "The idempotency token of the query, a unique case-sensitive string of 32 to 128 characters. For"
                            + " a token it has seen before, Athena starts no new query and returns the same query execution"
                            + " ID. Sent unchanged on the first attempt; on retries, a deterministic UUID derived from the"
                            + " token and the attempt number is used. It takes precedence over the clientRequestToken option.",
              javaType = "String")
    String CLIENT_REQUEST_TOKEN = "CamelAwsAthenaClientRequestToken";
    /**
     * The SQL query to run. It takes precedence over the queryString option. When the useMessageBodyForSql option is
     * enabled, a non-empty message body takes precedence over this header.
     */
    @Metadata(label = "startQueryExecution",
              description = "The SQL query to run. It takes precedence over the queryString option. When the"
                            + " useMessageBodyForSql option is enabled, a non-empty message body takes precedence over this"
                            + " header.",
              javaType = "String")
    String QUERY_STRING = "CamelAwsAthenaQueryString";
    /**
     * The encryption of the query results in S3: SSE_S3, SSE_KMS or CSE_KMS. It takes precedence over the
     * encryptionOption option.
     */
    @Metadata(label = "startQueryExecution",
              description = "The encryption of the query results in S3: SSE_S3, SSE_KMS or CSE_KMS. It takes precedence over"
                            + " the encryptionOption option.",
              javaType = "software.amazon.awssdk.services.athena.model.EncryptionOption")
    String ENCRYPTION_OPTION = "CamelAwsAthenaEncryptionOption";
    /**
     * The ARN or ID of the KMS key for the SSE_KMS and CSE_KMS encryption options. It takes precedence over the kmsKey
     * option.
     */
    @Metadata(label = "startQueryExecution",
              description = "The ARN or ID of the KMS key for the SSE_KMS and CSE_KMS encryption options. It takes precedence"
                            + " over the kmsKey option.",
              javaType = "String")
    String KMS_KEY = "CamelAwsAthenaKmsKey";
    /**
     * The maximum time in milliseconds to wait for the query to complete; 0 does not wait. It takes precedence over the
     * waitTimeout option.
     */
    @Metadata(label = "startQueryExecution",
              description = "The maximum time in milliseconds to wait for the query to complete; 0 does not wait. It takes"
                            + " precedence over the waitTimeout option.",
              javaType = "long")
    String WAIT_TIMEOUT = "CamelAwsAthenaWaitTimeout";
    /**
     * The time in milliseconds before the first check of the state of the query. It takes precedence over the
     * initialDelay option.
     */
    @Metadata(label = "startQueryExecution",
              description = "The time in milliseconds before the first check of the state of the query. It takes precedence"
                            + " over the initialDelay option.",
              javaType = "long")
    String INITIAL_DELAY = "CamelAwsAthenaInitialDelay";
    /**
     * The time in milliseconds between two checks of the state of the query. It takes precedence over the delay option.
     */
    @Metadata(label = "startQueryExecution",
              description = "The time in milliseconds between two checks of the state of the query. It takes precedence over"
                            + " the delay option.",
              javaType = "long")
    String DELAY = "CamelAwsAthenaDelay";
    /**
     * The maximum number of times to start the query; 1 makes no retries. It takes precedence over the maxAttempts
     * option.
     */
    @Metadata(label = "startQueryExecution",
              description = "The maximum number of times to start the query; 1 makes no retries. It takes precedence over the"
                            + " maxAttempts option.",
              javaType = "int")
    String MAX_ATTEMPTS = "CamelAwsAthenaMaxAttempts";
    /**
     * Which failures of a completed query start it again, as a comma-separated list of never, always, retryable,
     * generic or exhausted. It takes precedence over the retry option.
     */
    @Metadata(label = "startQueryExecution",
              description = "Which failures of a completed query start it again, as a comma-separated list of never, always,"
                            + " retryable, generic or exhausted. It takes precedence over the retry option.",
              javaType = "String")
    String RETRY = "CamelAwsAthenaRetry";
    /**
     * Whether waitTimeout starts again with each attempt of the query. It takes precedence over the
     * resetWaitTimeoutOnRetry option.
     */
    @Metadata(label = "startQueryExecution",
              description = "Whether waitTimeout starts again with each attempt of the query. It takes precedence over the"
                            + " resetWaitTimeoutOnRetry option.",
              javaType = "boolean")
    String RESET_WAIT_TIMEOUT_ON_RETRY = "CamelAwsAthenaResetWaitTimeoutOnRetry";
    /**
     * The number of times that the query was started, above 1 when it was retried.
     */
    @Metadata(label = "startQueryExecution",
              description = "The number of times that the query was started, above 1 when it was retried.",
              javaType = "int")
    String START_QUERY_EXECUTION_ATTEMPTS = "CamelAwsAthenaStartQueryExecutionAttempts"; // read only
    /**
     * The time in milliseconds that startQueryExecution took, including the wait for the query to complete.
     */
    @Metadata(label = "startQueryExecution",
              description = "The time in milliseconds that startQueryExecution took, including the wait for the query to"
                            + " complete.",
              javaType = "long")
    String START_QUERY_EXECUTION_ELAPSED_MILLIS = "CamelAwsAthenaStartQueryExecutionElapsedMillis"; // read only

}
