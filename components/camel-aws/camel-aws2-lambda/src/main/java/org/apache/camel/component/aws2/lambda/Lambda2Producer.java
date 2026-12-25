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

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.component.aws.common.AwsExceptionUtil;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckHelper;
import org.apache.camel.health.WritableHealthCheckRepository;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.util.CastUtils;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.lambda.LambdaClient;
import software.amazon.awssdk.services.lambda.model.AddPermissionRequest;
import software.amazon.awssdk.services.lambda.model.AddPermissionResponse;
import software.amazon.awssdk.services.lambda.model.Cors;
import software.amazon.awssdk.services.lambda.model.CreateAliasRequest;
import software.amazon.awssdk.services.lambda.model.CreateAliasResponse;
import software.amazon.awssdk.services.lambda.model.CreateEventSourceMappingRequest;
import software.amazon.awssdk.services.lambda.model.CreateEventSourceMappingResponse;
import software.amazon.awssdk.services.lambda.model.CreateFunctionRequest;
import software.amazon.awssdk.services.lambda.model.CreateFunctionResponse;
import software.amazon.awssdk.services.lambda.model.CreateFunctionUrlConfigRequest;
import software.amazon.awssdk.services.lambda.model.CreateFunctionUrlConfigResponse;
import software.amazon.awssdk.services.lambda.model.DeadLetterConfig;
import software.amazon.awssdk.services.lambda.model.DeleteAliasRequest;
import software.amazon.awssdk.services.lambda.model.DeleteAliasResponse;
import software.amazon.awssdk.services.lambda.model.DeleteEventSourceMappingRequest;
import software.amazon.awssdk.services.lambda.model.DeleteEventSourceMappingResponse;
import software.amazon.awssdk.services.lambda.model.DeleteFunctionConcurrencyRequest;
import software.amazon.awssdk.services.lambda.model.DeleteFunctionConcurrencyResponse;
import software.amazon.awssdk.services.lambda.model.DeleteFunctionRequest;
import software.amazon.awssdk.services.lambda.model.DeleteFunctionResponse;
import software.amazon.awssdk.services.lambda.model.DeleteFunctionUrlConfigRequest;
import software.amazon.awssdk.services.lambda.model.DeleteFunctionUrlConfigResponse;
import software.amazon.awssdk.services.lambda.model.Environment;
import software.amazon.awssdk.services.lambda.model.FunctionCode;
import software.amazon.awssdk.services.lambda.model.FunctionUrlAuthType;
import software.amazon.awssdk.services.lambda.model.GetAliasRequest;
import software.amazon.awssdk.services.lambda.model.GetAliasResponse;
import software.amazon.awssdk.services.lambda.model.GetFunctionConcurrencyRequest;
import software.amazon.awssdk.services.lambda.model.GetFunctionConcurrencyResponse;
import software.amazon.awssdk.services.lambda.model.GetFunctionConfigurationRequest;
import software.amazon.awssdk.services.lambda.model.GetFunctionConfigurationResponse;
import software.amazon.awssdk.services.lambda.model.GetFunctionRequest;
import software.amazon.awssdk.services.lambda.model.GetFunctionResponse;
import software.amazon.awssdk.services.lambda.model.GetFunctionUrlConfigRequest;
import software.amazon.awssdk.services.lambda.model.GetFunctionUrlConfigResponse;
import software.amazon.awssdk.services.lambda.model.GetPolicyRequest;
import software.amazon.awssdk.services.lambda.model.GetPolicyResponse;
import software.amazon.awssdk.services.lambda.model.InvokeRequest;
import software.amazon.awssdk.services.lambda.model.InvokeResponse;
import software.amazon.awssdk.services.lambda.model.ListAliasesRequest;
import software.amazon.awssdk.services.lambda.model.ListAliasesResponse;
import software.amazon.awssdk.services.lambda.model.ListEventSourceMappingsRequest;
import software.amazon.awssdk.services.lambda.model.ListEventSourceMappingsResponse;
import software.amazon.awssdk.services.lambda.model.ListFunctionUrlConfigsRequest;
import software.amazon.awssdk.services.lambda.model.ListFunctionUrlConfigsResponse;
import software.amazon.awssdk.services.lambda.model.ListFunctionsRequest;
import software.amazon.awssdk.services.lambda.model.ListFunctionsResponse;
import software.amazon.awssdk.services.lambda.model.ListTagsRequest;
import software.amazon.awssdk.services.lambda.model.ListTagsResponse;
import software.amazon.awssdk.services.lambda.model.ListVersionsByFunctionRequest;
import software.amazon.awssdk.services.lambda.model.ListVersionsByFunctionResponse;
import software.amazon.awssdk.services.lambda.model.PublishVersionRequest;
import software.amazon.awssdk.services.lambda.model.PublishVersionResponse;
import software.amazon.awssdk.services.lambda.model.PutFunctionConcurrencyRequest;
import software.amazon.awssdk.services.lambda.model.PutFunctionConcurrencyResponse;
import software.amazon.awssdk.services.lambda.model.RemovePermissionRequest;
import software.amazon.awssdk.services.lambda.model.RemovePermissionResponse;
import software.amazon.awssdk.services.lambda.model.TagResourceRequest;
import software.amazon.awssdk.services.lambda.model.TagResourceResponse;
import software.amazon.awssdk.services.lambda.model.TracingConfig;
import software.amazon.awssdk.services.lambda.model.UntagResourceRequest;
import software.amazon.awssdk.services.lambda.model.UntagResourceResponse;
import software.amazon.awssdk.services.lambda.model.UpdateFunctionCodeRequest;
import software.amazon.awssdk.services.lambda.model.UpdateFunctionCodeResponse;
import software.amazon.awssdk.services.lambda.model.UpdateFunctionConfigurationRequest;
import software.amazon.awssdk.services.lambda.model.UpdateFunctionConfigurationResponse;
import software.amazon.awssdk.services.lambda.model.UpdateFunctionUrlConfigRequest;
import software.amazon.awssdk.services.lambda.model.UpdateFunctionUrlConfigResponse;
import software.amazon.awssdk.services.lambda.model.VpcConfig;

/**
 * A Producer which sends messages to the Amazon Web Service Lambda <a href="https://aws.amazon.com/lambda/">AWS
 * Lambda</a>
 */
public class Lambda2Producer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(Lambda2Producer.class);
    public static final String MISSING_RESOURCE_ARN = "The resource ARN must be specified";

    private HealthCheck producerHealthCheck;
    private WritableHealthCheckRepository healthCheckRepository;

    public Lambda2Producer(final Endpoint endpoint) {
        super(endpoint);
    }

    @Override
    public void process(final Exchange exchange) throws Exception {
        switch (determineOperation(exchange)) {
            case getFunction:
                getFunction(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case createFunction:
                createFunction(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case deleteFunction:
                deleteFunction(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case invokeFunction:
                invokeFunction(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case listFunctions:
                listFunctions(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case updateFunction:
                updateFunction(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case createEventSourceMapping:
                createEventSourceMapping(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case deleteEventSourceMapping:
                deleteEventSourceMapping(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case listEventSourceMapping:
                listEventSourceMapping(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case listTags:
                listTags(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case tagResource:
                tagResource(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case untagResource:
                untagResource(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case publishVersion:
                publishVersion(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case listVersions:
                listVersions(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case createAlias:
                createAlias(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case deleteAlias:
                deleteAlias(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case getAlias:
                getAlias(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case listAliases:
                listAliases(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case createFunctionUrlConfig:
                createFunctionUrlConfig(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case getFunctionUrlConfig:
                getFunctionUrlConfig(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case updateFunctionUrlConfig:
                updateFunctionUrlConfig(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case deleteFunctionUrlConfig:
                deleteFunctionUrlConfig(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case listFunctionUrlConfigs:
                listFunctionUrlConfigs(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case getFunctionConfiguration:
                getFunctionConfiguration(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case updateFunctionConfiguration:
                updateFunctionConfiguration(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case putFunctionConcurrency:
                putFunctionConcurrency(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case deleteFunctionConcurrency:
                deleteFunctionConcurrency(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case getFunctionConcurrency:
                getFunctionConcurrency(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case addPermission:
                addPermission(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case removePermission:
                removePermission(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            case getPolicy:
                getPolicy(getEndpoint().getAwsLambdaClient(), exchange);
                break;
            default:
                throw new IllegalArgumentException("Unsupported operation");
        }
    }

    private void getFunction(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        GetFunctionRequest request = null;
        GetFunctionResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(GetFunctionRequest.class);
        } else {
            GetFunctionRequest.Builder builder = GetFunctionRequest.builder();
            builder.functionName(getEndpoint().getFunction());
            request = builder.build();
        }
        try {
            result = lambdaClient
                    .getFunction(request);
        } catch (AwsServiceException ase) {
            LOG.trace("getFunction command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void deleteFunction(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        DeleteFunctionRequest request = null;
        DeleteFunctionResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(DeleteFunctionRequest.class);
        } else {
            DeleteFunctionRequest.Builder builder = DeleteFunctionRequest.builder();
            builder.functionName(getEndpoint().getFunction());
            request = builder.build();
        }
        try {
            result = lambdaClient
                    .deleteFunction(request);
        } catch (AwsServiceException ase) {
            LOG.trace("deleteFunction command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void listFunctions(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        ListFunctionsRequest request = null;
        ListFunctionsResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(ListFunctionsRequest.class);
        } else {
            ListFunctionsRequest.Builder builder = ListFunctionsRequest.builder();
            String marker = getOptionalHeader(exchange, Lambda2Constants.MARKER, String.class);
            if (ObjectHelper.isNotEmpty(marker)) {
                builder.marker(marker);
            }
            Integer maxItems = getOptionalHeader(exchange, Lambda2Constants.MAX_ITEMS, Integer.class);
            if (ObjectHelper.isNotEmpty(maxItems)) {
                builder.maxItems(maxItems);
            }
            request = builder.build();
        }
        try {
            result = lambdaClient.listFunctions(request);
        } catch (AwsServiceException ase) {
            LOG.trace("listFunctions command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
        message.setHeader(Lambda2Constants.MARKER, result.nextMarker());
        message.setHeader(Lambda2Constants.IS_TRUNCATED, ObjectHelper.isNotEmpty(result.nextMarker()));
    }

    private void invokeFunction(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        InvokeRequest request = null;
        InvokeResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(InvokeRequest.class);
        } else {
            InvokeRequest.Builder builder = InvokeRequest.builder();
            builder.functionName(getEndpoint().getFunction()).payload(determinePayload(exchange));
            String invocationType = exchange.getIn().getHeader(Lambda2Constants.INVOCATION_TYPE, String.class);
            if (ObjectHelper.isEmpty(invocationType)) {
                invocationType = getConfiguration().getInvocationType();
            }
            if (ObjectHelper.isNotEmpty(invocationType)) {
                builder.invocationType(invocationType);
            }
            String logType = exchange.getIn().getHeader(Lambda2Constants.LOG_TYPE, String.class);
            if (ObjectHelper.isEmpty(logType)) {
                logType = getConfiguration().getLogType();
            }
            if (ObjectHelper.isNotEmpty(logType)) {
                builder.logType(logType);
            }
            request = builder.build();
        }
        try {
            result = lambdaClient.invoke(request);
        } catch (AwsServiceException ase) {
            LOG.trace("invokeFunction command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        // an Event or DryRun invocation answers with an empty payload
        message.setBody(result.payload() != null ? result.payload().asUtf8String() : null);
        message.setHeader(Lambda2Constants.STATUS_CODE, result.statusCode());
        message.setHeader(Lambda2Constants.FUNCTION_ERROR, result.functionError());
        message.setHeader(Lambda2Constants.LOG_RESULT, result.logResult());
    }

    /**
     * The payload of invokeFunction: none without a body, the bytes of a byte[] or a stream as they are, else the body
     * as text in UTF-8.
     */
    private static SdkBytes determinePayload(Exchange exchange) {
        Object body = exchange.getIn().getBody();
        if (body == null) {
            return null;
        }
        if (body instanceof byte[] bytes) {
            return SdkBytes.fromByteArray(bytes);
        }
        if (body instanceof InputStream inputStream) {
            return SdkBytes.fromInputStream(inputStream);
        }
        String text = exchange.getIn().getBody(String.class);
        return text != null ? SdkBytes.fromUtf8String(text) : null;
    }

    /**
     * The code of createFunction and updateFunction: the zip file of the CamelAwsLambdaZipFile header, or the S3
     * location of the S3 headers, or else the body as the zip. The zip file header is used only when
     * allowZipFileFromHeader is enabled.
     */
    private static FunctionCodeSource determineFunctionCode(Exchange exchange, boolean allowZipFileFromHeader)
            throws IOException {
        Message in = exchange.getIn();
        String zipFile = in.getHeader(Lambda2Constants.ZIP_FILE, String.class);
        if (ObjectHelper.isNotEmpty(zipFile) && !allowZipFileFromHeader) {
            throw new IllegalArgumentException(
                    "The " + Lambda2Constants.ZIP_FILE + " header is set, but the endpoint does not allow it: set the"
                                               + " allowZipFileFromHeader option to true, or set the zip file as the"
                                               + " message body");
        }
        String s3Bucket = in.getHeader(Lambda2Constants.S3_BUCKET, String.class);
        String s3Key = in.getHeader(Lambda2Constants.S3_KEY, String.class);
        String s3ObjectVersion = in.getHeader(Lambda2Constants.S3_OBJECT_VERSION, String.class);
        boolean s3Location = ObjectHelper.isNotEmpty(s3Bucket) || ObjectHelper.isNotEmpty(s3Key)
                || ObjectHelper.isNotEmpty(s3ObjectVersion);

        if (ObjectHelper.isNotEmpty(zipFile) && s3Location) {
            throw new IllegalArgumentException(
                    "Set the code of the function with the " + Lambda2Constants.ZIP_FILE
                                               + " header or with the S3 headers, not both");
        }
        if (s3Location) {
            if (ObjectHelper.isEmpty(s3Bucket) || ObjectHelper.isEmpty(s3Key)) {
                throw new IllegalArgumentException(
                        "The S3 location of the code needs both the " + Lambda2Constants.S3_BUCKET + " and the "
                                                   + Lambda2Constants.S3_KEY + " headers");
            }
            return new FunctionCodeSource(
                    null, s3Bucket, s3Key, ObjectHelper.isNotEmpty(s3ObjectVersion) ? s3ObjectVersion : null);
        }
        if (ObjectHelper.isNotEmpty(zipFile)) {
            try (FileInputStream inputStream = new FileInputStream(zipFile)) {
                return new FunctionCodeSource(SdkBytes.fromInputStream(inputStream), null, null, null);
            }
        }
        Object body = in.getBody();
        if (ObjectHelper.isEmpty(body)) {
            throw new IllegalArgumentException(
                    "The code of the function must be set: the zip of the code as the body, the " + Lambda2Constants.ZIP_FILE
                                               + " header, or the " + Lambda2Constants.S3_BUCKET + " and "
                                               + Lambda2Constants.S3_KEY + " headers");
        }
        ByteBuffer zip = in.getBody(ByteBuffer.class);
        if (zip == null) {
            throw new IllegalArgumentException(
                    "The body must be the zip of the code as bytes, a stream or a file, but it is a "
                                               + body.getClass().getName()
                                               + ": or set the " + Lambda2Constants.ZIP_FILE + " header, or the "
                                               + Lambda2Constants.S3_BUCKET + " and " + Lambda2Constants.S3_KEY + " headers");
        }
        return new FunctionCodeSource(SdkBytes.fromByteBuffer(zip), null, null, null);
    }

    /**
     * The code of a function: either the zip or the S3 location.
     */
    private record FunctionCodeSource(SdkBytes zipFile, String s3Bucket, String s3Key, String s3ObjectVersion) {
    }

    @SuppressWarnings("unchecked")
    private void createFunction(LambdaClient lambdaClient, Exchange exchange) throws Exception {
        CreateFunctionRequest request = null;
        CreateFunctionResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(CreateFunctionRequest.class);
        } else {
            CreateFunctionRequest.Builder builder = CreateFunctionRequest.builder();
            builder.functionName(getEndpoint().getFunction());

            FunctionCodeSource code = determineFunctionCode(exchange, getConfiguration().isAllowZipFileFromHeader());
            builder.code(FunctionCode.builder().zipFile(code.zipFile()).s3Bucket(code.s3Bucket()).s3Key(code.s3Key())
                    .s3ObjectVersion(code.s3ObjectVersion()).build());

            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.ROLE))) {
                builder.role(exchange.getIn().getHeader(Lambda2Constants.ROLE, String.class));
            } else {
                throw new IllegalArgumentException("Role must be specified");
            }

            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.RUNTIME))) {
                builder.runtime(exchange.getIn().getHeader(Lambda2Constants.RUNTIME, String.class));
            } else {
                throw new IllegalArgumentException("Runtime must be specified");
            }

            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.HANDLER))) {
                builder.handler(exchange.getIn().getHeader(Lambda2Constants.HANDLER, String.class));
            } else {
                throw new IllegalArgumentException("Handler must be specified");
            }

            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.DESCRIPTION))) {
                String description = exchange.getIn().getHeader(Lambda2Constants.DESCRIPTION, String.class);
                builder.description(description);
            }

            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.TARGET_ARN))) {
                String targetArn = exchange.getIn().getHeader(Lambda2Constants.TARGET_ARN, String.class);
                builder.deadLetterConfig(DeadLetterConfig.builder().targetArn(targetArn).build());
            }

            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.MEMORY_SIZE))) {
                Integer memorySize = exchange.getIn().getHeader(Lambda2Constants.MEMORY_SIZE, Integer.class);
                builder.memorySize(memorySize);
            }

            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.KMS_KEY_ARN))) {
                String kmsKeyARN = exchange.getIn().getHeader(Lambda2Constants.KMS_KEY_ARN, String.class);
                builder.kmsKeyArn(kmsKeyARN);
            }
            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.PUBLISH))) {
                Boolean publish = exchange.getIn().getHeader(Lambda2Constants.PUBLISH, Boolean.class);
                builder.publish(publish);
            }

            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.TIMEOUT))) {
                Integer timeout = exchange.getIn().getHeader(Lambda2Constants.TIMEOUT, Integer.class);
                builder.timeout(timeout);
            }

            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.TRACING_CONFIG))) {
                String tracingConfigMode = exchange.getIn().getHeader(Lambda2Constants.TRACING_CONFIG, String.class);
                builder.tracingConfig(TracingConfig.builder().mode(tracingConfigMode).build());
            }

            Map<String, String> environmentVariables
                    = CastUtils.cast(exchange.getIn().getHeader(Lambda2Constants.ENVIRONMENT_VARIABLES, Map.class));
            if (ObjectHelper.isNotEmpty(environmentVariables)) {
                builder.environment(Environment.builder().variables(environmentVariables).build());
            }

            Map<String, String> tags = CastUtils.cast(exchange.getIn().getHeader(Lambda2Constants.TAGS, Map.class));
            if (ObjectHelper.isNotEmpty(tags)) {
                builder.tags(tags);
            }

            List<String> securityGroupIds = CastUtils.cast(exchange.getIn().getHeader(Lambda2Constants.SECURITY_GROUP_IDS,
                    (Class<List<String>>) (Object) List.class));
            List<String> subnetIds = CastUtils.cast(
                    exchange.getIn().getHeader(Lambda2Constants.SUBNET_IDS, (Class<List<String>>) (Object) List.class));
            if (ObjectHelper.isNotEmpty(securityGroupIds) || ObjectHelper.isNotEmpty(subnetIds)) {
                VpcConfig.Builder vpcConfig = VpcConfig.builder();
                if (ObjectHelper.isNotEmpty(securityGroupIds)) {
                    vpcConfig.securityGroupIds(securityGroupIds);
                }
                if (ObjectHelper.isNotEmpty(subnetIds)) {
                    vpcConfig.subnetIds(subnetIds);
                }
                builder.vpcConfig(vpcConfig.build());
            }

            request = builder.build();
        }
        try {
            result = lambdaClient.createFunction(request);
        } catch (AwsServiceException ase) {
            LOG.trace("createFunction command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }

        Message message = getMessageForResponse(exchange);
        message.setBody(result);
        message.setHeader(Lambda2Constants.FUNCTION_ARN, result.functionArn());
    }

    private void updateFunction(LambdaClient lambdaClient, Exchange exchange) throws Exception {
        UpdateFunctionCodeRequest request = null;
        UpdateFunctionCodeResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(UpdateFunctionCodeRequest.class);
        } else {
            UpdateFunctionCodeRequest.Builder builder = UpdateFunctionCodeRequest.builder();
            builder.functionName(getEndpoint().getFunction());

            FunctionCodeSource code = determineFunctionCode(exchange, getConfiguration().isAllowZipFileFromHeader());
            builder.zipFile(code.zipFile()).s3Bucket(code.s3Bucket()).s3Key(code.s3Key())
                    .s3ObjectVersion(code.s3ObjectVersion());

            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.PUBLISH))) {
                Boolean publish = exchange.getIn().getHeader(Lambda2Constants.PUBLISH, Boolean.class);
                builder.publish(publish);
            }

            request = builder.build();
        }
        try {
            result = lambdaClient.updateFunctionCode(request);

        } catch (AwsServiceException ase) {
            LOG.trace("updateFunction command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }

        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void createEventSourceMapping(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        CreateEventSourceMappingRequest request = null;
        CreateEventSourceMappingResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(CreateEventSourceMappingRequest.class);
        } else {
            CreateEventSourceMappingRequest.Builder builder = CreateEventSourceMappingRequest.builder();
            builder.functionName(getEndpoint().getFunction());
            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.EVENT_SOURCE_ARN))) {
                builder.eventSourceArn(exchange.getIn().getHeader(Lambda2Constants.EVENT_SOURCE_ARN, String.class));
            } else {
                throw new IllegalArgumentException("Event Source Arn must be specified");
            }
            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.EVENT_SOURCE_BATCH_SIZE))) {
                Integer batchSize = exchange.getIn().getHeader(Lambda2Constants.EVENT_SOURCE_BATCH_SIZE, Integer.class);
                builder.batchSize(batchSize);
            }
            request = builder.build();
        }
        try {
            result = lambdaClient.createEventSourceMapping(request);
        } catch (AwsServiceException ase) {
            LOG.trace("createEventSourceMapping command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void deleteEventSourceMapping(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        DeleteEventSourceMappingRequest request = null;
        DeleteEventSourceMappingResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(DeleteEventSourceMappingRequest.class);
        } else {
            DeleteEventSourceMappingRequest.Builder builder = DeleteEventSourceMappingRequest.builder();
            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.EVENT_SOURCE_UUID))) {
                builder.uuid(exchange.getIn().getHeader(Lambda2Constants.EVENT_SOURCE_UUID, String.class));
            } else {
                throw new IllegalArgumentException("Event Source UUID must be specified");
            }
            request = builder.build();
        }

        try {
            result = lambdaClient.deleteEventSourceMapping(request);
        } catch (AwsServiceException ase) {
            LOG.trace("deleteEventSourceMapping command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void listEventSourceMapping(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        ListEventSourceMappingsRequest request = null;
        ListEventSourceMappingsResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(ListEventSourceMappingsRequest.class);
        } else {
            ListEventSourceMappingsRequest.Builder builder = ListEventSourceMappingsRequest.builder();
            builder.functionName(getEndpoint().getFunction());
            String marker = getOptionalHeader(exchange, Lambda2Constants.MARKER, String.class);
            if (ObjectHelper.isNotEmpty(marker)) {
                builder.marker(marker);
            }
            Integer maxItems = getOptionalHeader(exchange, Lambda2Constants.MAX_ITEMS, Integer.class);
            if (ObjectHelper.isNotEmpty(maxItems)) {
                builder.maxItems(maxItems);
            }
            request = builder.build();
        }
        try {
            result = lambdaClient.listEventSourceMappings(request);
        } catch (AwsServiceException ase) {
            LOG.trace("listEventSourceMapping command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
        message.setHeader(Lambda2Constants.MARKER, result.nextMarker());
        message.setHeader(Lambda2Constants.IS_TRUNCATED, ObjectHelper.isNotEmpty(result.nextMarker()));
    }

    private void listTags(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        ListTagsRequest request = null;
        ListTagsResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(ListTagsRequest.class);
        } else {
            ListTagsRequest.Builder builder = ListTagsRequest.builder();
            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.RESOURCE_ARN))) {
                String resource = exchange.getIn().getHeader(Lambda2Constants.RESOURCE_ARN, String.class);
                builder.resource(resource);
            } else {
                throw new IllegalArgumentException(MISSING_RESOURCE_ARN);
            }
            request = builder.build();
        }
        try {
            result = lambdaClient.listTags(request);
        } catch (AwsServiceException ase) {
            LOG.trace("listTags command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    @SuppressWarnings("unchecked")
    private void tagResource(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        TagResourceRequest request = null;
        TagResourceResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(TagResourceRequest.class);
        } else {
            TagResourceRequest.Builder builder = TagResourceRequest.builder();
            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.RESOURCE_ARN))) {
                String resource = exchange.getIn().getHeader(Lambda2Constants.RESOURCE_ARN, String.class);
                builder.resource(resource);
            } else {
                throw new IllegalArgumentException(MISSING_RESOURCE_ARN);
            }
            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.RESOURCE_TAGS))) {
                Map<String, String> tags = exchange.getIn().getHeader(Lambda2Constants.RESOURCE_TAGS, Map.class);
                builder.tags(tags);
            } else {
                throw new IllegalArgumentException("The tags must be specified");
            }
            request = builder.build();
        }
        try {
            result = lambdaClient.tagResource(request);
        } catch (AwsServiceException ase) {
            LOG.trace("tagResource command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    @SuppressWarnings("unchecked")
    private void untagResource(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        UntagResourceRequest request = null;
        UntagResourceResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(UntagResourceRequest.class);
        } else {
            UntagResourceRequest.Builder builder = UntagResourceRequest.builder();
            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.RESOURCE_ARN))) {
                String resource = exchange.getIn().getHeader(Lambda2Constants.RESOURCE_ARN, String.class);
                builder.resource(resource);
            } else {
                throw new IllegalArgumentException(MISSING_RESOURCE_ARN);
            }
            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.RESOURCE_TAG_KEYS))) {
                List<String> tagKeys = exchange.getIn().getHeader(Lambda2Constants.RESOURCE_TAG_KEYS, List.class);
                builder.tagKeys(tagKeys);
            } else {
                throw new IllegalArgumentException("The tag keys must be specified");
            }
            request = builder.build();
        }
        try {
            result = lambdaClient.untagResource(request);
        } catch (AwsServiceException ase) {
            LOG.trace("untagResource command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void publishVersion(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        PublishVersionRequest request = null;
        PublishVersionResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(PublishVersionRequest.class);
        } else {
            PublishVersionRequest.Builder builder = PublishVersionRequest.builder();
            builder.functionName(getEndpoint().getFunction());
            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.VERSION_DESCRIPTION))) {
                String description = exchange.getIn().getHeader(Lambda2Constants.VERSION_DESCRIPTION, String.class);
                builder.description(description);
            }
            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.VERSION_REVISION_ID))) {
                String revisionId = exchange.getIn().getHeader(Lambda2Constants.VERSION_REVISION_ID, String.class);
                builder.revisionId(revisionId);
            }
            request = builder.build();
        }
        try {
            result = lambdaClient.publishVersion(request);
        } catch (AwsServiceException ase) {
            LOG.trace("publishVersion command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void listVersions(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        ListVersionsByFunctionRequest request = null;
        ListVersionsByFunctionResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(ListVersionsByFunctionRequest.class);
        } else {
            ListVersionsByFunctionRequest.Builder builder = ListVersionsByFunctionRequest.builder();
            builder.functionName(getEndpoint().getFunction());
            String marker = getOptionalHeader(exchange, Lambda2Constants.MARKER, String.class);
            if (ObjectHelper.isNotEmpty(marker)) {
                builder.marker(marker);
            }
            Integer maxItems = getOptionalHeader(exchange, Lambda2Constants.MAX_ITEMS, Integer.class);
            if (ObjectHelper.isNotEmpty(maxItems)) {
                builder.maxItems(maxItems);
            }
            request = builder.build();
        }
        try {
            result = lambdaClient.listVersionsByFunction(request);
        } catch (AwsServiceException ase) {
            LOG.trace("listVersions command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
        message.setHeader(Lambda2Constants.MARKER, result.nextMarker());
        message.setHeader(Lambda2Constants.IS_TRUNCATED, ObjectHelper.isNotEmpty(result.nextMarker()));
    }

    private void createAlias(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        CreateAliasRequest request = null;
        CreateAliasResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(CreateAliasRequest.class);
        } else {
            CreateAliasRequest.Builder builder = CreateAliasRequest.builder();
            builder.functionName(getEndpoint().getFunction());
            String version = exchange.getIn().getHeader(Lambda2Constants.FUNCTION_VERSION, String.class);
            String aliasName = exchange.getIn().getHeader(Lambda2Constants.FUNCTION_ALIAS_NAME, String.class);
            if (ObjectHelper.isEmpty(version) || ObjectHelper.isEmpty(aliasName)) {
                throw new IllegalArgumentException("Function Version and alias must be specified to create an alias");
            }
            builder.functionVersion(version);
            builder.name(aliasName);
            if (ObjectHelper.isNotEmpty(exchange.getIn().getHeader(Lambda2Constants.FUNCTION_ALIAS_DESCRIPTION))) {
                String aliasDescription
                        = exchange.getIn().getHeader(Lambda2Constants.FUNCTION_ALIAS_DESCRIPTION, String.class);
                builder.description(aliasDescription);
            }
            request = builder.build();
        }
        try {
            result = lambdaClient.createAlias(request);
        } catch (AwsServiceException ase) {
            LOG.trace("createAlias command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void deleteAlias(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        DeleteAliasRequest request = null;
        DeleteAliasResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(DeleteAliasRequest.class);
        } else {
            DeleteAliasRequest.Builder builder = DeleteAliasRequest.builder();
            builder.functionName(getEndpoint().getFunction());
            String aliasName = exchange.getIn().getHeader(Lambda2Constants.FUNCTION_ALIAS_NAME, String.class);
            if (ObjectHelper.isEmpty(aliasName)) {
                throw new IllegalArgumentException("Function alias must be specified to delete an alias");
            }
            builder.name(aliasName);
            request = builder.build();
        }
        try {
            result = lambdaClient.deleteAlias(request);
        } catch (AwsServiceException ase) {
            LOG.trace("deleteAlias command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void getAlias(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        GetAliasRequest request = null;
        GetAliasResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(GetAliasRequest.class);
        } else {
            GetAliasRequest.Builder builder = GetAliasRequest.builder();
            builder.functionName(getEndpoint().getFunction());
            String aliasName = exchange.getIn().getHeader(Lambda2Constants.FUNCTION_ALIAS_NAME, String.class);
            if (ObjectHelper.isEmpty(aliasName)) {
                throw new IllegalArgumentException("Function alias must be specified to get an alias");
            }
            builder.name(aliasName);
            request = builder.build();
        }
        try {
            result = lambdaClient.getAlias(request);
        } catch (AwsServiceException ase) {
            LOG.trace("getAlias command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void listAliases(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        ListAliasesRequest request = null;
        ListAliasesResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(ListAliasesRequest.class);
        } else {
            ListAliasesRequest.Builder builder = ListAliasesRequest.builder();
            builder.functionName(getEndpoint().getFunction());
            String version = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_VERSION, String.class);
            if (ObjectHelper.isNotEmpty(version)) {
                builder.functionVersion(version);
            }
            String marker = getOptionalHeader(exchange, Lambda2Constants.MARKER, String.class);
            if (ObjectHelper.isNotEmpty(marker)) {
                builder.marker(marker);
            }
            Integer maxItems = getOptionalHeader(exchange, Lambda2Constants.MAX_ITEMS, Integer.class);
            if (ObjectHelper.isNotEmpty(maxItems)) {
                builder.maxItems(maxItems);
            }
            request = builder.build();
        }
        try {
            result = lambdaClient.listAliases(request);
        } catch (AwsServiceException ase) {
            LOG.trace("listAliases command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
        message.setHeader(Lambda2Constants.MARKER, result.nextMarker());
        message.setHeader(Lambda2Constants.IS_TRUNCATED, ObjectHelper.isNotEmpty(result.nextMarker()));
    }

    private void createFunctionUrlConfig(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        CreateFunctionUrlConfigRequest request = null;
        CreateFunctionUrlConfigResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(CreateFunctionUrlConfigRequest.class);
        } else {
            CreateFunctionUrlConfigRequest.Builder builder = CreateFunctionUrlConfigRequest.builder();
            builder.functionName(getEndpoint().getFunction());

            String authType = exchange.getIn().getHeader(Lambda2Constants.FUNCTION_URL_AUTH_TYPE, String.class);
            if (ObjectHelper.isEmpty(authType)) {
                throw new IllegalArgumentException("Auth type must be specified (AWS_IAM or NONE)");
            }
            builder.authType(toFunctionUrlAuthType(authType));

            String qualifier = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_QUALIFIER, String.class);
            if (ObjectHelper.isNotEmpty(qualifier)) {
                builder.qualifier(qualifier);
            }

            Cors cors = buildCorsConfig(exchange);
            if (ObjectHelper.isNotEmpty(cors)) {
                builder.cors(cors);
            }

            request = builder.build();
        }
        try {
            result = lambdaClient.createFunctionUrlConfig(request);
        } catch (AwsServiceException ase) {
            LOG.trace("createFunctionUrlConfig command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
        message.setHeader(Lambda2Constants.FUNCTION_URL, result.functionUrl());
        message.setHeader(Lambda2Constants.FUNCTION_ARN, result.functionArn());
    }

    private static FunctionUrlAuthType toFunctionUrlAuthType(String authType) {
        FunctionUrlAuthType answer = FunctionUrlAuthType.fromValue(authType);
        if (answer == null || answer == FunctionUrlAuthType.UNKNOWN_TO_SDK_VERSION) {
            throw new IllegalArgumentException(
                    "Unknown function URL auth type: " + authType + ". Supported values: "
                                               + FunctionUrlAuthType.knownValues());
        }
        return answer;
    }

    private void getFunctionUrlConfig(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        GetFunctionUrlConfigRequest request = null;
        GetFunctionUrlConfigResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(GetFunctionUrlConfigRequest.class);
        } else {
            GetFunctionUrlConfigRequest.Builder builder = GetFunctionUrlConfigRequest.builder();
            builder.functionName(getEndpoint().getFunction());

            String qualifier = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_QUALIFIER, String.class);
            if (ObjectHelper.isNotEmpty(qualifier)) {
                builder.qualifier(qualifier);
            }

            request = builder.build();
        }
        try {
            result = lambdaClient.getFunctionUrlConfig(request);
        } catch (AwsServiceException ase) {
            LOG.trace("getFunctionUrlConfig command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
        message.setHeader(Lambda2Constants.FUNCTION_URL, result.functionUrl());
        message.setHeader(Lambda2Constants.FUNCTION_ARN, result.functionArn());
    }

    private void updateFunctionUrlConfig(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        UpdateFunctionUrlConfigRequest request = null;
        UpdateFunctionUrlConfigResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(UpdateFunctionUrlConfigRequest.class);
        } else {
            UpdateFunctionUrlConfigRequest.Builder builder = UpdateFunctionUrlConfigRequest.builder();
            builder.functionName(getEndpoint().getFunction());

            String authType = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_AUTH_TYPE, String.class);
            if (ObjectHelper.isNotEmpty(authType)) {
                builder.authType(toFunctionUrlAuthType(authType));
            }

            String qualifier = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_QUALIFIER, String.class);
            if (ObjectHelper.isNotEmpty(qualifier)) {
                builder.qualifier(qualifier);
            }

            Cors cors = buildCorsConfig(exchange);
            if (ObjectHelper.isNotEmpty(cors)) {
                builder.cors(cors);
            }

            request = builder.build();
        }
        try {
            result = lambdaClient.updateFunctionUrlConfig(request);
        } catch (AwsServiceException ase) {
            LOG.trace("updateFunctionUrlConfig command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
        message.setHeader(Lambda2Constants.FUNCTION_URL, result.functionUrl());
        message.setHeader(Lambda2Constants.FUNCTION_ARN, result.functionArn());
    }

    private void deleteFunctionUrlConfig(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        DeleteFunctionUrlConfigRequest request = null;
        DeleteFunctionUrlConfigResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(DeleteFunctionUrlConfigRequest.class);
        } else {
            DeleteFunctionUrlConfigRequest.Builder builder = DeleteFunctionUrlConfigRequest.builder();
            builder.functionName(getEndpoint().getFunction());

            String qualifier = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_QUALIFIER, String.class);
            if (ObjectHelper.isNotEmpty(qualifier)) {
                builder.qualifier(qualifier);
            }

            request = builder.build();
        }
        try {
            result = lambdaClient.deleteFunctionUrlConfig(request);
        } catch (AwsServiceException ase) {
            LOG.trace("deleteFunctionUrlConfig command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void listFunctionUrlConfigs(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        ListFunctionUrlConfigsRequest request = null;
        ListFunctionUrlConfigsResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(ListFunctionUrlConfigsRequest.class);
        } else {
            ListFunctionUrlConfigsRequest.Builder builder = ListFunctionUrlConfigsRequest.builder();
            builder.functionName(getEndpoint().getFunction());

            String marker = getOptionalHeader(exchange, Lambda2Constants.MARKER, String.class);
            if (ObjectHelper.isNotEmpty(marker)) {
                builder.marker(marker);
            }
            Integer maxItems = getOptionalHeader(exchange, Lambda2Constants.MAX_ITEMS, Integer.class);
            if (ObjectHelper.isNotEmpty(maxItems)) {
                builder.maxItems(maxItems);
            }

            request = builder.build();
        }
        try {
            result = lambdaClient.listFunctionUrlConfigs(request);
        } catch (AwsServiceException ase) {
            LOG.trace("listFunctionUrlConfigs command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
        message.setHeader(Lambda2Constants.MARKER, result.nextMarker());
        message.setHeader(Lambda2Constants.IS_TRUNCATED, ObjectHelper.isNotEmpty(result.nextMarker()));
    }

    @SuppressWarnings("unchecked")
    private Cors buildCorsConfig(Exchange exchange) {
        Boolean allowCredentials
                = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_CORS_ALLOW_CREDENTIALS, Boolean.class);
        List<String> allowOrigins = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_CORS_ALLOW_ORIGINS, List.class);
        List<String> allowMethods = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_CORS_ALLOW_METHODS, List.class);
        List<String> allowHeaders = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_CORS_ALLOW_HEADERS, List.class);
        List<String> exposeHeaders = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_CORS_EXPOSE_HEADERS, List.class);
        Integer maxAge = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_CORS_MAX_AGE, Integer.class);

        if (ObjectHelper.isNotEmpty(allowCredentials) || ObjectHelper.isNotEmpty(allowOrigins)
                || ObjectHelper.isNotEmpty(allowMethods)
                || ObjectHelper.isNotEmpty(allowHeaders) || ObjectHelper.isNotEmpty(exposeHeaders)
                || ObjectHelper.isNotEmpty(maxAge)) {
            Cors.Builder corsBuilder = Cors.builder();
            if (ObjectHelper.isNotEmpty(allowCredentials)) {
                corsBuilder.allowCredentials(allowCredentials);
            }
            if (ObjectHelper.isNotEmpty(allowOrigins)) {
                corsBuilder.allowOrigins(allowOrigins);
            }
            if (ObjectHelper.isNotEmpty(allowMethods)) {
                corsBuilder.allowMethods(allowMethods);
            }
            if (ObjectHelper.isNotEmpty(allowHeaders)) {
                corsBuilder.allowHeaders(allowHeaders);
            }
            if (ObjectHelper.isNotEmpty(exposeHeaders)) {
                corsBuilder.exposeHeaders(exposeHeaders);
            }
            if (ObjectHelper.isNotEmpty(maxAge)) {
                corsBuilder.maxAge(maxAge);
            }
            return corsBuilder.build();
        }
        return null;
    }

    private void getFunctionConfiguration(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        GetFunctionConfigurationRequest request = null;
        GetFunctionConfigurationResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(GetFunctionConfigurationRequest.class);
        } else {
            GetFunctionConfigurationRequest.Builder builder = GetFunctionConfigurationRequest.builder();
            builder.functionName(getEndpoint().getFunction());

            String qualifier = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_QUALIFIER, String.class);
            if (ObjectHelper.isNotEmpty(qualifier)) {
                builder.qualifier(qualifier);
            }

            request = builder.build();
        }
        try {
            result = lambdaClient.getFunctionConfiguration(request);
        } catch (AwsServiceException ase) {
            LOG.trace("getFunctionConfiguration command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
        message.setHeader(Lambda2Constants.FUNCTION_ARN, result.functionArn());
    }

    private void updateFunctionConfiguration(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        UpdateFunctionConfigurationRequest request = null;
        UpdateFunctionConfigurationResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(UpdateFunctionConfigurationRequest.class);
        } else {
            UpdateFunctionConfigurationRequest.Builder builder = UpdateFunctionConfigurationRequest.builder();
            builder.functionName(getEndpoint().getFunction());

            Integer memorySize = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_MEMORY_SIZE, Integer.class);
            if (ObjectHelper.isNotEmpty(memorySize)) {
                builder.memorySize(memorySize);
            }

            Integer timeout = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_TIMEOUT, Integer.class);
            if (ObjectHelper.isNotEmpty(timeout)) {
                builder.timeout(timeout);
            }

            String runtime = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_RUNTIME, String.class);
            if (ObjectHelper.isNotEmpty(runtime)) {
                builder.runtime(runtime);
            }

            String handler = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_HANDLER, String.class);
            if (ObjectHelper.isNotEmpty(handler)) {
                builder.handler(handler);
            }

            String description = getOptionalHeader(exchange, Lambda2Constants.DESCRIPTION, String.class);
            if (ObjectHelper.isNotEmpty(description)) {
                builder.description(description);
            }

            String role = getOptionalHeader(exchange, Lambda2Constants.ROLE, String.class);
            if (ObjectHelper.isNotEmpty(role)) {
                builder.role(role);
            }

            Map<String, String> environmentVariables
                    = CastUtils.cast(exchange.getIn().getHeader(Lambda2Constants.ENVIRONMENT_VARIABLES, Map.class));
            if (ObjectHelper.isNotEmpty(environmentVariables)) {
                builder.environment(Environment.builder().variables(environmentVariables).build());
            }

            request = builder.build();
        }
        try {
            result = lambdaClient.updateFunctionConfiguration(request);
        } catch (AwsServiceException ase) {
            LOG.trace("updateFunctionConfiguration command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
        message.setHeader(Lambda2Constants.FUNCTION_ARN, result.functionArn());
    }

    private void putFunctionConcurrency(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        PutFunctionConcurrencyRequest request = null;
        PutFunctionConcurrencyResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(PutFunctionConcurrencyRequest.class);
        } else {
            PutFunctionConcurrencyRequest.Builder builder = PutFunctionConcurrencyRequest.builder();
            builder.functionName(getEndpoint().getFunction());

            Integer reservedConcurrentExecutions
                    = exchange.getIn().getHeader(Lambda2Constants.RESERVED_CONCURRENT_EXECUTIONS, Integer.class);
            if (ObjectHelper.isEmpty(reservedConcurrentExecutions)) {
                throw new IllegalArgumentException("Reserved concurrent executions must be specified");
            }
            builder.reservedConcurrentExecutions(reservedConcurrentExecutions);

            request = builder.build();
        }
        try {
            result = lambdaClient.putFunctionConcurrency(request);
        } catch (AwsServiceException ase) {
            LOG.trace("putFunctionConcurrency command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void deleteFunctionConcurrency(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        DeleteFunctionConcurrencyRequest request = null;
        DeleteFunctionConcurrencyResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(DeleteFunctionConcurrencyRequest.class);
        } else {
            DeleteFunctionConcurrencyRequest.Builder builder = DeleteFunctionConcurrencyRequest.builder();
            builder.functionName(getEndpoint().getFunction());
            request = builder.build();
        }
        try {
            result = lambdaClient.deleteFunctionConcurrency(request);
        } catch (AwsServiceException ase) {
            LOG.trace("deleteFunctionConcurrency command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void getFunctionConcurrency(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        GetFunctionConcurrencyRequest request = null;
        GetFunctionConcurrencyResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(GetFunctionConcurrencyRequest.class);
        } else {
            GetFunctionConcurrencyRequest.Builder builder = GetFunctionConcurrencyRequest.builder();
            builder.functionName(getEndpoint().getFunction());
            request = builder.build();
        }
        try {
            result = lambdaClient.getFunctionConcurrency(request);
        } catch (AwsServiceException ase) {
            LOG.trace("getFunctionConcurrency command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void addPermission(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        AddPermissionRequest request = null;
        AddPermissionResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(AddPermissionRequest.class);
        } else {
            AddPermissionRequest.Builder builder = AddPermissionRequest.builder();
            builder.functionName(getEndpoint().getFunction());

            String statementId = exchange.getIn().getHeader(Lambda2Constants.STATEMENT_ID, String.class);
            if (ObjectHelper.isEmpty(statementId)) {
                throw new IllegalArgumentException("Statement ID must be specified");
            }
            builder.statementId(statementId);

            String action = exchange.getIn().getHeader(Lambda2Constants.ACTION, String.class);
            if (ObjectHelper.isEmpty(action)) {
                throw new IllegalArgumentException("Action must be specified");
            }
            builder.action(action);

            String principal = exchange.getIn().getHeader(Lambda2Constants.PRINCIPAL, String.class);
            if (ObjectHelper.isEmpty(principal)) {
                throw new IllegalArgumentException("Principal must be specified");
            }
            builder.principal(principal);

            String sourceAccount = getOptionalHeader(exchange, Lambda2Constants.SOURCE_ACCOUNT, String.class);
            if (ObjectHelper.isNotEmpty(sourceAccount)) {
                builder.sourceAccount(sourceAccount);
            }

            String sourceArn = getOptionalHeader(exchange, Lambda2Constants.SOURCE_ARN, String.class);
            if (ObjectHelper.isNotEmpty(sourceArn)) {
                builder.sourceArn(sourceArn);
            }

            String qualifier = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_QUALIFIER, String.class);
            if (ObjectHelper.isNotEmpty(qualifier)) {
                builder.qualifier(qualifier);
            }

            request = builder.build();
        }
        try {
            result = lambdaClient.addPermission(request);
        } catch (AwsServiceException ase) {
            LOG.trace("addPermission command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void removePermission(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        RemovePermissionRequest request = null;
        RemovePermissionResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(RemovePermissionRequest.class);
        } else {
            RemovePermissionRequest.Builder builder = RemovePermissionRequest.builder();
            builder.functionName(getEndpoint().getFunction());

            String statementId = exchange.getIn().getHeader(Lambda2Constants.STATEMENT_ID, String.class);
            if (ObjectHelper.isEmpty(statementId)) {
                throw new IllegalArgumentException("Statement ID must be specified");
            }
            builder.statementId(statementId);

            String qualifier = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_QUALIFIER, String.class);
            if (ObjectHelper.isNotEmpty(qualifier)) {
                builder.qualifier(qualifier);
            }

            request = builder.build();
        }
        try {
            result = lambdaClient.removePermission(request);
        } catch (AwsServiceException ase) {
            LOG.trace("removePermission command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private void getPolicy(LambdaClient lambdaClient, Exchange exchange) throws InvalidPayloadException {
        GetPolicyRequest request = null;
        GetPolicyResponse result;
        if (getConfiguration().isPojoRequest()) {
            request = exchange.getIn().getMandatoryBody(GetPolicyRequest.class);
        } else {
            GetPolicyRequest.Builder builder = GetPolicyRequest.builder();
            builder.functionName(getEndpoint().getFunction());

            String qualifier = getOptionalHeader(exchange, Lambda2Constants.FUNCTION_URL_QUALIFIER, String.class);
            if (ObjectHelper.isNotEmpty(qualifier)) {
                builder.qualifier(qualifier);
            }

            request = builder.build();
        }
        try {
            result = lambdaClient.getPolicy(request);
        } catch (AwsServiceException ase) {
            LOG.trace("getPolicy command returned the error code {}", AwsExceptionUtil.errorCode(ase));
            throw ase;
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
    }

    private Lambda2Operations determineOperation(Exchange exchange) {
        Lambda2Operations operation = exchange.getIn().getHeader(Lambda2Constants.OPERATION, Lambda2Operations.class);
        if (ObjectHelper.isEmpty(operation)) {
            operation = ObjectHelper.isEmpty(getConfiguration().getOperation())
                    ? Lambda2Operations.invokeFunction : getConfiguration().getOperation();
        }
        return operation;
    }

    protected Lambda2Configuration getConfiguration() {
        return getEndpoint().getConfiguration();
    }

    @Override
    public Lambda2Endpoint getEndpoint() {
        return (Lambda2Endpoint) super.getEndpoint();
    }

    public static Message getMessageForResponse(final Exchange exchange) {
        return exchange.getMessage();
    }

    /**
     * Gets an optional header value.
     */
    private <T> T getOptionalHeader(Exchange exchange, String headerName, Class<T> headerType) {
        return exchange.getIn().getHeader(headerName, headerType);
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
            producerHealthCheck = new Lambda2ProducerHealthCheck(getEndpoint(), id);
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
