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
package org.apache.camel.component.typesafeai;

import java.net.URI;

import org.apache.camel.language.typesafeai.TypeSafeAiLanguage.UncertaintyPolicy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.util.ObjectHelper;

@UriParams
public class TypeSafeAiConfiguration implements Cloneable {
    @UriParam(label = "security", security = "secret",
              description = "The TypeSafe AI API key, sent as a Bearer token in the Authorization header. Only visible ASCII characters are allowed.")
    @Metadata(required = true)
    private String apiKey;
    @UriParam(label = "common", defaultValue = "https://api.typesafe.ai",
              description = "The base URL of the TypeSafe AI API: an http or https URL without user info, query or fragment. apiPath is appended to it, keeping any path the base URL has, for example of a gateway. HTTP redirects are not followed.")
    private String baseUrl = "https://api.typesafe.ai";
    @UriParam(label = "common", defaultValue = "/v1/systemone",
              description = "The path of the decision API, appended to baseUrl; the leading slash is optional. Only a path: no scheme, host, query or fragment. A service at another path must still accept the TypeSafe AI request and return its response format.")
    private String apiPath = "/v1/systemone";
    @UriParam(label = "common", defaultValue = "jev-latest",
              description = "The ID or alias of the TypeSafe AI model, sent in each request. A model entry in a request Map given as the message body takes precedence. Use a versioned ID instead of an alias such as jev-latest to keep the decisions stable.")
    private String model = "jev-latest";
    @UriParam(label = "common", defaultValue = "30000",
              description = "The timeout in milliseconds for an evaluation: connecting, sending the request and reading the complete response body. On timeout the HTTP request is cancelled and a java.util.concurrent.TimeoutException is thrown. Must be positive.")
    private long requestTimeout = 30000;
    @UriParam(label = "common", defaultValue = "64",
              description = "The maximum number of evaluations that run at the same time on this endpoint, shared by its producers and the typesafe-ai language expressions that use it. A further evaluation fails at once with a RejectedExecutionException; it is not queued and not sent. Must be positive.")
    private int maxConcurrentRequests = 64;

    @UriParam(label = "common",
              description = "The questions as a JSON object: each key is a question name and each value a question object with a type of noul (yes/no), choice or score, optional instructions and the criteria. When set, the producer sends these questions with the state selected by the state option; when neither questions nor questionsResource is set, the message body must be the complete request Map. Validated when the endpoint starts. Cannot be combined with questionsResource.")
    private String questions;
    @UriParam(label = "common",
              description = "The resource with the questions, in the same JSON format as the questions option, for example classpath:questions.json or file:questions.json (no prefix means the classpath). Read as UTF-8 and validated once when the endpoint starts; at most 4 MB. Cannot be combined with questions.")
    private String questionsResource;
    @UriParam(label = "common",
              description = "A Simple expression that selects the state to evaluate (the message body by default). Used by the producer when questions or questionsResource is set, and by the typesafe-ai language unless it sets its own state. The result must be text, or a Map or a List of JSON values; for bytes or a stream use ${bodyAs(String)}. Must not be null.")
    @Metadata(supportSimpleExpression = true)
    private String state = "${body}";
    @UriParam(label = "producer",
              description = "The name of the exchange property to store the response JsonObject in, leaving the message body unchanged. When not set, the response replaces the message body.")
    private String resultProperty;

    @UriParam(label = "advanced", defaultValue = "0.5",
              description = "The default threshold of the typesafe-ai language: a predicate matches when the noul probability (of yes) is equal to or greater than this value. Between 0 and 1. Not used by the producer.")
    private double threshold = 0.5;
    @UriParam(label = "advanced", defaultValue = "0",
              description = "The default uncertainty band of the typesafe-ai language: a noul probability within threshold minus and plus this value (inclusive) is uncertain and handled by uncertaintyPolicy. 0 turns the band off. threshold minus uncertainty must not be below 0 and threshold plus uncertainty not above 1. Not used by the producer.")
    private double uncertainty;
    @UriParam(label = "advanced", defaultValue = "NonMatch",
              description = "The default for what the typesafe-ai language does when the noul probability is within the uncertainty band: NonMatch makes the predicate false, Fail throws a TypeSafeAiUncertainResultException. Not used by the producer.")
    private UncertaintyPolicy uncertaintyPolicy = UncertaintyPolicy.NonMatch;

    public double getThreshold() {
        return threshold;
    }

    /**
     * The default threshold of the typesafe-ai language: a predicate matches when the noul probability (of yes) is
     * equal to or greater than this value. Between 0 and 1. Not used by the producer.
     */
    public void setThreshold(double threshold) {
        this.threshold = threshold;
    }

    public double getUncertainty() {
        return uncertainty;
    }

    /**
     * The default uncertainty band of the typesafe-ai language: a noul probability within threshold minus and plus this
     * value (inclusive) is uncertain and handled by uncertaintyPolicy. 0 turns the band off. threshold minus
     * uncertainty must not be below 0 and threshold plus uncertainty not above 1. Not used by the producer.
     */
    public void setUncertainty(double uncertainty) {
        this.uncertainty = uncertainty;
    }

    public UncertaintyPolicy getUncertaintyPolicy() {
        return uncertaintyPolicy;
    }

    /**
     * The default for what the typesafe-ai language does when the noul probability is within the uncertainty band:
     * NonMatch makes the predicate false, Fail throws a TypeSafeAiUncertainResultException. Not used by the producer.
     */
    public void setUncertaintyPolicy(UncertaintyPolicy uncertaintyPolicy) {
        this.uncertaintyPolicy = uncertaintyPolicy;
    }

    public String getQuestions() {
        return questions;
    }

    /**
     * The questions as a JSON object: each key is a question name and each value a question object with a type of noul
     * (yes/no), choice or score, optional instructions and the criteria. When set, the producer sends these questions
     * with the state selected by the state option; when neither questions nor questionsResource is set, the message
     * body must be the complete request Map. Validated when the endpoint starts. Cannot be combined with
     * questionsResource.
     */
    public void setQuestions(String questions) {
        this.questions = questions;
    }

    /**
     * @since  4.23
     */
    public String getQuestionsResource() {
        return questionsResource;
    }

    /**
     * The resource with the questions, in the same JSON format as the questions option, for example
     * classpath:questions.json or file:questions.json (no prefix means the classpath). Read as UTF-8 and validated once
     * when the endpoint starts; at most 4 MB. Cannot be combined with questions.
     */
    public void setQuestionsResource(String questionsResource) {
        this.questionsResource = questionsResource;
    }

    public String getState() {
        return state;
    }

    /**
     * A Simple expression that selects the state to evaluate (the message body by default). Used by the producer when
     * questions or questionsResource is set, and by the typesafe-ai language unless it sets its own state. The result
     * must be text, or a Map or a List of JSON values; for bytes or a stream use ${bodyAs(String)}. Must not be null.
     */
    public void setState(String state) {
        this.state = state;
    }

    public String getResultProperty() {
        return resultProperty;
    }

    /**
     * The name of the exchange property to store the response JsonObject in, leaving the message body unchanged. When
     * not set, the response replaces the message body.
     */
    public void setResultProperty(String resultProperty) {
        this.resultProperty = resultProperty;
    }

    public String getApiKey() {
        return apiKey;
    }

    /**
     * The TypeSafe AI API key, sent as a Bearer token in the Authorization header. Only visible ASCII characters are
     * allowed.
     */
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    /**
     * The base URL of the TypeSafe AI API: an http or https URL without user info, query or fragment. apiPath is
     * appended to it, keeping any path the base URL has, for example of a gateway. HTTP redirects are not followed.
     */
    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getApiPath() {
        return apiPath;
    }

    /**
     * The path of the decision API, appended to baseUrl; the leading slash is optional. Only a path: no scheme, host,
     * query or fragment. A service at another path must still accept the TypeSafe AI request and return its response
     * format.
     */
    public void setApiPath(String apiPath) {
        this.apiPath = apiPath;
    }

    public String getModel() {
        return model;
    }

    /**
     * The ID or alias of the TypeSafe AI model, sent in each request. A model entry in a request Map given as the
     * message body takes precedence. Use a versioned ID instead of an alias such as jev-latest to keep the decisions
     * stable.
     */
    public void setModel(String model) {
        this.model = model;
    }

    public long getRequestTimeout() {
        return requestTimeout;
    }

    /**
     * The timeout in milliseconds for an evaluation: connecting, sending the request and reading the complete response
     * body. On timeout the HTTP request is cancelled and a java.util.concurrent.TimeoutException is thrown. Must be
     * positive.
     */
    public void setRequestTimeout(long requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public int getMaxConcurrentRequests() {
        return maxConcurrentRequests;
    }

    /**
     * The maximum number of evaluations that run at the same time on this endpoint, shared by its producers and the
     * typesafe-ai language expressions that use it. A further evaluation fails at once with a
     * RejectedExecutionException; it is not queued and not sent. Must be positive.
     */
    public void setMaxConcurrentRequests(int maxConcurrentRequests) {
        this.maxConcurrentRequests = maxConcurrentRequests;
    }

    public TypeSafeAiConfiguration copy() {
        try {
            return (TypeSafeAiConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }

    void validate() {
        if (questions != null && questionsResource != null) {
            throw new IllegalArgumentException("questions and questionsResource are mutually exclusive");
        }
        if (questionsResource != null && questionsResource.isBlank()) {
            throw new IllegalArgumentException("questionsResource must not be blank");
        }
        ObjectHelper.notNull(apiKey, "apiKey");
        ObjectHelper.notNull(model, "model");
        ObjectHelper.notNull(baseUrl, "baseUrl");
        ObjectHelper.notNull(apiPath, "apiPath");
        if (apiKey.isBlank() || model.isBlank()) {
            throw new IllegalArgumentException("apiKey and model must not be blank");
        }
        if (apiKey.chars().anyMatch(c -> c < 33 || c > 126)) {
            throw new IllegalArgumentException("apiKey must contain only visible ASCII characters");
        }
        URI uri = URI.create(baseUrl);
        if (!("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()))
                || uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null || uri.getQuery() != null) {
            throw new IllegalArgumentException("baseUrl must be an HTTP(S) URL without user information, query or fragment");
        }
        if (apiPath.isBlank()) {
            throw new IllegalArgumentException("apiPath must not be blank");
        }
        URI path = URI.create(apiPath);
        if (path.getScheme() != null || path.getRawAuthority() != null || path.getQuery() != null
                || path.getFragment() != null) {
            throw new IllegalArgumentException("apiPath must be a path without a scheme, authority, query or fragment");
        }
        if (requestTimeout <= 0) {
            throw new IllegalArgumentException("requestTimeout must be positive");
        }
        if (maxConcurrentRequests <= 0) {
            throw new IllegalArgumentException("maxConcurrentRequests must be positive");
        }
    }
}
