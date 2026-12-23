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
package org.apache.camel.component.alibaba.sls;

import java.util.HashMap;
import java.util.Map;

import com.aliyun.sls20201230.Client;
import com.aliyun.sls20201230.models.GetLogsRequest;
import com.aliyun.sls20201230.models.GetLogsResponse;
import com.aliyun.sls20201230.models.ListLogStoresRequest;
import com.aliyun.sls20201230.models.ListLogStoresResponse;
import com.aliyun.sls20201230.models.ListLogStoresResponseBody;
import com.aliyun.sls20201230.models.LogGroup;
import com.aliyun.sls20201230.models.PutLogsRequest;
import com.aliyun.sls20201230.models.PutLogsResponse;
import com.aliyun.teaopenapi.models.Config;
import org.apache.camel.Exchange;
import org.apache.camel.component.alibaba.common.OpenApiClientSupport;
import org.apache.camel.component.alibaba.common.models.ServiceKeys;
import org.apache.camel.component.alibaba.sls.constants.AlibabaSlsOperations;
import org.apache.camel.component.alibaba.sls.constants.AlibabaSlsProperties;
import org.apache.camel.component.alibaba.sls.models.ClientConfigurations;
import org.apache.camel.util.ObjectHelper;

public final class AlibabaSlsUtils {

    private AlibabaSlsUtils() {
    }

    public static Client createClient(AlibabaSlsEndpoint endpoint) throws Exception {
        if (ObjectHelper.isEmpty(endpoint.getRegion()) && ObjectHelper.isEmpty(endpoint.getEndpoint())) {
            throw new IllegalArgumentException("Region or endpoint is required");
        }

        return new Client(
                createTeaConfig(
                        endpoint.getAccessKey(),
                        endpoint.getSecretKey(),
                        endpoint.getServiceKeys(),
                        endpoint.getRegion(),
                        endpoint.getEndpoint()));
    }

    static Config createTeaConfig(
            String accessKey, String secretKey, ServiceKeys serviceKeys, String region, String endpoint) {
        Config config = new Config();
        // tea-openapi otherwise adds details of the runtime to the User-Agent of every request,
        // such as the coding agent it detects from environment variables
        config.setDisableSdkUserAgentInsights(true);
        config.setAccessKeyId(OpenApiClientSupport.resolveAccessKey(accessKey, serviceKeys));
        config.setAccessKeySecret(OpenApiClientSupport.resolveSecretKey(secretKey, serviceKeys));
        if (ObjectHelper.isNotEmpty(region)) {
            config.setRegionId(region);
        }
        if (ObjectHelper.isNotEmpty(endpoint)) {
            config.setEndpoint(endpoint);
        }
        return config;
    }

    public static ClientConfigurations createClientConfigurations(AlibabaSlsEndpoint endpoint, Exchange exchange) {
        ClientConfigurations configuration = new ClientConfigurations();
        configuration
                .setOperation(
                        OpenApiClientSupport.resolveString(exchange, AlibabaSlsProperties.OPERATION, endpoint.getOperation()));
        configuration.setProject(
                OpenApiClientSupport.resolveString(exchange, AlibabaSlsProperties.PROJECT, endpoint.getProject()));
        configuration.setLogStoreName(
                OpenApiClientSupport.resolveString(exchange, AlibabaSlsProperties.LOG_STORE_NAME, endpoint.getLogStoreName()));
        configuration.setQuery(OpenApiClientSupport.resolveString(exchange, AlibabaSlsProperties.QUERY, endpoint.getQuery()));
        // only getLogs uses these numbers, so another operation does not fail on their values
        if (AlibabaSlsOperations.GET_LOGS.equals(configuration.getOperation())) {
            configuration.setFrom(resolveNumber(exchange, AlibabaSlsProperties.FROM, Integer.class, endpoint.getFrom()));
            configuration.setTo(resolveNumber(exchange, AlibabaSlsProperties.TO, Integer.class, endpoint.getTo()));
            configuration.setLine(resolveNumber(exchange, AlibabaSlsProperties.LINE, Long.class, endpoint.getLine()));
            configuration.setOffset(resolveNumber(exchange, AlibabaSlsProperties.OFFSET, Long.class, endpoint.getOffset()));
        }
        configuration.setTopic(OpenApiClientSupport.resolveString(exchange, AlibabaSlsProperties.TOPIC, endpoint.getTopic()));
        configuration.setReverse(resolveBoolean(exchange, AlibabaSlsProperties.REVERSE, endpoint.getReverse()));
        configuration.setLogstoreNamePrefix(
                OpenApiClientSupport.resolveString(exchange, AlibabaSlsProperties.LOGSTORE_NAME, null));
        configuration.setMode(OpenApiClientSupport.resolveString(exchange, AlibabaSlsProperties.MODE, null));
        // only listLogStores uses these numbers, so another operation does not fail on their values
        if (AlibabaSlsOperations.LIST_LOG_STORES.equals(configuration.getOperation())) {
            configuration.setListOffset(resolveNumber(exchange, AlibabaSlsProperties.LIST_OFFSET, Integer.class, null));
            configuration.setSize(resolveNumber(exchange, AlibabaSlsProperties.SIZE, Integer.class, null));
        }
        configuration.setTelemetryType(
                OpenApiClientSupport.resolveString(exchange, AlibabaSlsProperties.TELEMETRY_TYPE, null));
        return configuration;
    }

    public static PutLogsRequest resolvePutLogsRequest(Exchange exchange) {
        Object body = exchange.getMessage().getBody();
        if (body instanceof PutLogsRequest putLogsRequest) {
            return putLogsRequest;
        }
        if (body instanceof LogGroup logGroup) {
            return new PutLogsRequest().setBody(logGroup);
        }
        throw new IllegalArgumentException("Body must be LogGroup or PutLogsRequest for putLogs");
    }

    public static GetLogsRequest buildGetLogsRequest(ClientConfigurations configuration) {
        GetLogsRequest request = new GetLogsRequest();
        if (ObjectHelper.isNotEmpty(configuration.getQuery())) {
            request.setQuery(configuration.getQuery());
        }
        if (configuration.getFrom() != null) {
            request.setFrom(configuration.getFrom());
        }
        if (configuration.getTo() != null) {
            request.setTo(configuration.getTo());
        }
        if (configuration.getLine() != null) {
            request.setLine(configuration.getLine());
        }
        if (configuration.getOffset() != null) {
            request.setOffset(configuration.getOffset());
        }
        if (ObjectHelper.isNotEmpty(configuration.getTopic())) {
            request.setTopic(configuration.getTopic());
        }
        if (configuration.getReverse() != null) {
            request.setReverse(configuration.getReverse());
        }
        return request;
    }

    public static ListLogStoresRequest buildListLogStoresRequest(ClientConfigurations configuration) {
        ListLogStoresRequest request = new ListLogStoresRequest();
        if (ObjectHelper.isNotEmpty(configuration.getLogstoreNamePrefix())) {
            request.setLogstoreName(configuration.getLogstoreNamePrefix());
        }
        if (ObjectHelper.isNotEmpty(configuration.getMode())) {
            request.setMode(configuration.getMode());
        }
        if (configuration.getListOffset() != null) {
            request.setOffset(configuration.getListOffset());
        }
        if (configuration.getSize() != null) {
            request.setSize(configuration.getSize());
        }
        if (ObjectHelper.isNotEmpty(configuration.getTelemetryType())) {
            request.setTelemetryType(configuration.getTelemetryType());
        }
        return request;
    }

    public static Map<String, Object> toPutLogsMap(PutLogsResponse response) {
        Map<String, Object> map = new HashMap<>();
        map.put("statusCode", response.getStatusCode());
        map.put("headers", response.getHeaders());
        return map;
    }

    public static Map<String, Object> toGetLogsMap(GetLogsResponse response) {
        Map<String, Object> map = new HashMap<>();
        map.put("statusCode", response.getStatusCode());
        map.put("headers", response.getHeaders());
        map.put("body", response.getBody());
        return map;
    }

    public static Map<String, Object> toListLogStoresMap(ListLogStoresResponse response) {
        Map<String, Object> map = new HashMap<>();
        map.put("statusCode", response.getStatusCode());
        map.put("headers", response.getHeaders());
        ListLogStoresResponseBody body = response.getBody();
        if (body != null) {
            map.put("count", body.getCount());
            map.put("logstores", body.getLogstores());
            map.put("total", body.getTotal());
        }
        return map;
    }

    public static String extractRequestId(Map<String, String> headers) {
        if (headers == null) {
            return null;
        }
        String requestId = headers.get("x-log-requestid");
        if (ObjectHelper.isEmpty(requestId)) {
            requestId = headers.get("x-log-requestId");
        }
        return requestId;
    }

    /**
     * The number of the header, of the exchange property of the same name, or of the option, in that order. An empty or
     * blank text counts as not set. A value that does not convert fails with a message that names the header or the
     * exchange property. KMSUtils does the same for the numberOfBytes header.
     */
    private static <T extends Number> T resolveNumber(Exchange exchange, String name, Class<T> type, T endpointValue) {
        T value = toNumber(exchange, exchange.getIn().getHeader(name), name, type, "header");
        if (value == null) {
            value = toNumber(exchange, exchange.getProperty(name), name, type, "exchange property");
        }
        return value != null ? value : endpointValue;
    }

    private static <T extends Number> T toNumber(Exchange exchange, Object value, String name, Class<T> type, String where) {
        if (ObjectHelper.isEmpty(value)) {
            return null;
        }
        T number = exchange.getContext().getTypeConverter().tryConvertTo(type, exchange, value);
        if (number == null) {
            throw new IllegalArgumentException(
                    "The " + name + " " + where + " must be a number of type " + type.getSimpleName() + ", but it is "
                                               + value);
        }
        return number;
    }

    private static Boolean resolveBoolean(Exchange exchange, String name, Boolean endpointValue) {
        Boolean value = exchange.getIn().getHeader(name, Boolean.class);
        if (value == null) {
            value = exchange.getProperty(name, Boolean.class);
        }
        if (value == null) {
            value = endpointValue;
        }
        return value;
    }
}
