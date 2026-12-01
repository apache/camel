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
package org.apache.camel.component.aws2.translate;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;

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
import software.amazon.awssdk.services.translate.TranslateClient;
import software.amazon.awssdk.services.translate.model.TranslateTextRequest;
import software.amazon.awssdk.services.translate.model.TranslateTextRequest.Builder;
import software.amazon.awssdk.services.translate.model.TranslateTextResponse;

/**
 * A Producer which sends messages to the Amazon Translate Service SDK v2 <a href="http://aws.amazon.com/translate/">AWS
 * Translate</a>
 */
public class Translate2Producer extends DefaultProducer {

    private static final Logger LOG = LoggerFactory.getLogger(Translate2Producer.class);
    private transient String translateProducerToString;
    private HealthCheck producerHealthCheck;
    private WritableHealthCheckRepository healthCheckRepository;

    public Translate2Producer(Endpoint endpoint) {
        super(endpoint);
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        switch (determineOperation(exchange)) {
            case translateText:
                translateText(getEndpoint().getTranslateClient(), exchange);
                break;
            default:
                throw new IllegalArgumentException("Unsupported operation");
        }
    }

    private Translate2Operations determineOperation(Exchange exchange) {
        Translate2Operations operation = exchange.getIn().getHeader(Translate2Constants.OPERATION, Translate2Operations.class);
        if (ObjectHelper.isEmpty(operation)) {
            operation = getConfiguration().getOperation();
        }
        return operation;
    }

    protected Translate2Configuration getConfiguration() {
        return getEndpoint().getConfiguration();
    }

    @Override
    public String toString() {
        if (ObjectHelper.isEmpty(translateProducerToString)) {
            translateProducerToString = "TranslateProducer[" + URISupport.sanitizeUri(getEndpoint().getEndpointUri()) + "]";
        }
        return translateProducerToString;
    }

    @Override
    public Translate2Endpoint getEndpoint() {
        return (Translate2Endpoint) super.getEndpoint();
    }

    private void translateText(TranslateClient translateClient, Exchange exchange) throws InvalidPayloadException {
        if (getConfiguration().isPojoRequest()) {
            Object payload = exchange.getIn().getMandatoryBody();
            if (payload instanceof TranslateTextRequest translateTextRequest) {
                TranslateTextResponse result;
                try {
                    result = translateClient.translateText(translateTextRequest);
                } catch (AwsServiceException ase) {
                    LOG.trace("Translate Text command returned the error code {}", AwsExceptionUtil.errorCode(ase));
                    throw ase;
                }
                Message message = getMessageForResponse(exchange);
                message.setBody(result.translatedText());
            } else {
                throw new IllegalArgumentException(
                        "translateText operation requires TranslateTextRequest in POJO mode");
            }
        } else {
            Builder request = TranslateTextRequest.builder();
            // Each language - endpoint option first, then header
            String source;
            if (getConfiguration().isAutodetectSourceLanguage()) {
                source = "auto";
            } else {
                source = getConfiguration().getSourceLanguage();
                if (ObjectHelper.isEmpty(source)) {
                    source = exchange.getIn().getHeader(Translate2Constants.SOURCE_LANGUAGE, String.class);
                }
                if (ObjectHelper.isEmpty(source)) {
                    throw new IllegalArgumentException(
                            "The source language is missing: set the sourceLanguage option or the "
                                                       + Translate2Constants.SOURCE_LANGUAGE
                                                       + " header, or enable the autodetectSourceLanguage option");
                }
            }
            String target = getConfiguration().getTargetLanguage();
            if (ObjectHelper.isEmpty(target)) {
                target = exchange.getIn().getHeader(Translate2Constants.TARGET_LANGUAGE, String.class);
            }
            if (ObjectHelper.isEmpty(target)) {
                throw new IllegalArgumentException(
                        "The target language is missing: set the targetLanguage option or the "
                                                   + Translate2Constants.TARGET_LANGUAGE + " header");
            }
            request.sourceLanguageCode(source);
            request.targetLanguageCode(target);
            Object terminologyNames = exchange.getIn().getHeader(Translate2Constants.TERMINOLOGY_NAMES);
            if (terminologyNames != null) {
                // a String is one name or names separated by commas; a String[] or a Collection goes through the
                // type converter
                Collection<String> terminologies = terminologyNames instanceof String text
                        ? splitTerminologyNames(text)
                        : exchange.getIn().getHeader(Translate2Constants.TERMINOLOGY_NAMES, Collection.class);
                if (terminologies == null) {
                    throw new IllegalArgumentException(
                            "The " + Translate2Constants.TERMINOLOGY_NAMES + " header must be a String, a String[] or a"
                                                       + " Collection of names, but was a "
                                                       + terminologyNames.getClass().getName());
                }
                if (!terminologies.isEmpty()) {
                    request.terminologyNames(terminologies);
                }
            }
            request.text(exchange.getMessage().getBody(String.class));
            TranslateTextResponse result;
            try {
                result = translateClient.translateText(request.build());
            } catch (AwsServiceException ase) {
                LOG.trace("Translate Text command returned the error code {}", AwsExceptionUtil.errorCode(ase));
                throw ase;
            }
            Message message = getMessageForResponse(exchange);
            message.setBody(result.translatedText());
        }
    }

    public static Message getMessageForResponse(final Exchange exchange) {
        return exchange.getMessage();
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
            producerHealthCheck = new Translate2ProducerHealthCheck(getEndpoint(), id);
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

    private static List<String> splitTerminologyNames(String text) {
        return Arrays.stream(text.split(","))
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .toList();
    }

}
