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
package org.apache.camel.component.docling;

import java.net.http.HttpRequest;
import java.util.function.Supplier;

import ai.docling.serve.api.DoclingServeApi;
import ai.docling.serve.client.DoclingServeClient;
import ai.docling.serve.client.JsonReadException;
import ai.docling.serve.client.operations.RequestContext;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * A {@link DoclingServeClient} that sends the access token in the {@code Authorization: Bearer} header.
 * <p>
 * Since docling-java 0.7.4, the docling-serve client can send a bearer token, but only a static one, set once on the
 * builder. A token resolved from the {@code oauthProfile} option must be resolved again on every request, so that it is
 * renewed when it expires, so this subclass sends the header itself, for the static {@code authenticationToken} too.
 * <p>
 * The client leaves {@link #createRequestBuilder(RequestContext)} open for subclasses, which is where the header is
 * added here. Everything else, including the JSON codec, mirrors the client the builder itself would have created.
 * <p>
 * The token is obtained from the supplier on every request so that short-lived OAuth tokens are renewed automatically
 * when they expire (camel-oauth caches them until expiry). Passing a constant-returning supplier is equivalent to the
 * old single-token behaviour.
 * <p>
 * The {@code bearerToken} option of the upstream builder is not set, so the header is sent once.
 */
final class BearerTokenDoclingServeClient extends DoclingServeClient {

    // as the client of the builder, read a value of an enum that a newer docling-serve added, such as the category of a
    // failure, as the @JsonEnumDefaultValue constant (UNKNOWN) instead of failing
    private final JsonMapper jsonMapper = JsonMapper.builder()
            .enable(EnumFeature.READ_UNKNOWN_ENUM_VALUES_USING_DEFAULT_VALUE)
            .build();
    private final Supplier<String> tokenSupplier;

    BearerTokenDoclingServeClient(DoclingServeClientBuilder<?, ?> builder, Supplier<String> tokenSupplier) {
        super(builder);
        this.tokenSupplier = tokenSupplier;
    }

    @Override
    protected <T> T readValue(String value, Class<T> type) {
        try {
            return jsonMapper.readValue(value, type);
        } catch (JacksonException e) {
            throw new JsonReadException(e);
        }
    }

    @Override
    protected <T> String writeValueAsString(T value) {
        // Jackson 3 makes JacksonException unchecked, so it propagates as it is, as in the client of the builder
        if (prettyPrintJson()) {
            return jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        }
        return jsonMapper.writeValueAsString(value);
    }

    @Override
    protected <I, O> HttpRequest.Builder createRequestBuilder(RequestContext<I, O> context) {
        return super.createRequestBuilder(context).header("Authorization", "Bearer " + tokenSupplier.get());
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends DoclingServeApi, B extends DoclingServeApi.DoclingApiBuilder<T, B>> B toBuilder() {
        // the token is not part of DoclingServeApiConfig, so a builder cannot carry it over
        return (B) DoclingServeClient.builder().config(config());
    }
}
