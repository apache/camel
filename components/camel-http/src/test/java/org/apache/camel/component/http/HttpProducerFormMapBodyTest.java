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
package org.apache.camel.component.http;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.impl.bootstrap.HttpServer;
import org.apache.hc.core5.http.impl.bootstrap.ServerBootstrap;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A Map body with the Content-Type application/x-www-form-urlencoded is sent as a form.
 */
public class HttpProducerFormMapBodyTest extends BaseHttpTest {

    private static final String FORM = "application/x-www-form-urlencoded";

    private HttpServer localServer;
    private String endpointUrl;

    @Override
    public void setupResources() throws Exception {
        localServer = ServerBootstrap.bootstrap()
                .setCanonicalHostName("localhost").setHttpProcessor(getBasicHttpProcessor())
                .setConnectionReuseStrategy(getConnectionReuseStrategy()).setResponseFactory(getHttpResponseFactory())
                // answers the Content-Type headers and the body of the request
                .register("/form", (request, response, context) -> {
                    String types = Arrays.toString(request.getHeaders("Content-Type"));
                    String body = EntityUtils.toString(request.getEntity(), StandardCharsets.UTF_8);
                    response.setCode(200);
                    response.setEntity(new StringEntity(types + "\n" + body, ContentType.TEXT_PLAIN));
                })
                .create();
        localServer.start();
        endpointUrl = "http://localhost:" + localServer.getLocalPort() + "/form";
    }

    @Override
    public void cleanupResources() throws Exception {
        if (localServer != null) {
            localServer.stop();
        }
    }

    @Test
    public void theEntriesAreTheFields() {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("name", "Donald Duck");
        form.put("e&mail", "donald=1@example.com");
        form.put("qty", 2);
        form.put("city", "K\u00f8benhavn");

        assertSent(send(endpointUrl, FORM, form), FORM,
                "name=Donald+Duck&e%26mail=donald%3D1%40example.com&qty=2&city=K%C3%B8benhavn");
    }

    @Test
    public void aListOrAnArrayIsARepeatedField() {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("color", List.of("red", "green,blue"));
        form.put("size", new String[] { "S", "M" });
        form.put("none", List.of());

        assertSent(send(endpointUrl, FORM, form), FORM, "color=red&color=green%2Cblue&size=S&size=M");
    }

    @Test
    public void aNullOrEmptyValueIsAnEmptyField() {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("a", null);
        form.put("b", "");
        // converted to null
        form.put("c", new NoText());
        form.put("d", Arrays.asList("x", null));

        assertSent(send(endpointUrl, FORM, form), FORM, "a=&b=&c=&d=x&d=");
    }

    @Test
    public void aNullKeyIsLeftOut() {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put(null, "x");
        form.put("a", "b");

        assertSent(send(endpointUrl, FORM, form), FORM, "a=b");
    }

    @Test
    public void anEmptyMapIsAnEmptyForm() {
        assertSent(send(endpointUrl, FORM, Map.of()), FORM, "");
    }

    @ParameterizedTest
    @CsvSource({
            "application/x-www-form-urlencoded; charset=ISO-8859-1, application/x-www-form-urlencoded; charset=ISO-8859-1,"
                 + "K%F8benhavn",
            "application/x-www-form-urlencoded;charset=UTF-8, application/x-www-form-urlencoded; charset=UTF-8,"
                                  + "K%C3%B8benhavn",
            "Application/X-WWW-Form-Urlencoded, application/x-www-form-urlencoded, K%C3%B8benhavn" })
    public void theCharsetIsTheOneOfTheContentType(String contentType, String sent, String value) {
        assertSent(send(endpointUrl, contentType, Map.of("city", "K\u00f8benhavn")), sent, "city=" + value);
    }

    @ParameterizedTest
    @CsvSource({
            "'', application/x-www-form-urlencoded, application/x-www-form-urlencoded; charset=ISO-8859-1, K%F8benhavn",
            "'', application/x-www-form-urlencoded; charset=UTF-8, application/x-www-form-urlencoded; charset=UTF-8,"
                                                                                                                         + "K%C3%B8benhavn",
            "?contentTypeCharsetEnabled=false, application/x-www-form-urlencoded, application/x-www-form-urlencoded,"
                                                                                                                                             + "K%C3%B8benhavn" })
    public void theCharsetOfTheExchangeIsUsedAsForAString(String options, String contentType, String sent, String value) {
        Exchange exchange = template.request(endpointUrl + options, e -> {
            e.setProperty(Exchange.CHARSET_NAME, "ISO-8859-1");
            e.getIn().setHeader(Exchange.CONTENT_TYPE, contentType);
            e.getIn().setBody(Map.of("city", "K\u00f8benhavn"));
        });
        assertSent(exchange, sent, "city=" + value);

        // the Content-Type of a String body is the same
        exchange = template.request(endpointUrl + options, e -> {
            e.setProperty(Exchange.CHARSET_NAME, "ISO-8859-1");
            e.getIn().setHeader(Exchange.CONTENT_TYPE, contentType);
            e.getIn().setBody("a=b");
        });
        assertSent(exchange, sent, "a=b");
    }

    @Test
    public void multipartUploadDoesNotSendAForm() {
        Exchange exchange = send(endpointUrl + "?multipartUpload=true", FORM, Map.of("a", "b"));

        assertThat(exchange.getException()).hasMessageContaining("the body is a Map");
    }

    private Exchange send(String url, String contentType, Map<String, ?> form) {
        return template.request(url, e -> {
            e.getIn().setHeader(Exchange.CONTENT_TYPE, contentType);
            e.getIn().setBody(form);
        });
    }

    private static void assertSent(Exchange exchange, String contentType, String body) {
        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getBody(String.class))
                .isEqualTo("[Content-Type: " + contentType + "]\n" + body);
    }

    private static final class NoText {
        @Override
        public String toString() {
            return null;
        }
    }
}
