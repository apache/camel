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

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.aws.common.AwsCommonConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;
import software.amazon.awssdk.core.Protocol;
import software.amazon.awssdk.services.athena.AthenaClient;
import software.amazon.awssdk.services.athena.model.EncryptionOption;

@UriParams
public class Athena2Configuration implements Cloneable, AwsCommonConfiguration {

    @UriPath(description = "A logical name of the endpoint, which you choose freely. The producer does not use it.")
    @Metadata(required = true)
    private String label;

    @UriParam(defaultValue = "startQueryExecution",
              description = "The operation that the producer performs. The CamelAwsAthenaOperation header takes precedence over"
                            + " this option.")
    private Athena2Operations operation = Athena2Operations.startQueryExecution;
    @UriParam(description = "The name of the database that startQueryExecution runs the query in, sent as the database of the"
                            + " query execution context. If not set, no database is sent. The CamelAwsAthenaDatabase header"
                            + " takes precedence over this option.")
    private String database;
    @UriParam(description = "The ID of the query execution that getQueryExecution and getQueryResults read. The"
                            + " CamelAwsAthenaQueryExecutionId header, which startQueryExecution sets, takes precedence over"
                            + " this option. These operations fail if neither is set.")
    private String queryExecutionId;
    @UriParam(description = "The name of the workgroup that startQueryExecution runs the query in, and whose query executions"
                            + " listQueryExecutions lists. If not set, Athena uses the primary workgroup. The"
                            + " CamelAwsAthenaWorkGroup header takes precedence over this option.")
    private String workGroup;
    @UriParam(description = "The token of the page of results to read, which is the NextToken of an earlier response of"
                            + " getQueryResults or listQueryExecutions. If not set, the first page is read. The"
                            + " CamelAwsAthenaNextToken header takes precedence over this option.")
    private String nextToken;
    @UriParam(description = "The maximum number of results that one request returns: rows for getQueryResults (1 to 1000),"
                            + " query execution IDs for listQueryExecutions (0 to 50). With outputType StreamList, it is the"
                            + " size of each page. If not set, Athena uses its own default. The CamelAwsAthenaMaxResults"
                            + " header takes precedence over this option.")
    private Integer maxResults;
    @UriParam(label = "advanced",
              description = "Whether startQueryExecution adds an SQL comment line (starting with --) before the query, with the"
                            + " URI of the from endpoint, the exchange ID and the route ID as JSON, to trace the query back to"
                            + " the exchange. The CamelAwsAthenaIncludeTrace header takes precedence over this option.")
    private boolean includeTrace;
    @UriParam(description = "The location in Amazon S3 where startQueryExecution stores the query results, such as"
                            + " s3://path/to/query/bucket/, ending with a forward slash. If neither this option nor the"
                            + " CamelAwsAthenaOutputLocation header (which takes precedence) is set, Athena uses the"
                            + " workgroup's output location when the workgroup enforces its own configuration, or fails"
                            + " with an InvalidRequestException if the workgroup has no location configured.")
    private String outputLocation;
    @UriParam(defaultValue = "StreamList",
              description = "How getQueryResults returns the results. StreamList, the default, returns a"
                            + " GetQueryResultsIterable that pages through all results, calling Athena as it is read."
                            + " SelectList returns one page as a GetQueryResultsResponse, at most 1000 rows, and sets the"
                            + " CamelAwsAthenaNextToken header to the token of the next page. S3Pointer returns the S3"
                            + " location of the results file as text. The CamelAwsAthenaOutputType header takes precedence"
                            + " over this option.")
    private Athena2OutputType outputType = Athena2OutputType.StreamList;
    @UriParam(label = "advanced",
              description = "The idempotency token of startQueryExecution, a unique case-sensitive string of 32 to 128"
                            + " characters. If not set, the AWS SDK generates a new token for each request. For a token it has"
                            + " seen before, Athena starts no new query and returns the same query execution ID, or fails if"
                            + " the query string differs. The token is sent unchanged on the first attempt; on retries, a"
                            + " deterministic UUID derived from the token and the attempt number is used so each retry is"
                            + " treated as a new query while remaining within the length limit. The"
                            + " CamelAwsAthenaClientRequestToken header takes precedence over this option.")
    private String clientRequestToken;
    @UriParam(description = "The SQL query to run. The CamelAwsAthenaQueryString header takes precedence over this option,"
                            + " and when useMessageBodyForSql is enabled, so does a non-empty message body."
                            + " Except for simple queries, prefer setting the query in the header to avoid having to deal"
                            + " with URL encoding issues.")
    private String queryString;
    @UriParam(label = "producer", defaultValue = "false",
              description = "Whether to use the message body as the SQL query to run. When enabled, a non-empty message body"
                            + " takes precedence over the CamelAwsAthenaQueryString header and the queryString option."
                            + " When disabled, the message body is not used as the query.")
    private boolean useMessageBodyForSql;
    @UriParam(label = "security",
              description = "The encryption of the query results that startQueryExecution stores in S3: SSE_S3, SSE_KMS or"
                            + " CSE_KMS. If not set, no encryption configuration is sent with the query. If the workgroup"
                            + " enforces its own configuration, Athena uses the encryption of the workgroup. The"
                            + " CamelAwsAthenaEncryptionOption header takes precedence over this option.")
    private EncryptionOption encryptionOption;
    @UriParam(label = "security",
              description = "The ARN or ID of the KMS key for the SSE_KMS and CSE_KMS encryption options. It requires an"
                            + " encryption option: startQueryExecution fails if kmsKey is set without one. The"
                            + " CamelAwsAthenaKmsKey header takes precedence over this option.")
    private String kmsKey;
    @UriParam(defaultValue = "0",
              description = "The maximum time in milliseconds that startQueryExecution waits for the query to complete,"
                            + " checking its state after initialDelay and then every delay. 0, the default, does not wait:"
                            + " the producer returns after starting the query, without its state, and makes no retries. A"
                            + " query that fails, or still runs when the time is up, does not fail the exchange: check the"
                            + " CamelAwsAthenaQueryExecutionState header. A negative value fails the exchange. The"
                            + " CamelAwsAthenaWaitTimeout header takes precedence over this option.")
    private long waitTimeout;
    @UriParam(defaultValue = "1000",
              description = "The time in milliseconds before startQueryExecution checks the state of the query for the first"
                            + " time; the checks after a retry wait delay instead. Used only when waitTimeout is above 0. The"
                            + " CamelAwsAthenaInitialDelay header takes precedence over this option.")
    private long initialDelay = 1000;
    @UriParam(defaultValue = "2000",
              description = "The time in milliseconds between two checks of the state of the query, after the first one."
                            + " Used only when waitTimeout is above 0. The CamelAwsAthenaDelay header takes precedence over"
                            + " this option.")
    private long delay = 2000;
    @UriParam(label = "producer",
              defaultValue = "1",
              description = "The maximum number of times that startQueryExecution starts the query; 1, the default, makes no"
                            + " retries. The query is started again only when it completed without success and the failure"
                            + " matches the retry option, which requires waitTimeout above 0. A query still running when"
                            + " waitTimeout is up is not started again. A value below 1 fails the exchange. The"
                            + " CamelAwsAthenaMaxAttempts header takes precedence over this option.")
    private int maxAttempts = 1;
    @UriParam(label = "producer",
              defaultValue = "never",
              description = "Which failures of a completed query make startQueryExecution start it again, as a comma-separated"
                            + " list: never (the default) for no retries; always for every query that did not succeed;"
                            + " generic when the reason of the failure contains GENERIC_INTERNAL_ERROR; exhausted when the"
                            + " query exhausted the resources at this scale factor; retryable for both generic and exhausted."
                            + " never, always and retryable cannot be combined with another value. Used only when"
                            + " maxAttempts is above 1 and waitTimeout above 0. The CamelAwsAthenaRetry header takes"
                            + " precedence over this option.",
              enums = "never,always,retryable,exhausted,generic", multiEnum = true)
    private String retry;
    @UriParam(label = "producer",
              defaultValue = "true",
              description = "Whether waitTimeout starts again with each attempt of the query. If true, each attempt waits up"
                            + " to waitTimeout, so the total wait can reach waitTimeout times maxAttempts. If false,"
                            + " waitTimeout is the limit for all attempts together, counted from the first start. The"
                            + " CamelAwsAthenaResetWaitTimeoutOnRetry header takes precedence over this option.")
    private boolean resetWaitTimeoutOnRetry = true;
    @UriParam(description = "To use a custom software.amazon.awssdk.services.athena.AthenaClient. When this option is set or"
                            + " autowired, the endpoint does not build a client of its own, so the credentials, region, proxy"
                            + " and endpoint override options are not used. The endpoint does not close a client that is set"
                            + " or autowired.")
    @Metadata(label = "advanced", autowired = true)
    private AthenaClient amazonAthenaClient;
    @UriParam(label = "security", security = "secret",
              description = "The access key ID of the AWS credentials. The client uses it with secretKey as static credentials,"
                            + " or with secretKey and sessionToken when useSessionCredentials is true.")
    private String accessKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret access key of the AWS credentials, which the client uses together with accessKey.")
    private String secretKey;
    @UriParam(label = "security", security = "secret",
              description = "The session token of temporary AWS credentials, for example from assuming an IAM role. The client"
                            + " uses it only when useSessionCredentials is true, together with accessKey and secretKey.")
    private String sessionToken;
    @UriParam(label = "proxy", enums = "HTTP,HTTPS", defaultValue = "HTTPS",
              description = "The protocol that the client uses to connect to the proxy. It is used only when proxyHost and"
                            + " proxyPort are set.")
    private Protocol proxyProtocol = Protocol.HTTPS;
    @UriParam(label = "proxy",
              description = "The host name of the proxy that the client sends its requests through. The proxy is used only when"
                            + " proxyPort is set as well.")
    private String proxyHost;
    @UriParam(label = "proxy",
              description = "The port of the proxy that the client sends its requests through. The proxy is used only when"
                            + " proxyHost is set as well.")
    private Integer proxyPort;
    @UriParam(enums = "ap-south-2,ap-south-1,eu-south-1,eu-south-2,us-gov-east-1,me-central-1,il-central-1,ca-central-1,eu-central-1,us-iso-west-1,eu-central-2,eu-isoe-west-1,us-west-1,us-west-2,af-south-1,eu-north-1,eu-west-3,eu-west-2,eu-west-1,ap-northeast-3,ap-northeast-2,ap-northeast-1,me-south-1,sa-east-1,ap-east-1,cn-north-1,ca-west-1,us-gov-west-1,ap-southeast-1,ap-southeast-2,us-iso-east-1,ap-southeast-3,ap-southeast-4,us-east-1,us-east-2,cn-northwest-1,us-isob-east-1,aws-global,aws-cn-global,aws-us-gov-global,aws-iso-global,aws-iso-b-global",
              description = "The AWS region of Athena, as a lowercase region ID such as eu-west-1, which is the value of"
                            + " Region.EU_WEST_1.id(). If not set, the AWS SDK takes the region from its default region"
                            + " provider chain, such as the aws.region system property or the AWS_REGION environment variable.")
    private String region;
    @UriParam(label = "security",
              description = "Whether the client loads the credentials with the default credentials provider chain of the AWS"
                            + " SDK, which looks in system properties, environment variables, the web identity token, the"
                            + " profile files, and the container and instance metadata. It takes precedence over the other"
                            + " credentials options.")
    private boolean useDefaultCredentialsProvider;
    @UriParam(label = "security", defaultValue = "false",
              description = "Whether the client loads the credentials from a profile of the AWS config and credentials files,"
                            + " the one that profileCredentialsName names. It takes precedence over useSessionCredentials,"
                            + " accessKey and secretKey, but not over useDefaultCredentialsProvider.")
    private boolean useProfileCredentialsProvider;

    @UriParam(label = "security",
              description = "Whether the client uses temporary session credentials made of accessKey, secretKey and"
                            + " sessionToken, for example after assuming an IAM role. All three are required: if one of"
                            + " the three is missing, creating the client fails.")
    private boolean useSessionCredentials;

    @UriParam(label = "security",
              description = "The name of the profile that the client loads when useProfileCredentialsProvider is true. If not"
                            + " set, the AWS SDK uses the profile that the AWS_PROFILE environment variable or the aws.profile"
                            + " system property names, or else the profile named default.")
    private String profileCredentialsName;

    @UriParam(label = "security", security = "insecure:ssl",
              description = "Whether the client trusts all TLS certificates without validating them. It applies to every"
                            + " connection of the client, not only when the endpoint is overridden.")
    private boolean trustAllCertificates;
    @UriParam(description = "Whether the client sends its requests to the URI of uriEndpointOverride instead of the endpoint of"
                            + " the AWS region. Without uriEndpointOverride this option has no effect.")
    private boolean overrideEndpoint;
    @UriParam(description = "The URI that the client sends its requests to, for example http://localhost:4566 for a local"
                            + " emulator. It is used only when overrideEndpoint is true.")
    private String uriEndpointOverride;

    public String getAccessKey() {
        return accessKey;
    }

    /**
     * The access key ID of the AWS credentials. The client uses it with secretKey as static credentials, or with
     * secretKey and sessionToken when useSessionCredentials is true.
     */
    public void setAccessKey(String accessKey) {
        this.accessKey = accessKey;
    }

    public String getSecretKey() {
        return secretKey;
    }

    /**
     * The secret access key of the AWS credentials, which the client uses together with accessKey.
     */
    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public String getSessionToken() {
        return sessionToken;
    }

    /**
     * The session token of temporary AWS credentials, for example from assuming an IAM role. The client uses it only
     * when useSessionCredentials is true, together with accessKey and secretKey.
     */
    public void setSessionToken(String sessionToken) {
        this.sessionToken = sessionToken;
    }

    public AthenaClient getAmazonAthenaClient() {
        return amazonAthenaClient;
    }

    /**
     * To use a custom software.amazon.awssdk.services.athena.AthenaClient. When this option is set or autowired, the
     * endpoint does not build a client of its own, so the credentials, region, proxy and endpoint override options are
     * not used. The endpoint does not close a client that is set or autowired.
     */
    public void setAmazonAthenaClient(AthenaClient amazonAthenaClient) {
        this.amazonAthenaClient = amazonAthenaClient;
    }

    public Protocol getProxyProtocol() {
        return proxyProtocol;
    }

    /**
     * The protocol that the client uses to connect to the proxy. It is used only when proxyHost and proxyPort are set.
     */
    public void setProxyProtocol(Protocol proxyProtocol) {
        this.proxyProtocol = proxyProtocol;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    /**
     * The host name of the proxy that the client sends its requests through. The proxy is used only when proxyPort is
     * set as well.
     */
    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }

    public Integer getProxyPort() {
        return proxyPort;
    }

    /**
     * The port of the proxy that the client sends its requests through. The proxy is used only when proxyHost is set as
     * well.
     */
    public void setProxyPort(Integer proxyPort) {
        this.proxyPort = proxyPort;
    }

    public String getRegion() {
        return region;
    }

    /**
     * The AWS region of Athena, as a lowercase region ID such as eu-west-1, which is the value of
     * Region.EU_WEST_1.id(). If not set, the AWS SDK takes the region from its default region provider chain, such as
     * the aws.region system property or the AWS_REGION environment variable.
     */
    public void setRegion(String region) {
        this.region = region;
    }

    public String getOutputLocation() {
        return outputLocation;
    }

    /**
     * The location in Amazon S3 where startQueryExecution stores the query results, such as s3://path/to/query/bucket/,
     * ending with a forward slash. If neither this option nor the CamelAwsAthenaOutputLocation header (which takes
     * precedence) is set, Athena uses the workgroup's output location when the workgroup enforces its own
     * configuration, or fails with an InvalidRequestException if the workgroup has no location configured.
     */
    public void setOutputLocation(String outputLocation) {
        this.outputLocation = outputLocation;
    }

    public Athena2OutputType getOutputType() {
        return outputType;
    }

    /**
     * How getQueryResults returns the results. StreamList, the default, returns a GetQueryResultsIterable that pages
     * through all results, calling Athena as it is read. SelectList returns one page as a GetQueryResultsResponse, at
     * most 1000 rows, and sets the CamelAwsAthenaNextToken header to the token of the next page. S3Pointer returns the
     * S3 location of the results file as text. The CamelAwsAthenaOutputType header takes precedence over this option.
     */
    public void setOutputType(Athena2OutputType outputType) {
        this.outputType = outputType;
    }

    public Athena2Operations getOperation() {
        return operation;
    }

    /**
     * The operation that the producer performs. The CamelAwsAthenaOperation header takes precedence over this option.
     */
    public void setOperation(Athena2Operations operation) {
        this.operation = operation;
    }

    public String getDatabase() {
        return database;
    }

    /**
     * The name of the database that startQueryExecution runs the query in, sent as the database of the query execution
     * context. If not set, no database is sent. The CamelAwsAthenaDatabase header takes precedence over this option.
     */
    public void setDatabase(String database) {
        this.database = database;
    }

    public String getQueryExecutionId() {
        return queryExecutionId;
    }

    /**
     * The ID of the query execution that getQueryExecution and getQueryResults read. The CamelAwsAthenaQueryExecutionId
     * header, which startQueryExecution sets, takes precedence over this option. These operations fail if neither is
     * set.
     */
    public void setQueryExecutionId(String queryExecutionId) {
        this.queryExecutionId = queryExecutionId;
    }

    public String getWorkGroup() {
        return workGroup;
    }

    /**
     * The name of the workgroup that startQueryExecution runs the query in, and whose query executions
     * listQueryExecutions lists. If not set, Athena uses the primary workgroup. The CamelAwsAthenaWorkGroup header
     * takes precedence over this option.
     */
    public void setWorkGroup(String workGroup) {
        this.workGroup = workGroup;
    }

    public Integer getMaxResults() {
        return maxResults;
    }

    /**
     * The maximum number of results that one request returns: rows for getQueryResults (1 to 1000), query execution IDs
     * for listQueryExecutions (0 to 50). With outputType StreamList, it is the size of each page. If not set, Athena
     * uses its own default. The CamelAwsAthenaMaxResults header takes precedence over this option.
     */
    public void setMaxResults(Integer maxResults) {
        this.maxResults = maxResults;
    }

    public String getNextToken() {
        return nextToken;
    }

    /**
     * The token of the page of results to read, which is the NextToken of an earlier response of getQueryResults or
     * listQueryExecutions. If not set, the first page is read. The CamelAwsAthenaNextToken header takes precedence over
     * this option.
     */
    public void setNextToken(String nextToken) {
        this.nextToken = nextToken;
    }

    public String getClientRequestToken() {
        return clientRequestToken;
    }

    /**
     * The idempotency token of startQueryExecution, a unique case-sensitive string of 32 to 128 characters. If not set,
     * the AWS SDK generates a new token for each request. For a token it has seen before, Athena starts no new query
     * and returns the same query execution ID, or fails if the query string differs. The token is sent unchanged on the
     * first attempt; on retries, a deterministic UUID derived from the token and the attempt number is used so each
     * retry is treated as a new query while remaining within the length limit. The CamelAwsAthenaClientRequestToken
     * header takes precedence over this option.
     */
    public void setClientRequestToken(String clientRequestToken) {
        this.clientRequestToken = clientRequestToken;
    }

    public EncryptionOption getEncryptionOption() {
        return encryptionOption;
    }

    /**
     * The encryption of the query results that startQueryExecution stores in S3: SSE_S3, SSE_KMS or CSE_KMS. If not
     * set, no encryption configuration is sent with the query. If the workgroup enforces its own configuration, Athena
     * uses the encryption of the workgroup. The CamelAwsAthenaEncryptionOption header takes precedence over this
     * option.
     */
    public void setEncryptionOption(EncryptionOption encryptionOption) {
        this.encryptionOption = encryptionOption;
    }

    public String getKmsKey() {
        return kmsKey;
    }

    /**
     * The ARN or ID of the KMS key for the SSE_KMS and CSE_KMS encryption options. It requires an encryption option:
     * startQueryExecution fails if kmsKey is set without one. The CamelAwsAthenaKmsKey header takes precedence over
     * this option.
     */
    public void setKmsKey(String kmsKey) {
        this.kmsKey = kmsKey;
    }

    public String getQueryString() {
        return queryString;
    }

    /**
     * The SQL query to run. The CamelAwsAthenaQueryString header takes precedence over this option, and when
     * useMessageBodyForSql is enabled, so does a non-empty message body. Except for simple queries, prefer setting the
     * query in the header to avoid having to deal with URL encoding issues.
     */
    public void setQueryString(String queryString) {
        this.queryString = queryString;
    }

    public boolean isUseMessageBodyForSql() {
        return useMessageBodyForSql;
    }

    /**
     * Whether to use the message body as the SQL query to run. When enabled, a non-empty message body takes precedence
     * over the CamelAwsAthenaQueryString header and the queryString option. When disabled, the message body is not used
     * as the query.
     */
    public void setUseMessageBodyForSql(boolean useMessageBodyForSql) {
        this.useMessageBodyForSql = useMessageBodyForSql;
    }

    public long getInitialDelay() {
        return initialDelay;
    }

    /**
     * The time in milliseconds before startQueryExecution checks the state of the query for the first time; the checks
     * after a retry wait delay instead. Used only when waitTimeout is above 0. The CamelAwsAthenaInitialDelay header
     * takes precedence over this option.
     */
    public void setInitialDelay(long initialDelay) {
        this.initialDelay = initialDelay;
    }

    public long getDelay() {
        return delay;
    }

    /**
     * The time in milliseconds between two checks of the state of the query, after the first one. Used only when
     * waitTimeout is above 0. The CamelAwsAthenaDelay header takes precedence over this option.
     */
    public void setDelay(long delay) {
        this.delay = delay;
    }

    public long getWaitTimeout() {
        return waitTimeout;
    }

    /**
     * The maximum time in milliseconds that startQueryExecution waits for the query to complete, checking its state
     * after initialDelay and then every delay. 0, the default, does not wait: the producer returns after starting the
     * query, without its state, and makes no retries. A query that fails, or still runs when the time is up, does not
     * fail the exchange: check the CamelAwsAthenaQueryExecutionState header. A negative value fails the exchange. The
     * CamelAwsAthenaWaitTimeout header takes precedence over this option.
     */
    public void setWaitTimeout(long waitTimeout) {
        this.waitTimeout = waitTimeout;
    }

    public String getRetry() {
        return retry;
    }

    /**
     * Which failures of a completed query make startQueryExecution start it again, as a comma-separated list: never
     * (the default) for no retries; always for every query that did not succeed; generic when the reason of the failure
     * contains GENERIC_INTERNAL_ERROR; exhausted when the query exhausted the resources at this scale factor; retryable
     * for both generic and exhausted. never, always and retryable cannot be combined with another value. Used only when
     * maxAttempts is above 1 and waitTimeout above 0. The CamelAwsAthenaRetry header takes precedence over this option.
     */
    public void setRetry(String retry) {
        this.retry = retry;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    /**
     * The maximum number of times that startQueryExecution starts the query; 1, the default, makes no retries. The
     * query is started again only when it completed without success and the failure matches the retry option, which
     * requires waitTimeout above 0. A query still running when waitTimeout is up is not started again. A value below 1
     * fails the exchange. The CamelAwsAthenaMaxAttempts header takes precedence over this option.
     */
    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public boolean isResetWaitTimeoutOnRetry() {
        return resetWaitTimeoutOnRetry;
    }

    /**
     * Whether waitTimeout starts again with each attempt of the query. If true, each attempt waits up to waitTimeout,
     * so the total wait can reach waitTimeout times maxAttempts. If false, waitTimeout is the limit for all attempts
     * together, counted from the first start. The CamelAwsAthenaResetWaitTimeoutOnRetry header takes precedence over
     * this option.
     */
    public void setResetWaitTimeoutOnRetry(boolean resetWaitTimeoutOnRetry) {
        this.resetWaitTimeoutOnRetry = resetWaitTimeoutOnRetry;
    }

    public boolean isIncludeTrace() {
        return includeTrace;
    }

    /**
     * Whether startQueryExecution adds an SQL comment line (starting with --) before the query, with the URI of the
     * from endpoint, the exchange ID and the route ID as JSON, to trace the query back to the exchange. The
     * CamelAwsAthenaIncludeTrace header takes precedence over this option.
     */
    public void setIncludeTrace(boolean includeTrace) {
        this.includeTrace = includeTrace;
    }

    /**
     * Whether the client loads the credentials with the default credentials provider chain of the AWS SDK, which looks
     * in system properties, environment variables, the web identity token, the profile files, and the container and
     * instance metadata. It takes precedence over the other credentials options.
     */
    public void setUseDefaultCredentialsProvider(Boolean useDefaultCredentialsProvider) {
        this.useDefaultCredentialsProvider = useDefaultCredentialsProvider;
    }

    public boolean isUseDefaultCredentialsProvider() {
        return useDefaultCredentialsProvider;
    }

    public boolean isUseProfileCredentialsProvider() {
        return useProfileCredentialsProvider;
    }

    /**
     * Whether the client loads the credentials from a profile of the AWS config and credentials files, the one that
     * profileCredentialsName names. It takes precedence over useSessionCredentials, accessKey and secretKey, but not
     * over useDefaultCredentialsProvider.
     */
    public void setUseProfileCredentialsProvider(boolean useProfileCredentialsProvider) {
        this.useProfileCredentialsProvider = useProfileCredentialsProvider;
    }

    public boolean isUseSessionCredentials() {
        return useSessionCredentials;
    }

    /**
     * Whether the client uses temporary session credentials made of accessKey, secretKey and sessionToken, for example
     * after assuming an IAM role. All three are required: if one of the three is missing, creating the client fails.
     */
    public void setUseSessionCredentials(boolean useSessionCredentials) {
        this.useSessionCredentials = useSessionCredentials;
    }

    public String getProfileCredentialsName() {
        return profileCredentialsName;
    }

    /**
     * The name of the profile that the client loads when useProfileCredentialsProvider is true. If not set, the AWS SDK
     * uses the profile that the AWS_PROFILE environment variable or the aws.profile system property names, or else the
     * profile named default.
     */
    public void setProfileCredentialsName(String profileCredentialsName) {
        this.profileCredentialsName = profileCredentialsName;
    }

    public boolean isTrustAllCertificates() {
        return trustAllCertificates;
    }

    /**
     * Whether the client trusts all TLS certificates without validating them. It applies to every connection of the
     * client, not only when the endpoint is overridden.
     */
    public void setTrustAllCertificates(boolean trustAllCertificates) {
        this.trustAllCertificates = trustAllCertificates;
    }

    public boolean isOverrideEndpoint() {
        return overrideEndpoint;
    }

    /**
     * Whether the client sends its requests to the URI of uriEndpointOverride instead of the endpoint of the AWS
     * region. Without uriEndpointOverride this option has no effect.
     */
    public void setOverrideEndpoint(boolean overrideEndpoint) {
        this.overrideEndpoint = overrideEndpoint;
    }

    public String getUriEndpointOverride() {
        return uriEndpointOverride;
    }

    /**
     * The URI that the client sends its requests to, for example http://localhost:4566 for a local emulator. It is used
     * only when overrideEndpoint is true.
     */
    public void setUriEndpointOverride(String uriEndpointOverride) {
        this.uriEndpointOverride = uriEndpointOverride;
    }

    // *************************************************
    //
    // *************************************************

    public Athena2Configuration copy() {
        try {
            return (Athena2Configuration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
