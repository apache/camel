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
import tools.jackson.databind.json.JsonMapper;

/**
 * A {@link DoclingServeClient} that sends the access token in the {@code Authorization: Bearer} header.
 * <p>
 * The docling-serve client only supports API key authentication, which it always sends in the {@code X-Api-Key} header,
 * and it offers no way to configure any other header. A bearer token - for example one resolved from the
 * {@code oauthProfile} option, or one issued by an OAuth proxy sitting in front of docling-serve - therefore never
 * reaches the server, and every request fails with a 401 even though the endpoint is configured with credentials.
 * <p>
 * The client leaves {@link #createRequestBuilder(RequestContext)} open for subclasses, which is where the header is
 * added here. Everything else, including the JSON codec, mirrors the client the builder itself would have created.
 * <p>
 * The token is obtained from the supplier on every request so that short-lived OAuth tokens are renewed automatically
 * when they expire (camel-oauth caches them until expiry). Passing a constant-returning supplier is equivalent to the
 * old single-token behaviour.
 * <p>
 * Upstream support for a bearer token is proposed in
 * <a href="https://github.com/docling-project/docling-java/pull/785">docling-java#785</a>; this subclass can be
 * replaced by the client option once it lands.
 */
final class BearerTokenDoclingServeClient extends DoclingServeClient {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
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
