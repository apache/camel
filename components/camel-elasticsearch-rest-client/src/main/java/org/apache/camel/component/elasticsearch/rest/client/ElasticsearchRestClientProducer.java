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
package org.apache.camel.component.elasticsearch.rest.client;

import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.apache.camel.AsyncCallback;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.support.DefaultAsyncProducer;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.http.HttpHost;
import org.apache.http.auth.UsernamePasswordCredentials;
import org.apache.http.client.CredentialsProvider;
import org.apache.http.entity.ContentType;
import org.apache.http.nio.entity.NStringEntity;
import org.apache.http.util.EntityUtils;
import org.elasticsearch.client.Node;
import org.elasticsearch.client.Request;
import org.elasticsearch.client.Response;
import org.elasticsearch.client.ResponseListener;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestClientBuilder;
import org.elasticsearch.client.sniff.ElasticsearchNodesSniffer;
import org.elasticsearch.client.sniff.SniffOnFailureListener;
import org.elasticsearch.client.sniff.Sniffer;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import static org.apache.camel.component.elasticsearch.rest.client.ElasticSearchRestClientConstant.OPERATION;

public class ElasticsearchRestClientProducer extends DefaultAsyncProducer {
    public static final String PUT = "PUT";
    public static final String DELETE = "DELETE";
    public static final String POST = "POST";
    public static final String GET = "GET";

    // the characters that an index name must not contain, besides the comma and the wildcard of a list or pattern
    private static final String INVALID_INDEX_NAME_CHARS = "\\/?\"<>|# ";

    private ElasticsearchRestClientEndpoint endpoint;
    private RestClient restClient;
    private boolean createdRestClient;
    private Sniffer sniffer;

    public ElasticsearchRestClientProducer(ElasticsearchRestClientEndpoint endpoint) {
        super(endpoint);
        this.endpoint = endpoint;
    }

    @Override
    public boolean process(Exchange exchange, AsyncCallback callback) {
        try {
            doProcess(exchange, callback);
        } catch (Exception e) {
            exchange.setException(e);
            callback.done(true);
            return true;
        }
        return false;
    }

    public void doProcess(Exchange exchange, AsyncCallback callback) throws Exception {
        String indexName = this.endpoint.getIndexName();
        if (ObjectHelper.isEmpty(indexName)) {
            indexName = exchange.getMessage().getHeader(ElasticSearchRestClientConstant.INDEX_NAME, String.class);
            if (ObjectHelper.isEmpty(indexName)) {
                throw new IllegalArgumentException(
                        "Index Name is mandatory");
            }
        }

        Request request = generateRequest(exchange, indexName);
        performRequest(exchange, callback, request);
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        restClient = this.endpoint.getRestClient();
        if (restClient == null) {
            restClient = createClient();
            createdRestClient = true;
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();

        if (createdRestClient && restClient != null) {
            if (sniffer != null) {
                IOHelper.close(sniffer);
                sniffer = null;
            }

            IOHelper.close(restClient);
            restClient = null;
        }
    }

    /**
     * Generate REST Request depending on content of Exchange
     */
    private Request generateRequest(Exchange exchange, String indexName) throws Exception {
        ElasticsearchRestClientOperation operation = resolveOperation(endpoint, exchange);
        return switch (operation) {
            case CREATE_INDEX -> createIndexRequest(indexName, exchange);
            case DELETE_INDEX -> deleteIndexRequest(indexName);
            case INDEX_OR_UPDATE -> indexRequest(indexName, exchange);
            case GET_BY_ID -> getById(indexName, exchange);
            case SEARCH -> search(indexName, exchange);
            case DELETE -> delete(indexName, exchange);
        };
    }

    /**
     * Async request to Elasticsearch or equivalent Server
     */
    private void performRequest(
            Exchange exchange, AsyncCallback callback, Request request) {
        restClient.performRequestAsync(
                request,
                new ResponseListener() {
                    @Override
                    public void onSuccess(Response response) {
                        try {
                            // Get response
                            String responseBody = EntityUtils.toString(response.getEntity());
                            // Create a Json Object from the response
                            JsonObject jsonObject = convertHttpEntityToJsonObject(responseBody);
                            populateExchange(jsonObject);
                        } catch (Exception e) {
                            exchange.setException(e);
                        }

                        callback.done(false);
                    }

                    private JsonObject convertHttpEntityToJsonObject(String httpResponse) {
                        // Jackson ObjectMapper
                        ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults().build();

                        // Convert JSON content to Map<String, Object>
                        Map<String, Object> map = objectMapper.readValue(httpResponse, new TypeReference<>() {
                        });
                        // convert to JsonObject
                        return new JsonObject(map);
                    }

                    /**
                     * Generate response Body of the Exchange, depending on operation Type
                     */
                    private void populateExchange(JsonObject doc) {
                        ElasticsearchRestClientOperation operation = resolveOperation(endpoint, exchange);
                        switch (operation) {
                            case INDEX_OR_UPDATE -> exchange.getMessage().setBody(extractID(doc));
                            case CREATE_INDEX, DELETE_INDEX -> exchange.getMessage().setBody(extractAck(doc));
                            case DELETE -> exchange.getMessage().setBody(extractDeleted(doc));
                            case GET_BY_ID -> exchange.getMessage().setBody(extractDocument(doc));
                            case SEARCH -> exchange.getMessage().setBody(extractSearch(doc));
                        }
                    }

                    @Override
                    public void onFailure(Exception e) {
                        exchange.setException(e);
                        callback.done(false);
                    }
                });
    }

    /***
     * Generate the Request for operation CREATE_INDEX
     */
    private Request createIndexRequest(String indexName, Exchange exchange) {
        var endpoint = "/" + indexPath(indexName);
        var request = new Request(PUT, endpoint);
        var additionalParameters
                = exchange.getMessage().getHeader(ElasticSearchRestClientConstant.INDEX_SETTINGS, String.class);
        if (ObjectHelper.isNotEmpty(additionalParameters)) {
            request.setEntity(new NStringEntity(additionalParameters, ContentType.APPLICATION_JSON));
        }
        return request;
    }

    /***
     * Generate the Request for operation DELETE_INDEX
     */
    private Request deleteIndexRequest(String indexName) {
        var endpoint = "/" + indexPath(indexName);
        return new Request(DELETE, endpoint);
    }

    /**
     * Generate the Request for operation INDEX_OR_UPDATE
     */
    private Request indexRequest(String indexName, Exchange exchange) throws InvalidPayloadException {
        var jsonBody = exchange.getMessage().getMandatoryBody(String.class);

        var endpoint = "/" + indexPath(indexName) + "/_doc";

        // Gets the id of the document if specified
        var id = exchange.getMessage().getHeader(ElasticSearchRestClientConstant.ID, String.class);
        if (ObjectHelper.isNotEmpty(id)) {
            endpoint = endpoint + "/" + documentIdPath(id);
        }

        Request request = new Request(POST, endpoint);
        request.setEntity(new NStringEntity(jsonBody, ContentType.APPLICATION_JSON));

        return request;
    }

    /**
     * Generate the Request for operation GET_BY_ID
     */
    private Request getById(String indexName, Exchange exchange) {
        // the id of the header, as for the other operations, else the one of the body
        var id = exchange.getMessage().getHeader(ElasticSearchRestClientConstant.ID, String.class);
        if (ObjectHelper.isEmpty(id)) {
            id = exchange.getMessage().getBody(String.class);
            if (ObjectHelper.isEmpty(id)) {
                throw new IllegalArgumentException(
                        "id value is mandatory when performing GET_BY_ID operation");
            }
        }
        var endpoint = "/" + indexPath(indexName) + "/_doc/" + documentIdPath(id);
        return new Request(GET, endpoint);
    }

    /**
     * Generate the Request for DELETE
     */
    private Request delete(String indexName, Exchange exchange) {
        // the id of the header, as for the other operations, else the one of the body
        var id = exchange.getMessage().getHeader(ElasticSearchRestClientConstant.ID, String.class);
        if (ObjectHelper.isEmpty(id)) {
            id = exchange.getMessage().getBody(String.class);
            if (ObjectHelper.isEmpty(id)) {
                throw new IllegalArgumentException(
                        "id value is mandatory when performing DELETE operation");
            }
        }
        var endpoint = "/" + indexPath(indexName) + "/_doc/" + documentIdPath(id);
        return new Request(DELETE, endpoint);
    }

    /**
     * Generate the Request for operation SEARCH
     */
    private Request search(String indexName, Exchange exchange) {
        var endpoint = "/" + indexPath(indexName) + "/_search";
        // Create Request : at this stage this one get all results
        Request request = new Request(GET, endpoint);

        // if user has passed the Request in the header
        var advancedQuery = exchange.getMessage().getHeader(ElasticSearchRestClientConstant.SEARCH_QUERY, String.class);
        if (ObjectHelper.isNotEmpty(advancedQuery)) {
            request.setJsonEntity(advancedQuery);
        } else {
            // check if we have criteria in the body for simple matches, to create the query Json request
            var queryParameters = exchange.getMessage().getBody(Map.class);
            if (ObjectHelper.isNotEmpty(queryParameters)) {
                var jsonRequest = createQueryFromMap(queryParameters);
                request.setJsonEntity(jsonRequest);
            } else if (queryParameters == null) {
                // else the body is the JSON query, as the header would be
                var jsonQuery = exchange.getMessage().getBody(String.class);
                if (ObjectHelper.isNotEmpty(jsonQuery)) {
                    request.setJsonEntity(jsonQuery);
                }
            }
        }

        return request;
    }

    /**
     * The index name, or the comma separated list of index names, as one path segment of the request. Each name is
     * checked against the characters Elasticsearch does not allow in an index name, except the wildcard ({@code *}) of
     * an index pattern.
     */
    private static String indexPath(String indexName) {
        for (String name : indexName.split(",", -1)) {
            if (name.isEmpty() || ".".equals(name) || "..".equals(name)
                    || name.chars().anyMatch(c -> INVALID_INDEX_NAME_CHARS.indexOf(c) >= 0)) {
                throw new IllegalArgumentException(
                        "Invalid index name: " + indexName + " (an index name must not be empty, . or .., and must not contain"
                                                   + " \\ / ? \" < > | # or a space)");
            }
        }
        return pathSegment(indexName);
    }

    /**
     * The document id as one path segment of the request
     */
    private static String documentIdPath(String id) {
        if (".".equals(id) || "..".equals(id)) {
            throw new IllegalArgumentException("Invalid document id: " + id);
        }
        return pathSegment(id);
    }

    /**
     * Encodes the value, so it is sent as one path segment, with the reserved characters percent-encoded
     */
    private static String pathSegment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /**
     * creates an Elasticsearch Json Query based on matches
     */
    private String createQueryFromMap(Map<String, Object> queryParameters) {
        ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults().build();
        ObjectNode matchObject = objectMapper.createObjectNode();
        ArrayNode mustArray = objectMapper.createArrayNode();

        for (Map.Entry<String, Object> entry : queryParameters.entrySet()) {
            ObjectNode fieldObject = objectMapper.createObjectNode();
            ObjectNode matchNode = objectMapper.createObjectNode();
            Object value = entry.getValue();
            if (value instanceof String) {
                matchNode.put(entry.getKey(), (String) value);
            } else if (value instanceof Integer) {
                matchNode.put(entry.getKey(), (Integer) value);
            } else if (value instanceof Long) {
                matchNode.put(entry.getKey(), (Long) value);
            } else if (value instanceof Double) {
                matchNode.put(entry.getKey(), (Double) value);
            } else if (value instanceof Boolean) {
                matchNode.put(entry.getKey(), (Boolean) value);
            } else if (value != null) {
                matchNode.put(entry.getKey(), value.toString());
            }
            fieldObject.set("match", matchNode);
            mustArray.add(fieldObject);
        }

        matchObject.set("must", mustArray);

        ObjectNode boolObject = objectMapper.createObjectNode().set("bool", matchObject);
        ObjectNode queryObject = objectMapper.createObjectNode().set("query", boolObject);

        // Convert the JSON object to a string
        return queryObject.toPrettyString();
    }

    /***
     * Extract ACK value from Response Body from API server
     */
    boolean extractAck(JsonObject doc) {
        return doc.getBoolean("acknowledged");
    }

    /**
     * Extract Deleted from Response Body from API Server
     */
    boolean extractDeleted(JsonObject doc) {
        return "deleted".equals(doc.getString("result"));
    }

    /**
     * Extract ID value from Response Body from API server
     */
    String extractID(JsonObject doc) {
        return doc.getString("_id");
    }

    /**
     * Extract Document from response
     */
    String extractDocument(JsonObject doc) {
        // the document exists: for a missing document the server answers 404, which fails the request before
        Map<String, Object> map = doc.getMap("_source");
        if (map == null) {
            // a response without the source of the document
            return null;
        }
        JsonObject jsonObject = new JsonObject(map);

        return jsonObject.toJson();
    }

    /**
     * Extract Document from response
     */
    String extractSearch(JsonObject doc) {
        Map<String, Object> hitsLevel1 = doc.getMap("hits");
        List<Map<String, Object>> hitsLevel2;
        hitsLevel2 = (List<Map<String, Object>>) hitsLevel1.get("hits");
        List<Object> extractedValues = hitsLevel2.stream()
                .map(map -> map.get("_source"))
                .collect(Collectors.toList());
        JsonArray response = new JsonArray(extractedValues);
        return response.toJson();
    }

    /**
     * Creates Rest Client from information in the Endpoint
     */
    private RestClient createClient() throws Exception {
        final HttpHost[] httpHosts = getHttpHosts();
        final ElasticsearchNodesSniffer.Scheme sniffedNodesScheme
                = this.endpoint.isEnableSniffer() ? sniffedNodesScheme(List.of(httpHosts)) : null;
        final RestClientBuilder builder = RestClient.builder(httpHosts);
        // the credentials provider reads the nodes from the client, as the sniffer can change them
        final AtomicReference<RestClient> restClientRef = new AtomicReference<>();

        builder.setRequestConfigCallback(requestConfigBuilder -> requestConfigBuilder
                .setConnectTimeout(this.endpoint.getConnectionTimeout()).setSocketTimeout(this.endpoint.getSocketTimeout()));

        // Create SniffOnFailureListener before building the RestClient so sniffAfterFailureDelay can take effect
        final SniffOnFailureListener sniffOnFailureListener
                = this.endpoint.isEnableSniffer() ? new SniffOnFailureListener() : null;
        if (sniffOnFailureListener != null) {
            builder.setFailureListener(sniffOnFailureListener);
        }

        builder.setHttpClientConfigCallback(httpClientBuilder -> {
            CredentialsProvider credentialsProvider
                    = createCredentialsProvider(() -> nodeHosts(restClientRef.get(), httpHosts));
            if (credentialsProvider != null) {
                httpClientBuilder.setDefaultCredentialsProvider(credentialsProvider);
            }
            if (this.endpoint.getSslContextParameters() != null) {
                // Use SSLContextParameters (allows configuring named groups, signature schemes, cipher suites and
                // protocols), e.g. for post-quantum readiness on JDK 25+
                try {
                    httpClientBuilder.setSSLContext(
                            this.endpoint.getSslContextParameters().createSSLContext(getEndpoint().getCamelContext()));
                } catch (Exception e) {
                    throw new RuntimeException("Failed to create SSLContext from SSLContextParameters", e);
                }
            } else if (this.endpoint.getCertificatePath() != null) {
                httpClientBuilder.setSSLContext(createSslContextFromCa());
            }
            return httpClientBuilder;
        });
        final RestClient restClient = builder.build();
        restClientRef.set(restClient);

        // initiate Sniffer and link it to the SniffOnFailureListener
        if (sniffOnFailureListener != null) {
            sniffer = Sniffer.builder(restClient)
                    .setNodesSniffer(new ElasticsearchNodesSniffer(
                            restClient, ElasticsearchNodesSniffer.DEFAULT_SNIFF_REQUEST_TIMEOUT, sniffedNodesScheme))
                    .setSniffIntervalMillis(this.endpoint.getSnifferInterval())
                    .setSniffAfterFailureDelayMillis(this.endpoint.getSniffAfterFailureDelay())
                    .build();
            sniffOnFailureListener.setSniffer(sniffer);
        }
        return restClient;
    }

    /**
     * The scheme of the nodes that the sniffer finds: the scheme of the configured hosts. The sniffer gives the same
     * scheme to every node, so the configured hosts must not mix http and https.
     */
    static ElasticsearchNodesSniffer.Scheme sniffedNodesScheme(Collection<HttpHost> hosts) {
        Set<String> schemes = NodeScopedCredentialsProvider.schemesOf(hosts);
        if (schemes.size() > 1) {
            throw new IllegalArgumentException(
                    "The hostAddressesList " + hosts + " mixes http and https, which enableSniffer does not support:"
                                               + " the nodes that the sniffer finds all get the same scheme");
        }
        return schemes.contains("https") ? ElasticsearchNodesSniffer.Scheme.HTTPS : ElasticsearchNodesSniffer.Scheme.HTTP;
    }

    /**
     * Creates the provider of the configured user and password, which offers them only to the given nodes, over the
     * schemes of the configured hosts, or returns null when no credentials are configured.
     */
    CredentialsProvider createCredentialsProvider(Supplier<? extends Collection<HttpHost>> nodes) {
        if (this.endpoint.getUser() == null || this.endpoint.getPassword() == null) {
            return null;
        }
        return new NodeScopedCredentialsProvider(
                new UsernamePasswordCredentials(this.endpoint.getUser(), this.endpoint.getPassword()),
                NodeScopedCredentialsProvider.schemesOf(List.of(getHttpHosts())), nodes);
    }

    private static List<HttpHost> nodeHosts(RestClient restClient, HttpHost[] configuredHosts) {
        if (restClient == null) {
            return List.of(configuredHosts);
        }
        return restClient.getNodes().stream().map(Node::getHost).toList();
    }

    private HttpHost[] getHttpHosts() {
        if (ObjectHelper.isEmpty(this.endpoint.getHostAddressesList())) {
            throw new IllegalArgumentException(
                    "RestClient or HostAddressesList is mandatory");
        }

        String[] hostAdresses = this.endpoint.getHostAddressesList().split(",");
        // Create an array of HttpHost instances
        HttpHost[] httpHostArray = Arrays.stream(hostAdresses)
                .map(address -> HttpHost.create(address.trim()))
                .toArray(HttpHost[]::new);
        return httpHostArray;
    }

    /**
     * A SSL context based on the self-signed CA, so that using this SSL Context allows to connect to the Elasticsearch
     * service
     *
     * @return a customized SSL Context
     */
    private SSLContext createSslContextFromCa() {
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            InputStream resolveMandatoryResourceAsInputStream
                    = ResourceHelper.resolveMandatoryResourceAsInputStream(getEndpoint().getCamelContext(),
                            this.endpoint.getCertificatePath());
            Certificate trustedCa = factory.generateCertificate(resolveMandatoryResourceAsInputStream);
            KeyStore trustStore = KeyStore.getInstance("pkcs12");
            trustStore.load(null, null);
            trustStore.setCertificateEntry("ca", trustedCa);

            final SSLContext sslContext = SSLContext.getInstance("TLSv1.3");
            TrustManagerFactory trustManagerFactory
                    = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trustManagerFactory.init(trustStore);
            sslContext.init(null, trustManagerFactory.getTrustManagers(), null);
            return sslContext;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private ElasticsearchRestClientOperation resolveOperation(ElasticsearchRestClientEndpoint endpoint, Exchange exchange) {
        ElasticsearchRestClientOperation operation
                = exchange.getMessage().getHeader(OPERATION, endpoint.getOperation(), ElasticsearchRestClientOperation.class);
        if (operation == null) {
            throw new IllegalArgumentException("operation value is mandatory");
        }
        return operation;
    }
}
