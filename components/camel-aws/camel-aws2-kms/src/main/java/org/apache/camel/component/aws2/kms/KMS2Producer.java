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
package org.apache.camel.component.aws2.kms;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.Message;
import org.apache.camel.component.aws.common.AwsExceptionUtil;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckHelper;
import org.apache.camel.health.WritableHealthCheckRepository;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.kms.KmsClient;
import software.amazon.awssdk.services.kms.model.CreateKeyRequest;
import software.amazon.awssdk.services.kms.model.CreateKeyResponse;
import software.amazon.awssdk.services.kms.model.DecryptRequest;
import software.amazon.awssdk.services.kms.model.DecryptResponse;
import software.amazon.awssdk.services.kms.model.DescribeKeyRequest;
import software.amazon.awssdk.services.kms.model.DescribeKeyResponse;
import software.amazon.awssdk.services.kms.model.DisableKeyRequest;
import software.amazon.awssdk.services.kms.model.EnableKeyRequest;
import software.amazon.awssdk.services.kms.model.EncryptRequest;
import software.amazon.awssdk.services.kms.model.EncryptResponse;
import software.amazon.awssdk.services.kms.model.GenerateDataKeyRequest;
import software.amazon.awssdk.services.kms.model.GenerateDataKeyResponse;
import software.amazon.awssdk.services.kms.model.ListKeysRequest;
import software.amazon.awssdk.services.kms.model.ListKeysResponse;
import software.amazon.awssdk.services.kms.model.ScheduleKeyDeletionRequest;
import software.amazon.awssdk.services.kms.model.ScheduleKeyDeletionResponse;

/**
 * A Producer which sends messages to the Amazon KMS Service <a href="http://aws.amazon.com/kms/">AWS KMS</a>
 */
public class KMS2Producer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(KMS2Producer.class);
    public static final String MISSING_KEY_ID = "Key Id must be specified";

    private transient String kmsProducerToString;
    private WritableHealthCheckRepository healthCheckRepository;
    private HealthCheck producerHealthCheck;

    public KMS2Producer(Endpoint endpoint) {
        super(endpoint);
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        switch (determineOperation(exchange)) {
            case listKeys:
                listKeys(getEndpoint().getKmsClient(), exchange);
                break;
            case createKey:
                createKey(getEndpoint().getKmsClient(), exchange);
                break;
            case disableKey:
                disableKey(getEndpoint().getKmsClient(), exchange);
                break;
            case enableKey:
                enableKey(getEndpoint().getKmsClient(), exchange);
                break;
            case scheduleKeyDeletion:
                scheduleKeyDeletion(getEndpoint().getKmsClient(), exchange);
                break;
            case describeKey:
                describeKey(getEndpoint().getKmsClient(), exchange);
                break;
            case encrypt:
                encrypt(getEndpoint().getKmsClient(), exchange);
                break;
            case decrypt:
                decrypt(getEndpoint().getKmsClient(), exchange);
                break;
            case generateDataKey:
                generateDataKey(getEndpoint().getKmsClient(), exchange);
                break;
            default:
                throw new IllegalArgumentException("Unsupported operation");
        }
    }

    private KMS2Operations determineOperation(Exchange exchange) {
        KMS2Operations operation = exchange.getIn().getHeader(KMS2Constants.OPERATION, KMS2Operations.class);
        if (operation == null) {
            operation = getConfiguration().getOperation();
        }

        if (operation == null) {
            throw new IllegalArgumentException("Operation must be specified");
        }
        return operation;
    }

    protected KMS2Configuration getConfiguration() {
        return getEndpoint().getConfiguration();
    }

    @Override
    public String toString() {
        if (kmsProducerToString == null) {
            kmsProducerToString = "KMSProducer[" + URISupport.sanitizeUri(getEndpoint().getEndpointUri()) + "]";
        }
        return kmsProducerToString;
    }

    @Override
    public KMS2Endpoint getEndpoint() {
        return (KMS2Endpoint) super.getEndpoint();
    }

    private void listKeys(KmsClient kmsClient, Exchange exchange) throws InvalidPayloadException {
        executeOperation(
                exchange,
                ListKeysRequest.class,
                kmsClient::listKeys,
                () -> {
                    ListKeysRequest.Builder builder = ListKeysRequest.builder();
                    Integer limit = getOptionalHeader(exchange, KMS2Constants.LIMIT, Integer.class);
                    if (ObjectHelper.isNotEmpty(limit)) {
                        builder.limit(limit);
                    }
                    String marker = getOptionalHeader(exchange, KMS2Constants.MARKER, String.class);
                    if (ObjectHelper.isNotEmpty(marker)) {
                        builder.marker(marker);
                    }
                    return kmsClient.listKeys(builder.build());
                },
                "List Keys",
                (ListKeysResponse response, Message message) -> {
                    message.setHeader(KMS2Constants.MARKER, response.nextMarker());
                    message.setHeader(KMS2Constants.IS_TRUNCATED, response.truncated());
                });
    }

    private void createKey(KmsClient kmsClient, Exchange exchange) throws InvalidPayloadException {
        executeOperation(
                exchange,
                CreateKeyRequest.class,
                kmsClient::createKey,
                () -> {
                    CreateKeyRequest.Builder builder = CreateKeyRequest.builder();
                    String description = getOptionalHeader(exchange, KMS2Constants.DESCRIPTION, String.class);
                    if (ObjectHelper.isNotEmpty(description)) {
                        builder.description(description);
                    }
                    return kmsClient.createKey(builder.build());
                },
                "Create Key",
                (CreateKeyResponse response, Message message) -> {
                    if (response.keyMetadata() != null) {
                        message.setHeader(KMS2Constants.KEY_ID, response.keyMetadata().keyId());
                        message.setHeader(KMS2Constants.KEY_ARN, response.keyMetadata().arn());
                        message.setHeader(KMS2Constants.KEY_STATE, response.keyMetadata().keyStateAsString());
                    }
                });
    }

    private void disableKey(KmsClient kmsClient, Exchange exchange) throws InvalidPayloadException {
        executeOperation(
                exchange,
                DisableKeyRequest.class,
                kmsClient::disableKey,
                () -> {
                    String keyId = getRequiredHeader(exchange, KMS2Constants.KEY_ID, String.class, MISSING_KEY_ID);
                    return kmsClient.disableKey(DisableKeyRequest.builder().keyId(keyId).build());
                },
                "Disable Key");
    }

    private void scheduleKeyDeletion(KmsClient kmsClient, Exchange exchange) throws InvalidPayloadException {
        executeOperation(
                exchange,
                ScheduleKeyDeletionRequest.class,
                kmsClient::scheduleKeyDeletion,
                () -> {
                    ScheduleKeyDeletionRequest.Builder builder = ScheduleKeyDeletionRequest.builder();
                    String keyId = getRequiredHeader(exchange, KMS2Constants.KEY_ID, String.class, MISSING_KEY_ID);
                    builder.keyId(keyId);
                    Integer pendingWindows = getOptionalHeader(exchange, KMS2Constants.PENDING_WINDOW_IN_DAYS, Integer.class);
                    if (ObjectHelper.isNotEmpty(pendingWindows)) {
                        builder.pendingWindowInDays(pendingWindows);
                    }
                    return kmsClient.scheduleKeyDeletion(builder.build());
                },
                "Schedule Key Deletion",
                (ScheduleKeyDeletionResponse response, Message message) -> {
                    message.setHeader(KMS2Constants.KEY_ID, response.keyId());
                    message.setHeader(KMS2Constants.DELETION_DATE, response.deletionDate());
                });
    }

    private void describeKey(KmsClient kmsClient, Exchange exchange) throws InvalidPayloadException {
        executeOperation(
                exchange,
                DescribeKeyRequest.class,
                kmsClient::describeKey,
                () -> {
                    String keyId = getRequiredHeader(exchange, KMS2Constants.KEY_ID, String.class, MISSING_KEY_ID);
                    return kmsClient.describeKey(DescribeKeyRequest.builder().keyId(keyId).build());
                },
                "Describe Key",
                (DescribeKeyResponse response, Message message) -> {
                    if (response.keyMetadata() != null) {
                        message.setHeader(KMS2Constants.KEY_ID, response.keyMetadata().keyId());
                        message.setHeader(KMS2Constants.KEY_ARN, response.keyMetadata().arn());
                        message.setHeader(KMS2Constants.KEY_STATE, response.keyMetadata().keyStateAsString());
                    }
                });
    }

    private void enableKey(KmsClient kmsClient, Exchange exchange) throws InvalidPayloadException {
        executeOperation(
                exchange,
                EnableKeyRequest.class,
                kmsClient::enableKey,
                () -> {
                    String keyId = getRequiredHeader(exchange, KMS2Constants.KEY_ID, String.class, MISSING_KEY_ID);
                    return kmsClient.enableKey(EnableKeyRequest.builder().keyId(keyId).build());
                },
                "Enable Key");
    }

    private void encrypt(KmsClient kmsClient, Exchange exchange) throws InvalidPayloadException {
        executeOperation(
                exchange,
                EncryptRequest.class,
                kmsClient::encrypt,
                () -> {
                    EncryptRequest.Builder builder = EncryptRequest.builder();
                    builder.keyId(getRequiredHeader(exchange, KMS2Constants.KEY_ID, String.class, MISSING_KEY_ID));
                    byte[] plaintext = exchange.getIn().getBody(byte[].class);
                    if (plaintext == null || plaintext.length == 0) {
                        throw new IllegalArgumentException(
                                "The message body must hold the plaintext bytes to encrypt");
                    }
                    builder.plaintext(SdkBytes.fromByteArray(plaintext));
                    Map<String, String> encryptionContext = encryptionContext(exchange);
                    if (ObjectHelper.isNotEmpty(encryptionContext)) {
                        builder.encryptionContext(encryptionContext);
                    }
                    String algorithm = getOptionalHeader(exchange, KMS2Constants.ENCRYPTION_ALGORITHM, String.class);
                    if (ObjectHelper.isNotEmpty(algorithm)) {
                        builder.encryptionAlgorithm(algorithm);
                    }
                    List<String> grantTokens = grantTokens(exchange);
                    if (ObjectHelper.isNotEmpty(grantTokens)) {
                        builder.grantTokens(grantTokens);
                    }
                    return kmsClient.encrypt(builder.build());
                },
                "Encrypt",
                (EncryptResponse response, Message message) -> {
                    message.setHeader(KMS2Constants.KEY_ID, response.keyId());
                    message.setHeader(KMS2Constants.ENCRYPTION_ALGORITHM, response.encryptionAlgorithmAsString());
                });
    }

    private void decrypt(KmsClient kmsClient, Exchange exchange) throws InvalidPayloadException {
        executeOperation(
                exchange,
                DecryptRequest.class,
                kmsClient::decrypt,
                () -> {
                    DecryptRequest.Builder builder = DecryptRequest.builder();
                    byte[] ciphertext = exchange.getIn().getBody(byte[].class);
                    if (ciphertext == null || ciphertext.length == 0) {
                        throw new IllegalArgumentException(
                                "The message body must hold the ciphertext bytes to decrypt");
                    }
                    builder.ciphertextBlob(SdkBytes.fromByteArray(ciphertext));
                    String keyId = getOptionalHeader(exchange, KMS2Constants.KEY_ID, String.class);
                    if (ObjectHelper.isNotEmpty(keyId)) {
                        builder.keyId(keyId);
                    }
                    Map<String, String> encryptionContext = encryptionContext(exchange);
                    if (ObjectHelper.isNotEmpty(encryptionContext)) {
                        builder.encryptionContext(encryptionContext);
                    }
                    String algorithm = getOptionalHeader(exchange, KMS2Constants.ENCRYPTION_ALGORITHM, String.class);
                    if (ObjectHelper.isNotEmpty(algorithm)) {
                        builder.encryptionAlgorithm(algorithm);
                    }
                    List<String> grantTokens = grantTokens(exchange);
                    if (ObjectHelper.isNotEmpty(grantTokens)) {
                        builder.grantTokens(grantTokens);
                    }
                    return kmsClient.decrypt(builder.build());
                },
                "Decrypt",
                (DecryptResponse response, Message message) -> {
                    message.setHeader(KMS2Constants.KEY_ID, response.keyId());
                    message.setHeader(KMS2Constants.ENCRYPTION_ALGORITHM, response.encryptionAlgorithmAsString());
                });
    }

    private void generateDataKey(KmsClient kmsClient, Exchange exchange) throws InvalidPayloadException {
        executeOperation(
                exchange,
                GenerateDataKeyRequest.class,
                kmsClient::generateDataKey,
                () -> {
                    GenerateDataKeyRequest.Builder builder = GenerateDataKeyRequest.builder();
                    builder.keyId(getRequiredHeader(exchange, KMS2Constants.KEY_ID, String.class, MISSING_KEY_ID));
                    Map<String, String> encryptionContext = encryptionContext(exchange);
                    if (ObjectHelper.isNotEmpty(encryptionContext)) {
                        builder.encryptionContext(encryptionContext);
                    }
                    String keySpec = getOptionalHeader(exchange, KMS2Constants.DATA_KEY_SPEC, String.class);
                    Integer numberOfBytes = getOptionalHeader(exchange, KMS2Constants.NUMBER_OF_BYTES, Integer.class);
                    if (ObjectHelper.isNotEmpty(keySpec)) {
                        builder.keySpec(keySpec);
                    }
                    if (ObjectHelper.isNotEmpty(numberOfBytes)) {
                        builder.numberOfBytes(numberOfBytes);
                    }
                    if (ObjectHelper.isEmpty(keySpec) && ObjectHelper.isEmpty(numberOfBytes)) {
                        // KMS requires either KeySpec or NumberOfBytes, so default to a 256-bit data key
                        builder.keySpec("AES_256");
                    }
                    List<String> grantTokens = grantTokens(exchange);
                    if (ObjectHelper.isNotEmpty(grantTokens)) {
                        builder.grantTokens(grantTokens);
                    }
                    return kmsClient.generateDataKey(builder.build());
                },
                "Generate Data Key",
                (GenerateDataKeyResponse response, Message message) -> {
                    message.setHeader(KMS2Constants.KEY_ID, response.keyId());
                });
    }

    private Map<String, String> encryptionContext(Exchange exchange) {
        Map<?, ?> context = getOptionalHeader(exchange, KMS2Constants.ENCRYPTION_CONTEXT, Map.class);
        if (context == null) {
            return null;
        }
        Map<String, String> answer = new LinkedHashMap<>();
        context.forEach((key, value) -> answer.put(String.valueOf(key), value == null ? null : String.valueOf(value)));
        return answer;
    }

    private List<String> grantTokens(Exchange exchange) {
        List<?> tokens = getOptionalHeader(exchange, KMS2Constants.GRANT_TOKENS, List.class);
        if (tokens == null) {
            return null;
        }
        List<String> answer = new ArrayList<>(tokens.size());
        tokens.forEach(token -> answer.add(token == null ? null : String.valueOf(token)));
        return answer;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        // health-check is optional so discover and resolve
        healthCheckRepository = HealthCheckHelper.getHealthCheckRepository(
                getEndpoint().getCamelContext(),
                "producers",
                WritableHealthCheckRepository.class);

        if (healthCheckRepository != null) {
            String id = getEndpoint().getId();
            producerHealthCheck = new KMS2ProducerHealthCheck(getEndpoint(), id);
            producerHealthCheck.setEnabled(getEndpoint().getComponent().isHealthCheckProducerEnabled());
            healthCheckRepository.addHealthCheck(producerHealthCheck);
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        if (healthCheckRepository != null && producerHealthCheck != null) {
            healthCheckRepository.removeHealthCheck(producerHealthCheck);
            producerHealthCheck = null;
        }
    }

    public static Message getMessageForResponse(final Exchange exchange) {
        return exchange.getMessage();
    }

    /**
     * Executes a KMS operation with POJO request support.
     */
    private <REQ, RES> void executeOperation(
            Exchange exchange,
            Class<REQ> requestClass,
            Function<REQ, RES> pojoExecutor,
            Supplier<RES> headerExecutor,
            String operationName)
            throws InvalidPayloadException {
        executeOperation(exchange, requestClass, pojoExecutor, headerExecutor, operationName, null);
    }

    /**
     * Executes a KMS operation with POJO request support and optional response post-processing.
     */
    private <REQ, RES> void executeOperation(
            Exchange exchange,
            Class<REQ> requestClass,
            Function<REQ, RES> pojoExecutor,
            Supplier<RES> headerExecutor,
            String operationName,
            BiConsumer<RES, Message> responseProcessor)
            throws InvalidPayloadException {

        RES result;
        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (requestClass.isInstance(payload)) {
                try {
                    result = pojoExecutor.apply(requestClass.cast(payload));
                } catch (AwsServiceException ase) {
                    LOG.trace("{} command returned the error code {}", operationName, AwsExceptionUtil.errorCode(ase));
                    throw ase;
                }
            } else if (ObjectHelper.isEmpty(payload)) {
                throw new IllegalArgumentException(
                        String.format("The message body is empty: with pojoRequest=true the body must be a %s",
                                requestClass.getName()));
            } else {
                throw new IllegalArgumentException(
                        String.format("Expected body of type %s but was %s",
                                requestClass.getName(), payload.getClass().getName()));
            }
        } else {
            try {
                result = headerExecutor.get();
            } catch (AwsServiceException ase) {
                LOG.trace("{} command returned the error code {}", operationName, AwsExceptionUtil.errorCode(ase));
                throw ase;
            }
        }
        Message message = getMessageForResponse(exchange);
        message.setBody(result);
        if (responseProcessor != null) {
            responseProcessor.accept(result, message);
        }
    }

    /**
     * Gets a required header value or throws an IllegalArgumentException.
     */
    private <T> T getRequiredHeader(Exchange exchange, String headerName, Class<T> headerType, String errorMessage) {
        T value = exchange.getIn().getHeader(headerName, headerType);
        if (ObjectHelper.isEmpty(value)) {
            throw new IllegalArgumentException(errorMessage);
        }
        return value;
    }

    /**
     * Gets an optional header value.
     */
    private <T> T getOptionalHeader(Exchange exchange, String headerName, Class<T> headerType) {
        return exchange.getIn().getHeader(headerName, headerType);
    }
}
