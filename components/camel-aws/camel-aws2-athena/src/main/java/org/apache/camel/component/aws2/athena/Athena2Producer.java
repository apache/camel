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

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.Supplier;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckHelper;
import org.apache.camel.health.WritableHealthCheckRepository;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.athena.AthenaClient;
import software.amazon.awssdk.services.athena.model.EncryptionConfiguration;
import software.amazon.awssdk.services.athena.model.EncryptionOption;
import software.amazon.awssdk.services.athena.model.GetQueryExecutionRequest;
import software.amazon.awssdk.services.athena.model.GetQueryExecutionResponse;
import software.amazon.awssdk.services.athena.model.GetQueryResultsRequest;
import software.amazon.awssdk.services.athena.model.GetQueryResultsResponse;
import software.amazon.awssdk.services.athena.model.ListQueryExecutionsRequest;
import software.amazon.awssdk.services.athena.model.ListQueryExecutionsResponse;
import software.amazon.awssdk.services.athena.model.QueryExecution;
import software.amazon.awssdk.services.athena.model.QueryExecutionContext;
import software.amazon.awssdk.services.athena.model.ResultConfiguration;
import software.amazon.awssdk.services.athena.model.StartQueryExecutionRequest;
import software.amazon.awssdk.services.athena.model.StartQueryExecutionResponse;
import software.amazon.awssdk.services.athena.paginators.GetQueryResultsIterable;

/**
 * A Producer that runs queries with the AWS Athena Service.
 */
public class Athena2Producer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(Athena2Producer.class);

    // the output location and the next token that an operation set as its result, kept in exchange properties, so a
    // later operation does not take them as its input: the output location of a query is the file of its results, and
    // a next token is only valid for the operation (and query) that returned it
    private static final String OUTPUT_LOCATION_RESULT = "CamelAwsAthenaOutputLocationResult";
    private static final String NEXT_TOKEN_RESULT = "CamelAwsAthenaNextTokenResult";
    private static final String LIST_QUERY_EXECUTIONS = "listQueryExecutions";

    private record NextTokenResult(String nextToken, String readBy) {
    }

    private HealthCheck producerHealthCheck;
    private WritableHealthCheckRepository healthCheckRepository;

    public Athena2Producer(Endpoint endpoint) {
        super(endpoint);
    }

    public static Message getMessageForResponse(final Exchange exchange) {
        return exchange.getMessage();
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        Athena2Operations operation = determineOperation(exchange);
        switch (operation) {
            case getQueryExecution:
                getQueryExecution(getEndpoint().getAthenaClient(), exchange);
                break;
            case getQueryResults:
                getQueryResults(getEndpoint().getAthenaClient(), exchange);
                break;
            case listQueryExecutions:
                listQueryExecutions(getEndpoint().getAthenaClient(), exchange);
                break;
            case startQueryExecution:
                startQueryExecution(getEndpoint().getAthenaClient(), exchange);
                break;
            default:
                throw new IllegalArgumentException(
                        "Invalid operation [" + operation + "] specified.  Must be one of "
                                                   + Arrays.asList(Athena2Operations.values()));
        }
    }

    private Athena2Operations determineOperation(Exchange exchange) {
        Athena2Operations operation = exchange.getIn().getHeader(Athena2Constants.OPERATION, Athena2Operations.class);
        if (operation == null) {
            Athena2Operations defaultOperation = Athena2Operations.startQueryExecution;
            operation = getConfiguration().getOperation() == null ? defaultOperation : getConfiguration().getOperation();
        }
        return operation;
    }

    /**
     * Invokes Athena's GetQueryExecution API.
     */
    private void getQueryExecution(AthenaClient athenaClient, Exchange exchange) {
        String queryExecutionId = determineQueryExecutionId(exchange);
        GetQueryExecutionResponse getQueryExecutionResponse = doGetQueryExecution(queryExecutionId, athenaClient);
        Message message = getMessageForResponse(exchange);
        message.setHeader(Athena2Constants.QUERY_EXECUTION_ID, getQueryExecutionResponse.queryExecution().queryExecutionId());
        message.setHeader(Athena2Constants.QUERY_EXECUTION_STATE, getQueryExecutionResponse.queryExecution().status().state());
        setOutputLocationResult(exchange, outputLocationOf(getQueryExecutionResponse.queryExecution()));
        message.setBody(getQueryExecutionResponse);
    }

    private GetQueryExecutionResponse doGetQueryExecution(String queryExecutionId, AthenaClient athenaClient) {
        GetQueryExecutionRequest.Builder request = GetQueryExecutionRequest.builder();
        request.queryExecutionId(queryExecutionId);
        return athenaClient.getQueryExecution(request.build());
    }

    /**
     * Invokes Athena's GetQueryResults API. Can return different result formats by specifying a
     * {@link Athena2OutputType}.
     */
    private void getQueryResults(AthenaClient athenaClient, Exchange exchange) {
        String queryExecutionId = determineQueryExecutionId(exchange);

        Message message = getMessageForResponse(exchange);
        message.setHeader(Athena2Constants.QUERY_EXECUTION_ID, queryExecutionId);

        Athena2OutputType outputType = determineOutputType(exchange);
        if (outputType == Athena2OutputType.StreamList) {
            GetQueryResultsRequest request = doGetQueryResultsRequest(queryExecutionId, exchange).build();
            GetQueryResultsIterable response = athenaClient.getQueryResultsPaginator(request);
            message.setBody(response);
        } else if (outputType == Athena2OutputType.SelectList) {
            GetQueryResultsRequest request = doGetQueryResultsRequest(queryExecutionId, exchange).build();
            GetQueryResultsResponse response = athenaClient.getQueryResults(request);
            setNextTokenResult(exchange, response.nextToken(), nextTokenReader(queryExecutionId));
            message.setHeader(Athena2Constants.IS_TRUNCATED, ObjectHelper.isNotEmpty(response.nextToken()));
            message.setBody(response);
        } else if (outputType == Athena2OutputType.S3Pointer) {
            GetQueryExecutionResponse response = doGetQueryExecution(queryExecutionId, athenaClient);
            String outputLocation = outputLocationOf(response.queryExecution());
            message.setHeader(Athena2Constants.QUERY_EXECUTION_STATE, response.queryExecution().status().state());
            setOutputLocationResult(exchange, outputLocation);
            message.setBody(outputLocation);
        } else {
            throw new IllegalArgumentException(
                    "AWS Athena output type [" + outputType + "] is not supported.  Must be "
                                               + "one of " + Arrays.asList(Athena2OutputType.values()));
        }
    }

    private Athena2OutputType determineOutputType(Exchange exchange) {
        return getOptionalHeader(
                exchange,
                Athena2Constants.OUTPUT_TYPE,
                Athena2OutputType.class,
                () -> getConfiguration().getOutputType(),
                "output type");
    }

    private GetQueryResultsRequest.Builder doGetQueryResultsRequest(String queryExecutionId, Exchange exchange) {
        GetQueryResultsRequest.Builder request = GetQueryResultsRequest.builder();

        request.queryExecutionId(queryExecutionId);

        Integer maxResults = determineMaxResults(exchange);
        request.maxResults(maxResults);

        String nextToken = determineNextToken(exchange, nextTokenReader(queryExecutionId));
        request.nextToken(nextToken);

        return request;
    }

    /**
     * Invokes Athena's ListQueryExecutions API.
     */
    private void listQueryExecutions(AthenaClient athenaClient, Exchange exchange) {
        ListQueryExecutionsRequest.Builder request = ListQueryExecutionsRequest.builder();

        Integer maxResults = determineMaxResults(exchange);
        request.maxResults(maxResults);

        String nextToken = determineNextToken(exchange, LIST_QUERY_EXECUTIONS);
        request.nextToken(nextToken);

        String workGroup = determineWorkGroup(exchange);
        request.workGroup(workGroup);

        ListQueryExecutionsResponse response = athenaClient.listQueryExecutions(request.build());
        Message message = getMessageForResponse(exchange);
        setNextTokenResult(exchange, response.nextToken(), LIST_QUERY_EXECUTIONS);
        message.setHeader(Athena2Constants.IS_TRUNCATED, ObjectHelper.isNotEmpty(response.nextToken()));
        message.setBody(response);
    }

    /**
     * Invokes Athena's StartQueryExecution API, with support for waiting for the query to complete and retry of failed
     * queries. See the section of the user docs titled "Waiting for Query Completion and Retrying Failed Queries" to
     * learn more about the wait/retry options.
     */
    private void startQueryExecution(AthenaClient athenaClient, Exchange exchange) {
        GetQueryExecutionResponse getQueryExecutionResponse = null;

        Athena2QueryHelper athena2QueryHelper = new Athena2QueryHelper(exchange, getConfiguration());
        String queryExecutionId = null;
        while (athena2QueryHelper.shouldAttempt()) {
            queryExecutionId
                    = doStartQueryExecution(athenaClient, exchange, athena2QueryHelper.getAttempts()).queryExecutionId();
            athena2QueryHelper.markAttempt();

            while (athena2QueryHelper.shouldWait()) {
                athena2QueryHelper.doWait();

                getQueryExecutionResponse = doGetQueryExecution(queryExecutionId, athenaClient);
                athena2QueryHelper.setStatusFrom(getQueryExecutionResponse);
            }
        }

        Message message = getMessageForResponse(exchange);
        message.setHeader(Athena2Constants.QUERY_EXECUTION_ID, queryExecutionId);
        message.setHeader(Athena2Constants.QUERY_EXECUTION_STATE, getQueryExecutionResponse == null
                ? null : getQueryExecutionResponse.queryExecution().status().state());
        setOutputLocationResult(exchange, getQueryExecutionResponse == null
                ? null : outputLocationOf(getQueryExecutionResponse.queryExecution()));

        message.setHeader(Athena2Constants.START_QUERY_EXECUTION_ATTEMPTS, athena2QueryHelper.getAttempts());
        message.setHeader(Athena2Constants.START_QUERY_EXECUTION_ELAPSED_MILLIS, athena2QueryHelper.getElapsedMillis());

        message.setBody(getQueryExecutionResponse);
    }

    private StartQueryExecutionResponse doStartQueryExecution(AthenaClient athenaClient, Exchange exchange, int attemptNumber) {
        StartQueryExecutionRequest.Builder request = StartQueryExecutionRequest.builder();

        String clientRequestToken = determineClientRequestToken(exchange, attemptNumber);
        if (ObjectHelper.isNotEmpty(clientRequestToken)) {
            request.clientRequestToken(clientRequestToken);
        }

        String database = determineDatabase(exchange);
        if (ObjectHelper.isNotEmpty(database)) {
            QueryExecutionContext.Builder queryExecutionContext = QueryExecutionContext.builder();
            queryExecutionContext.database(database);
            request.queryExecutionContext(queryExecutionContext.build());
        }

        String queryString = determineQueryString(exchange);
        request.queryString(queryString);

        ResultConfiguration.Builder resultConfiguration = ResultConfiguration.builder();
        EncryptionOption encryptionOption = determineEncryptionOption(exchange);
        String kmsKey = determineKmsKey(exchange);
        boolean hasResultConfiguration = false;
        if (ObjectHelper.isNotEmpty(encryptionOption) || ObjectHelper.isNotEmpty(kmsKey)) {

            if (ObjectHelper.isEmpty(encryptionOption)) {
                throw new IllegalArgumentException("AWS Athena encryption option is required when setting KMS key.");
            }

            EncryptionConfiguration.Builder encryptionConfiguration = EncryptionConfiguration.builder();
            encryptionConfiguration.encryptionOption(encryptionOption);
            encryptionConfiguration.kmsKey(kmsKey);

            resultConfiguration.encryptionConfiguration(encryptionConfiguration.build());
            hasResultConfiguration = true;
        }

        String outputLocation = determineOutputLocation(exchange);
        if (ObjectHelper.isNotEmpty(outputLocation)) {
            resultConfiguration.outputLocation(outputLocation);
            hasResultConfiguration = true;
        }

        // Only set result configuration if there's something to configure
        if (hasResultConfiguration) {
            request.resultConfiguration(resultConfiguration.build());
        }

        String workGroup = determineWorkGroup(exchange);
        if (ObjectHelper.isNotEmpty(workGroup)) {
            request.workGroup(workGroup);
        }

        StartQueryExecutionResponse response = athenaClient.startQueryExecution(request.build());

        if (LOG.isTraceEnabled()) {
            LOG.trace("AWS Athena startQueryExecution successful, queryExecutionId={}", response.queryExecutionId());
        }
        return response;
    }

    private String determineQueryExecutionId(final Exchange exchange) {
        return getRequiredHeader(
                exchange,
                Athena2Constants.QUERY_EXECUTION_ID,
                String.class,
                () -> getConfiguration().getQueryExecutionId(),
                "AWS Athena query execution id is required.");
    }

    private Integer determineMaxResults(final Exchange exchange) {
        return getOptionalHeader(
                exchange,
                Athena2Constants.MAX_RESULTS,
                Integer.class,
                () -> getConfiguration().getMaxResults(),
                "max results");
    }

    private boolean determineIncludeTrace(final Exchange exchange) {
        Boolean includeTrace = getOptionalHeader(
                exchange,
                Athena2Constants.INCLUDE_TRACE,
                Boolean.class,
                () -> getConfiguration().isIncludeTrace(),
                "include trace");
        return ObjectHelper.isNotEmpty(includeTrace) ? includeTrace : false;
    }

    private String determineNextToken(final Exchange exchange, String reader) {
        String nextToken = exchange.getIn().getHeader(Athena2Constants.NEXT_TOKEN, String.class);
        NextTokenResult result = exchange.getProperty(NEXT_TOKEN_RESULT, NextTokenResult.class);
        if (ObjectHelper.isNotEmpty(nextToken) && result != null && nextToken.equals(result.nextToken())
                && !reader.equals(result.readBy())) {
            LOG.trace("AWS Athena next token is the result of another operation or query, not using it");
            nextToken = null;
        }
        if (ObjectHelper.isEmpty(nextToken)) {
            nextToken = getConfiguration().getNextToken();
            LOG.trace("AWS Athena next token is missing, using default one [{}]", nextToken);
        }
        return nextToken;
    }

    /**
     * The operation (and query) that a next token is valid for.
     */
    private static String nextTokenReader(String queryExecutionId) {
        return "getQueryResults " + queryExecutionId;
    }

    private static void setNextTokenResult(Exchange exchange, String nextToken, String readBy) {
        exchange.getMessage().setHeader(Athena2Constants.NEXT_TOKEN, nextToken);
        exchange.setProperty(NEXT_TOKEN_RESULT, new NextTokenResult(nextToken, readBy));
    }

    private String determineClientRequestToken(final Exchange exchange, int attemptNumber) {
        String baseToken = getOptionalHeader(
                exchange,
                Athena2Constants.CLIENT_REQUEST_TOKEN,
                String.class,
                () -> getConfiguration().getClientRequestToken(),
                "client request token");

        // On the first attempt, send the token unchanged so Athena can deduplicate the initial call.
        // On retries, derive a fixed-length token from the base token and attempt number so that
        // each retry is treated as a new query while staying within Athena's 32-128 character limit.
        if (ObjectHelper.isNotEmpty(baseToken) && attemptNumber > 0) {
            return UUID.nameUUIDFromBytes(
                    (baseToken + "#" + attemptNumber).getBytes(StandardCharsets.UTF_8)).toString();
        }

        return baseToken;
    }

    private String determineDatabase(final Exchange exchange) {
        return getOptionalHeader(
                exchange,
                Athena2Constants.DATABASE,
                String.class,
                () -> getConfiguration().getDatabase(),
                "database");
    }

    private String determineQueryString(final Exchange exchange) {
        String queryString = null;
        if (getConfiguration().isUseMessageBodyForSql()) {
            queryString = exchange.getIn().getBody(String.class);
        }

        if (ObjectHelper.isEmpty(queryString)) {
            queryString = exchange.getIn().getHeader(Athena2Constants.QUERY_STRING, String.class);
        }

        if (ObjectHelper.isEmpty(queryString)) {
            queryString = getConfiguration().getQueryString();
        }

        if (ObjectHelper.isEmpty(queryString)) {
            throw new IllegalArgumentException(
                    "AWS Athena query string is required. Set the " + Athena2Constants.QUERY_STRING
                                               + " header or the queryString option, or enable useMessageBodyForSql"
                                               + " to use the message body as the query.");
        }

        boolean includeTrace = determineIncludeTrace(exchange);
        if (includeTrace) {
            // an exchange that is not created by an endpoint has no from endpoint
            Endpoint fromEndpoint = exchange.getFromEndpoint();
            String fromEndpointUri = fromEndpoint != null
                    ? "\"fromEndpointUri\": \"" + URISupport.sanitizeUri(fromEndpoint.getEndpointUri()) + "\", "
                    : "";
            queryString = "-- {" + fromEndpointUri
                          + "\"exchangeId\": \"" + exchange.getExchangeId() + "\", "
                          + "\"exchangeFromRouteId\": \"" + exchange.getFromRouteId() + "\"}"
                          + "\n"
                          + queryString;
        }

        return queryString;
    }

    private EncryptionOption determineEncryptionOption(final Exchange exchange) {
        return getOptionalHeader(
                exchange,
                Athena2Constants.ENCRYPTION_OPTION,
                EncryptionOption.class,
                () -> getConfiguration().getEncryptionOption(),
                "encryption option");
    }

    private String determineKmsKey(final Exchange exchange) {
        return getOptionalHeader(
                exchange,
                Athena2Constants.KMS_KEY,
                String.class,
                () -> getConfiguration().getKmsKey(),
                "kms key");
    }

    private String determineOutputLocation(final Exchange exchange) {
        String outputLocation = exchange.getIn().getHeader(Athena2Constants.OUTPUT_LOCATION, String.class);
        if (ObjectHelper.isNotEmpty(outputLocation)
                && outputLocation.equals(exchange.getProperty(OUTPUT_LOCATION_RESULT, String.class))) {
            // the file with the results of an earlier query is not where this query puts its results
            LOG.trace("AWS Athena output location is the result of an earlier operation, not using it");
            outputLocation = null;
        }
        if (ObjectHelper.isEmpty(outputLocation)) {
            outputLocation = getConfiguration().getOutputLocation();
        }
        // Output location is optional - Athena can use workgroup default or managed query results
        return outputLocation;
    }

    private static void setOutputLocationResult(Exchange exchange, String outputLocation) {
        exchange.getMessage().setHeader(Athena2Constants.OUTPUT_LOCATION, outputLocation);
        exchange.setProperty(OUTPUT_LOCATION_RESULT, outputLocation);
    }

    /**
     * The location of the results of a query, null when the query has no result configuration, as with managed query
     * results.
     */
    private static String outputLocationOf(QueryExecution queryExecution) {
        ResultConfiguration resultConfiguration = queryExecution.resultConfiguration();
        return resultConfiguration != null ? resultConfiguration.outputLocation() : null;
    }

    private String determineWorkGroup(final Exchange exchange) {
        return getOptionalHeader(
                exchange,
                Athena2Constants.WORK_GROUP,
                String.class,
                () -> getConfiguration().getWorkGroup(),
                "work group");
    }

    protected Athena2Configuration getConfiguration() {
        return getEndpoint().getConfiguration();
    }

    @Override
    public Athena2Endpoint getEndpoint() {
        return (Athena2Endpoint) super.getEndpoint();
    }

    /**
     * Gets an optional value from the exchange header, falling back to configuration if not present.
     *
     * @param  exchange           the Camel exchange
     * @param  headerName         the header name to check
     * @param  headerType         the expected type
     * @param  configurationValue supplier for the configuration fallback value
     * @param  parameterName      name of the parameter for logging
     * @param  <T>                the value type
     * @return                    the value from header or configuration, may be null
     */
    private <T> T getOptionalHeader(
            Exchange exchange,
            String headerName,
            Class<T> headerType,
            Supplier<T> configurationValue,
            String parameterName) {
        T value = exchange.getIn().getHeader(headerName, headerType);
        if (ObjectHelper.isEmpty(value)) {
            value = configurationValue.get();
            LOG.trace("AWS Athena {} is missing, using default one [{}]", parameterName, value);
        }
        return value;
    }

    /**
     * Gets a required value from the exchange header, falling back to configuration if not present.
     *
     * @param  exchange                 the Camel exchange
     * @param  headerName               the header name to check
     * @param  headerType               the expected type
     * @param  configurationValue       supplier for the configuration fallback value
     * @param  errorMessage             error message if value is not found
     * @param  <T>                      the value type
     * @return                          the value from header or configuration
     * @throws IllegalArgumentException if value is not found in header or configuration
     */
    private <T> T getRequiredHeader(
            Exchange exchange,
            String headerName,
            Class<T> headerType,
            Supplier<T> configurationValue,
            String errorMessage) {
        T value = exchange.getIn().getHeader(headerName, headerType);
        if (ObjectHelper.isEmpty(value)) {
            value = configurationValue.get();
        }
        if (ObjectHelper.isEmpty(value)) {
            throw new IllegalArgumentException(errorMessage);
        }
        return value;
    }

    @Override
    protected void doStart() throws Exception {
        // health-check is optional so discover and resolve
        healthCheckRepository = HealthCheckHelper.getHealthCheckRepository(
                getEndpoint().getCamelContext(),
                "producers",
                WritableHealthCheckRepository.class);

        if (ObjectHelper.isNotEmpty(healthCheckRepository)) {
            String id = getEndpoint().getId();
            producerHealthCheck = new Athena2ProducerHealthCheck(getEndpoint(), id);
            producerHealthCheck.setEnabled(getEndpoint().getComponent().isHealthCheckProducerEnabled());
            healthCheckRepository.addHealthCheck(producerHealthCheck);
        }
    }

    @Override
    protected void doStop() throws Exception {
        if (ObjectHelper.isNotEmpty(healthCheckRepository) && ObjectHelper.isNotEmpty(producerHealthCheck)) {
            healthCheckRepository.removeHealthCheck(producerHealthCheck);
            producerHealthCheck = null;
        }
    }
}
