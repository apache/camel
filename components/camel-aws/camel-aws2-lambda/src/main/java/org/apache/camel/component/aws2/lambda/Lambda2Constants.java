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
package org.apache.camel.component.aws2.lambda;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS Lambda module
 */
public interface Lambda2Constants {

    /**
     * The operation to perform. It replaces the operation option of the endpoint.
     */
    @Metadata(label = "all", description = "The operation to perform. It replaces the operation option of the endpoint.",
              javaType = "org.apache.camel.component.aws2.lambda.Lambda2Operations", required = true)
    String OPERATION = "CamelAwsLambdaOperation";
    /**
     * The name of the Amazon S3 bucket that holds the deployment package (the .zip file) of the function, used together
     * with CamelAwsLambdaS3Key. The bucket must be in the same AWS region as the function. updateFunction uses it too.
     * It cannot be combined with CamelAwsLambdaZipFile.
     */
    @Metadata(label = "createFunction",
              description = "The name of the Amazon S3 bucket that holds the deployment package (the .zip file) of the"
                            + " function, used together with CamelAwsLambdaS3Key. The bucket must be in the same AWS region as"
                            + " the function. updateFunction uses it too. It cannot be combined with CamelAwsLambdaZipFile.",
              javaType = "String")
    String S3_BUCKET = "CamelAwsLambdaS3Bucket";
    /**
     * The key of the Amazon S3 object that is the deployment package (the .zip file) of the function, used together
     * with CamelAwsLambdaS3Bucket. updateFunction uses it too.
     */
    @Metadata(label = "createFunction",
              description = "The key of the Amazon S3 object that is the deployment package (the .zip file) of the function,"
                            + " used together with CamelAwsLambdaS3Bucket. updateFunction uses it too.",
              javaType = "String")
    String S3_KEY = "CamelAwsLambdaS3Key";
    /**
     * The version of the Amazon S3 object of the deployment package, for a versioned bucket. It needs
     * CamelAwsLambdaS3Bucket and CamelAwsLambdaS3Key. updateFunction uses it too.
     */
    @Metadata(label = "createFunction",
              description = "The version of the Amazon S3 object of the deployment package, for a versioned bucket. It needs"
                            + " CamelAwsLambdaS3Bucket and CamelAwsLambdaS3Key. updateFunction uses it too.",
              javaType = "String")
    String S3_OBJECT_VERSION = "CamelAwsLambdaS3ObjectVersion";
    /**
     * The path of a local .zip file that is the deployment package of the function. updateFunction uses it too. It is
     * used only when the allowZipFileFromHeader option is true; otherwise a message with this header fails. It cannot
     * be combined with the S3 headers. Without this header and the S3 headers, the message body is the .zip file.
     */
    @Metadata(label = "createFunction",
              description = "The path of a local .zip file that is the deployment package of the function. updateFunction"
                            + " uses it too. It is used only when the allowZipFileFromHeader option is true; otherwise a"
                            + " message with this header fails. It cannot be combined with the S3 headers. Without this"
                            + " header and the S3 headers, the message body is the .zip file.",
              javaType = "String")
    String ZIP_FILE = "CamelAwsLambdaZipFile";
    /**
     * The description of the function. updateFunctionConfiguration uses it too.
     */
    @Metadata(label = "createFunction",
              description = "The description of the function. updateFunctionConfiguration uses it too.", javaType = "String")
    String DESCRIPTION = "CamelAwsLambdaDescription";
    /**
     * The ARN of the execution role of the function: the IAM role that Lambda assumes to run the function and access
     * other AWS resources. updateFunctionConfiguration uses it too, where it is optional.
     */
    @Metadata(label = "createFunction",
              description = "The ARN of the execution role of the function: the IAM role that Lambda assumes to run the"
                            + " function and access other AWS resources. updateFunctionConfiguration uses it too, where it is"
                            + " optional.",
              javaType = "String", required = true)
    String ROLE = "CamelAwsLambdaRole";
    /**
     * The identifier of the runtime of the function, for example nodejs22.x, java21 or python3.13.
     */
    @Metadata(label = "createFunction",
              description = "The identifier of the runtime of the function, for example nodejs22.x, java21 or python3.13.",
              javaType = "String", required = true)
    String RUNTIME = "CamelAwsLambdaRuntime";
    /**
     * The method in the code that Lambda calls to run the function. For Node.js it is file-name.export-name, for
     * example index.handler; for Java it is package.Class::method or package.Class.
     */
    @Metadata(label = "createFunction",
              description = "The method in the code that Lambda calls to run the function. For Node.js it is"
                            + " file-name.export-name, for example index.handler; for Java it is package.Class::method or"
                            + " package.Class.",
              javaType = "String", required = true)
    String HANDLER = "CamelAwsLambdaHandler";
    /**
     * The ARN of the Amazon SQS queue or Amazon SNS topic that is the dead-letter queue of the function: Lambda sends
     * to it the events of asynchronous invocations that fail.
     */
    @Metadata(label = "createFunction",
              description = "The ARN of the Amazon SQS queue or Amazon SNS topic that is the dead-letter queue of the"
                            + " function: Lambda sends to it the events of asynchronous invocations that fail.",
              javaType = "String")
    String TARGET_ARN = "CamelAwsLambdaTargetArn";
    /**
     * The amount of memory, in MB, available to the function at runtime. More memory also gives the function more CPU.
     * The value can be any multiple of 1 MB; Lambda uses 128 MB if not set.
     */
    @Metadata(label = "createFunction",
              description = "The amount of memory, in MB, available to the function at runtime. More memory also gives the"
                            + " function more CPU. The value can be any multiple of 1 MB; Lambda uses 128 MB if not set.",
              javaType = "Integer")
    String MEMORY_SIZE = "CamelAwsLambdaMemorySize";
    /**
     * The ARN of the AWS KMS customer managed key that encrypts the environment variables of the function. If not set,
     * Lambda uses an AWS owned key or an AWS managed key.
     */
    @Metadata(label = "createFunction",
              description = "The ARN of the AWS KMS customer managed key that encrypts the environment variables of the"
                            + " function. If not set, Lambda uses an AWS owned key or an AWS managed key.",
              javaType = "String")
    String KMS_KEY_ARN = "CamelAwsLambdaKMSKeyArn";
    /**
     * The environment variables of the function, as a Map of names to values. updateFunctionConfiguration uses it too.
     */
    @Metadata(label = "createFunction",
              description = "The environment variables of the function, as a Map of names to values."
                            + " updateFunctionConfiguration uses it too.",
              javaType = "Map<String, String>")
    String ENVIRONMENT_VARIABLES = "CamelAwsLambdaEnvironmentVariables";
    /**
     * Whether to publish a version of the function: for createFunction, the first version, together with the function;
     * for updateFunction, a new version after the code is updated.
     */
    @Metadata(label = "createFunction updateFunction",
              description = "Whether to publish a version of the function: for createFunction, the first version, together"
                            + " with the function; for updateFunction, a new version after the code is updated.",
              javaType = "Boolean")
    String PUBLISH = "CamelAwsLambdaPublish";
    /**
     * The time, in seconds, that Lambda allows the function to run before it stops it. The default is 3 seconds and the
     * maximum is 900 seconds.
     */
    @Metadata(label = "createFunction",
              description = "The time, in seconds, that Lambda allows the function to run before it stops it. The default is"
                            + " 3 seconds and the maximum is 900 seconds.",
              javaType = "Integer")
    String TIMEOUT = "CamelAwsLambdaTimeout";
    /**
     * The tags of the new function, as a Map of keys to values.
     */
    @Metadata(label = "createFunction", description = "The tags of the new function, as a Map of keys to values.",
              javaType = "Map<String, String>")
    String TAGS = "CamelAwsLambdaTags";
    /**
     * The AWS X-Ray tracing mode of the function: Active or PassThrough.
     */
    @Metadata(label = "createFunction", description = "The AWS X-Ray tracing mode of the function: Active or PassThrough.",
              javaType = "String")
    String TRACING_CONFIG = "CamelAwsLambdaTracingConfig";
    /**
     * The IDs of the security groups of the function in a VPC, as a List. Set it, together with
     * CamelAwsLambdaSubnetIds, to connect the function to a VPC.
     */
    @Metadata(label = "createFunction",
              description = "The IDs of the security groups of the function in a VPC, as a List. Set it, together with"
                            + " CamelAwsLambdaSubnetIds, to connect the function to a VPC.",
              javaType = "List<String>")
    String SECURITY_GROUP_IDS = "CamelAwsLambdaSecurityGroupIds";
    /**
     * The IDs of the subnets of the function in a VPC, as a List. Set it, together with CamelAwsLambdaSecurityGroupIds,
     * to connect the function to a VPC.
     */
    @Metadata(label = "createFunction",
              description = "The IDs of the subnets of the function in a VPC, as a List. Set it, together with"
                            + " CamelAwsLambdaSecurityGroupIds, to connect the function to a VPC.",
              javaType = "List<String>")
    String SUBNET_IDS = "CamelAwsLambdaSubnetIds";
    /**
     * The ARN of the event source, for example of an Amazon SQS queue, an Amazon Kinesis stream or a DynamoDB stream.
     * Required.
     */
    @Metadata(label = "createEventSourceMapping",
              description = "The ARN of the event source, for example of an Amazon SQS queue, an Amazon Kinesis stream or a"
                            + " DynamoDB stream. Required.",
              javaType = "String")
    String EVENT_SOURCE_ARN = "CamelAwsLambdaEventSourceArn";
    /**
     * The maximum number of records in each batch that Lambda reads from the stream or queue and sends to the function.
     * If not set, Lambda uses the default of the event source, for example 10 for Amazon SQS and 100 for Amazon
     * Kinesis.
     */
    @Metadata(label = "createEventSourceMapping",
              description = "The maximum number of records in each batch that Lambda reads from the stream or queue and sends"
                            + " to the function. If not set, Lambda uses the default of the event source, for example 10 for"
                            + " Amazon SQS and 100 for Amazon Kinesis.",
              javaType = "Integer")
    String EVENT_SOURCE_BATCH_SIZE = "CamelAwsLambdaEventSourceBatchSize";
    /**
     * The UUID of the event source mapping to delete. Required.
     */
    @Metadata(label = "deleteEventSourceMapping", description = "The UUID of the event source mapping to delete. Required.",
              javaType = "String")
    String EVENT_SOURCE_UUID = "CamelAwsLambdaEventSourceUuid";
    /**
     * The ARN of the function whose tags to list, add or remove. Required. Lambda does not support tags on an alias or
     * a version.
     */
    @Metadata(label = "listTags tagResource untagResource",
              description = "The ARN of the function whose tags to list, add or remove. Required. Lambda does not support"
                            + " tags on an alias or a version.",
              javaType = "String")
    String RESOURCE_ARN = "CamelAwsLambdaResourceArn";
    /**
     * The tags to add to the function, as a Map of keys to values. Required.
     */
    @Metadata(label = "tagResource", description = "The tags to add to the function, as a Map of keys to values. Required.",
              javaType = "Map<String, String>")
    String RESOURCE_TAGS = "CamelAwsLambdaResourceTags";
    /**
     * The keys of the tags to remove from the function, as a List. Required.
     */
    @Metadata(label = "untagResource", description = "The keys of the tags to remove from the function, as a List. Required.",
              javaType = "List<String>")
    String RESOURCE_TAG_KEYS = "CamelAwsLambdaResourceTagKeys";
    /**
     * The description of the version. If not set, the version has the description of the function.
     */
    @Metadata(label = "publishVersion",
              description = "The description of the version. If not set, the version has the description of the function.",
              javaType = "String")
    String VERSION_DESCRIPTION = "CamelAwsLambdaVersionDescription";
    /**
     * Publish the version only if the revision ID of the function matches this ID, so that no version is published when
     * the function configuration changed since you last read it.
     */
    @Metadata(label = "publishVersion",
              description = "Publish the version only if the revision ID of the function matches this ID, so that no version"
                            + " is published when the function configuration changed since you last read it.",
              javaType = "String")
    String VERSION_REVISION_ID = "CamelAwsLambdaVersionRevisionId";
    /**
     * For createAlias, the function version that the alias points to, which is required. For listAliases, only the
     * aliases that point to this version are listed.
     */
    @Metadata(label = "createAlias listAliases",
              description = "For createAlias, the function version that the alias points to, which is required. For"
                            + " listAliases, only the aliases that point to this version are listed.",
              javaType = "String")
    String FUNCTION_VERSION = "CamelAwsLambdaFunctionVersion";
    /**
     * The name of the alias. Required.
     */
    @Metadata(label = "createAlias deleteAlias getAlias", description = "The name of the alias. Required.", javaType = "String",
              required = true)
    String FUNCTION_ALIAS_NAME = "CamelAwsLambdaAliasFunctionName";
    /**
     * The description of the alias.
     */
    @Metadata(label = "createAlias", description = "The description of the alias.", javaType = "String")
    String FUNCTION_ALIAS_DESCRIPTION = "CamelAwsLambdaAliasFunctionDescription";

    // Pagination constants
    /**
     * The pagination token. Set it to the value of this header that a previous list returned, to get the next page.
     * listFunctions, listVersions, listAliases, listEventSourceMapping and listFunctionUrlConfigs set it to the token
     * of the next page, or to null when there are no more results.
     */
    @Metadata(label = "listFunctions listVersions listAliases listEventSourceMapping listTags",
              description = "The pagination token. Set it to the value of this header that a previous list returned, to get"
                            + " the next page. listFunctions, listVersions, listAliases, listEventSourceMapping and"
                            + " listFunctionUrlConfigs set it to the token of the next page, or to null when there are no more"
                            + " results.",
              javaType = "String")
    String MARKER = "CamelAwsLambdaMarker";
    /**
     * The maximum number of items to return. listFunctions, listVersions and listFunctionUrlConfigs return at most 50
     * items per call, even if this value is higher.
     */
    @Metadata(label = "listFunctions listVersions listAliases listEventSourceMapping",
              description = "The maximum number of items to return. listFunctions, listVersions and listFunctionUrlConfigs"
                            + " return at most 50 items per call, even if this value is higher.",
              javaType = "Integer")
    String MAX_ITEMS = "CamelAwsLambdaMaxItems";
    /**
     * Whether more results are available: true when the response has the token of a next page in CamelAwsLambdaMarker.
     */
    @Metadata(label = "listFunctions listVersions listAliases listEventSourceMapping",
              description = "Whether more results are available: true when the response has the token of a next page in"
                            + " CamelAwsLambdaMarker.",
              javaType = "Boolean")
    String IS_TRUNCATED = "CamelAwsLambdaIsTruncated";

    // Response metadata
    /**
     * The ARN of the function, set by createFunction, getFunctionConfiguration, updateFunctionConfiguration,
     * createFunctionUrlConfig, getFunctionUrlConfig and updateFunctionUrlConfig.
     */
    @Metadata(label = "createFunction getFunction publishVersion createAlias getAlias",
              description = "The ARN of the function, set by createFunction, getFunctionConfiguration,"
                            + " updateFunctionConfiguration, createFunctionUrlConfig, getFunctionUrlConfig and"
                            + " updateFunctionUrlConfig.",
              javaType = "String")
    String FUNCTION_ARN = "CamelAwsLambdaFunctionArn";
    /**
     * The HTTP status code of the function invocation: 200 for RequestResponse, 202 for Event and 204 for DryRun.
     */
    @Metadata(label = "invokeFunction",
              description = "The HTTP status code of the function invocation: 200 for RequestResponse, 202 for Event"
                            + " and 204 for DryRun.",
              javaType = "Integer")
    String STATUS_CODE = "CamelAwsLambdaStatusCode";
    /**
     * If present, indicates that an error occurred during function execution. The exchange does not fail: the body is
     * the JSON of the error.
     */
    @Metadata(label = "invokeFunction",
              description = "If present, indicates that an error occurred during function execution."
                            + " The exchange does not fail: the body is the JSON of the error.",
              javaType = "String")
    String FUNCTION_ERROR = "CamelAwsLambdaFunctionError";
    /**
     * The last 4 KB of the execution log, base64-encoded. Lambda returns it only when the log type is Tail (the logType
     * option or the CamelAwsLambdaLogType header).
     */
    @Metadata(label = "invokeFunction",
              description = "The last 4 KB of the execution log, base64-encoded. Lambda returns it only when the log type"
                            + " is Tail (the logType option or the CamelAwsLambdaLogType header).",
              javaType = "String")
    String LOG_RESULT = "CamelAwsLambdaLogResult";
    /**
     * How to invoke the function: RequestResponse, Event or DryRun. Overrides the invocationType option.
     */
    @Metadata(label = "invokeFunction",
              description = "How to invoke the function: RequestResponse, Event or DryRun. Overrides the invocationType"
                            + " option.",
              javaType = "String")
    String INVOCATION_TYPE = "CamelAwsLambdaInvocationType";
    /**
     * Set to Tail to get the last 4 KB of the execution log in the CamelAwsLambdaLogResult header, or None. Overrides
     * the logType option.
     */
    @Metadata(label = "invokeFunction",
              description = "Set to Tail to get the last 4 KB of the execution log in the CamelAwsLambdaLogResult header,"
                            + " or None. Overrides the logType option.",
              javaType = "String")
    String LOG_TYPE = "CamelAwsLambdaLogType";

    // Function URL constants
    /**
     * The type of authentication of the function URL: AWS_IAM allows only authenticated IAM users and roles, NONE makes
     * the URL public, so that anyone can invoke the function. Required for createFunctionUrlConfig;
     * updateFunctionUrlConfig changes the type only when it is set.
     */
    @Metadata(label = "createFunctionUrlConfig updateFunctionUrlConfig",
              description = "The type of authentication of the function URL: AWS_IAM allows only authenticated IAM users and"
                            + " roles, NONE makes the URL public, so that anyone can invoke the function. Required for"
                            + " createFunctionUrlConfig; updateFunctionUrlConfig changes the type only when it is set.",
              javaType = "String", required = true)
    String FUNCTION_URL_AUTH_TYPE = "CamelAwsLambdaFunctionUrlAuthType";
    /**
     * The qualifier of the function. For the function URL operations, the name of an alias; without it, they work on
     * the function URL of the unqualified function. getFunctionConfiguration, addPermission, removePermission and
     * getPolicy use it too, as a version number or an alias name.
     */
    @Metadata(label = "createFunctionUrlConfig updateFunctionUrlConfig getFunctionUrlConfig deleteFunctionUrlConfig",
              description = "The qualifier of the function. For the function URL operations, the name of an alias; without"
                            + " it, they work on the function URL of the unqualified function. getFunctionConfiguration,"
                            + " addPermission, removePermission and getPolicy use it too, as a version number or an alias name.",
              javaType = "String")
    String FUNCTION_URL_QUALIFIER = "CamelAwsLambdaFunctionUrlQualifier";
    /**
     * Whether the function URL allows cookies or other credentials in cross-origin (CORS) requests. Lambda defaults to
     * false.
     */
    @Metadata(label = "createFunctionUrlConfig updateFunctionUrlConfig",
              description = "Whether the function URL allows cookies or other credentials in cross-origin (CORS) requests."
                            + " Lambda defaults to false.",
              javaType = "String")
    String FUNCTION_URL_CORS_ALLOW_CREDENTIALS = "CamelAwsLambdaFunctionUrlCorsAllowCredentials";
    /**
     * The origins that can access the function URL in cross-origin (CORS) requests, as a List, for example
     * https://www.example.com, or * for all origins.
     */
    @Metadata(label = "createFunctionUrlConfig updateFunctionUrlConfig",
              description = "The origins that can access the function URL in cross-origin (CORS) requests, as a List, for"
                            + " example https://www.example.com, or * for all origins.",
              javaType = "List<String>")
    String FUNCTION_URL_CORS_ALLOW_ORIGINS = "CamelAwsLambdaFunctionUrlCorsAllowOrigins";
    /**
     * The HTTP methods allowed in cross-origin (CORS) requests to the function URL, as a List, for example GET and
     * POST, or * for all methods.
     */
    @Metadata(label = "createFunctionUrlConfig updateFunctionUrlConfig",
              description = "The HTTP methods allowed in cross-origin (CORS) requests to the function URL, as a List, for"
                            + " example GET and POST, or * for all methods.",
              javaType = "List<String>")
    String FUNCTION_URL_CORS_ALLOW_METHODS = "CamelAwsLambdaFunctionUrlCorsAllowMethods";
    /**
     * The HTTP headers that cross-origin (CORS) requests to the function URL can include, as a List.
     */
    @Metadata(label = "createFunctionUrlConfig updateFunctionUrlConfig",
              description = "The HTTP headers that cross-origin (CORS) requests to the function URL can include, as a List.",
              javaType = "List<String>")
    String FUNCTION_URL_CORS_ALLOW_HEADERS = "CamelAwsLambdaFunctionUrlCorsAllowHeaders";
    /**
     * The HTTP headers of the function response that browsers expose to the origins of cross-origin (CORS) requests, as
     * a List.
     */
    @Metadata(label = "createFunctionUrlConfig updateFunctionUrlConfig",
              description = "The HTTP headers of the function response that browsers expose to the origins of cross-origin"
                            + " (CORS) requests, as a List.",
              javaType = "List<String>")
    String FUNCTION_URL_CORS_EXPOSE_HEADERS = "CamelAwsLambdaFunctionUrlCorsExposeHeaders";
    /**
     * The time, in seconds, that browsers can cache the result of a CORS preflight request to the function URL. Lambda
     * defaults to 0, which means no caching.
     */
    @Metadata(label = "createFunctionUrlConfig updateFunctionUrlConfig",
              description = "The time, in seconds, that browsers can cache the result of a CORS preflight request to the"
                            + " function URL. Lambda defaults to 0, which means no caching.",
              javaType = "Integer")
    String FUNCTION_URL_CORS_MAX_AGE = "CamelAwsLambdaFunctionUrlCorsMaxAge";
    /**
     * The URL of the function URL, the HTTPS endpoint that invokes the function, set by createFunctionUrlConfig,
     * getFunctionUrlConfig and updateFunctionUrlConfig.
     */
    @Metadata(label = "createFunctionUrlConfig getFunctionUrlConfig",
              description = "The URL of the function URL, the HTTPS endpoint that invokes the function, set by"
                            + " createFunctionUrlConfig, getFunctionUrlConfig and updateFunctionUrlConfig.",
              javaType = "String")
    String FUNCTION_URL = "CamelAwsLambdaFunctionUrl";

    // Function configuration constants
    /**
     * The amount of memory available to the function at runtime. Increasing the function memory also increases its CPU
     * allocation. The default value is 128 MB. The value can be any multiple of 1 MB.
     */
    @Metadata(label = "updateFunctionConfiguration",
              description = "The amount of memory available to the function at runtime. Increasing the function " +
                            "memory also increases its CPU allocation. The default value is 128 MB. The value can be " +
                            "any multiple of 1 MB.",
              javaType = "Integer")
    String FUNCTION_MEMORY_SIZE = "CamelAwsLambdaFunctionMemorySize";
    /**
     * The amount of time (in seconds) that Lambda allows a function to run before stopping it. The default is 3
     * seconds. The maximum allowed value is 900 seconds.
     */
    @Metadata(label = "updateFunctionConfiguration",
              description = "The amount of time (in seconds) that Lambda allows a function to run before stopping it. " +
                            "The default is 3 seconds. The maximum allowed value is 900 seconds.",
              javaType = "Integer")
    String FUNCTION_TIMEOUT = "CamelAwsLambdaFunctionTimeout";
    /**
     * The new runtime of the function, for example java21.
     */
    @Metadata(label = "updateFunctionConfiguration",
              description = "The new runtime of the function, for example java21.", javaType = "String")
    String FUNCTION_RUNTIME = "CamelAwsLambdaFunctionRuntime";
    /**
     * The new handler of the function: the method in the code that Lambda calls to run the function.
     */
    @Metadata(label = "updateFunctionConfiguration",
              description = "The new handler of the function: the method in the code that Lambda calls to run the function.",
              javaType = "String")
    String FUNCTION_HANDLER = "CamelAwsLambdaFunctionHandler";

    // Concurrency constants
    /**
     * The number of simultaneous executions to reserve for the function.
     */
    @Metadata(label = "putFunctionConcurrency",
              description = "The number of simultaneous executions to reserve for the function.", javaType = "Integer",
              required = true)
    String RESERVED_CONCURRENT_EXECUTIONS = "CamelAwsLambdaReservedConcurrentExecutions";

    // Permission constants
    /**
     * The ID of the statement in the resource-based policy of the function: of the new statement for addPermission, of
     * the statement to remove for removePermission. Required.
     */
    @Metadata(label = "addPermission",
              description = "The ID of the statement in the resource-based policy of the function: of the new statement for"
                            + " addPermission, of the statement to remove for removePermission. Required.",
              javaType = "String", required = true)
    String STATEMENT_ID = "CamelAwsLambdaStatementId";
    /**
     * The action that the principal can use on the function. For example, lambda:InvokeFunction or lambda:GetFunction.
     */
    @Metadata(label = "addPermission",
              description = "The action that the principal can use on the function. For example, lambda:InvokeFunction " +
                            "or lambda:GetFunction.",
              javaType = "String", required = true)
    String ACTION = "CamelAwsLambdaAction";
    /**
     * The Amazon Web Services service, Amazon Web Services account, IAM user, or IAM role that invokes the function.
     * For example, s3.amazonaws.com or 123456789012.
     */
    @Metadata(label = "addPermission",
              description = "The Amazon Web Services service, Amazon Web Services account, IAM user, or IAM role that " +
                            "invokes the function. For example, s3.amazonaws.com or 123456789012.",
              javaType = "String", required = true)
    String PRINCIPAL = "CamelAwsLambdaPrincipal";
    /**
     * The Amazon Web Services account ID of the principal.
     */
    @Metadata(label = "addPermission",
              description = "The Amazon Web Services account ID of the principal.", javaType = "String")
    String SOURCE_ACCOUNT = "CamelAwsLambdaSourceAccount";
    /**
     * The ARN of the Amazon Web Services resource that invokes the function. For example, an Amazon S3 bucket or Amazon
     * SNS topic.
     */
    @Metadata(label = "addPermission",
              description = "The ARN of the Amazon Web Services resource that invokes the function. For example, " +
                            "an Amazon S3 bucket or Amazon SNS topic.",
              javaType = "String")
    String SOURCE_ARN = "CamelAwsLambdaSourceArn";
}
