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
package org.apache.camel.component.alibaba.oss;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A small server of Object Storage Service for the tests that use the client that the component creates. It listens on
 * 127.0.0.1 and a free port, and keeps its buckets and objects in memory. It answers the requests of the seven
 * operations and of the consumer in the form that the SDK reads. The SDK puts the bucket into the path of the URL for
 * an IP address. The server records each request. For a large object it makes the content while it sends it, and it
 * counts the bytes that it wrote. It checks no signature. It is no model of the whole service: it has what the tests
 * use.
 * <p>
 * For each object, the server keeps these headers of its put: Content-Type, Content-Encoding, Content-Disposition,
 * Cache-Control, and each header whose name starts with x-oss-meta-. It keeps the name of a user metadata in lower
 * case. It sends the kept headers with the answer of a get and of a head. A copy keeps them, as it keeps the object.
 * <p>
 * The server keeps the time of the last change of each object, in milliseconds. Each object has the time at which the
 * server added it, unless a test gave the time with putObject. So a copy has a new time. For an object that the server
 * has, the answer of a get and of a head has the time as the header Last-Modified. That header has the form of the
 * service: English, GMT, two digits for the day, and no milliseconds. The XML of a copy that the server made has the
 * time as LastModified, and so does each object of a listing of objects. In the XML, the time has three digits for the
 * milliseconds.
 */
final class FakeOssServer implements AutoCloseable {

    // made-up values, as the server checks no signature
    static final String ACCESS_KEY_ID = "made-up-access-key-id";
    static final String ACCESS_KEY_SECRET = "made-up-access-key-secret";
    static final String REGION = "made-up-region";

    // the headers of a put that the server keeps, besides the user metadata
    private static final List<String> KEPT_HEADERS
            = List.of("Content-Type", "Content-Encoding", "Content-Disposition", "Cache-Control");
    // the start of the name of each header of a user metadata
    private static final String USER_METADATA = "x-oss-meta-";
    // the form of the time in the header Last-Modified, as in Tue, 15 Dec 2026 10:00:00 GMT
    private static final DateTimeFormatter HTTP_TIME
            = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.ENGLISH).withZone(ZoneOffset.UTC);
    // the form of the time in the XML, as in 2026-12-15T10:00:00.123Z
    private static final DateTimeFormatter XML_TIME
            = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);

    // the Credential of a V4 Authorization header: Credential=<AccessKey ID>/<date>/<region>/oss/aliyun_v4_request
    private static final Pattern CREDENTIAL = Pattern.compile("Credential=([^/,]*)/[^/,]*/([^/,]*)/");

    /**
     * A request that the server got. It holds the method, the decoded path, the raw query, and the AccessKey ID and
     * region of the signature.
     */
    record Request(String method, String path, String query, String accessKeyId, String region) {
    }

    // the content, the size, the kept headers and the time of the last change of an object, in milliseconds. A large
    // object has no content, as the server makes it while it sends it
    private record StoredObject(byte[] content, long size, Map<String, String> headers, long lastModified) {
    }

    // the objects of each bucket, by key
    private final Map<String, NavigableMap<String, StoredObject>> buckets = new ConcurrentHashMap<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    // the bytes that the server wrote for each answer with a large object. It adds the count when the answer ends
    private final List<Long> largeAnswers = new CopyOnWriteArrayList<>();
    private final ExecutorService executor;
    private final HttpServer server;

    FakeOssServer() throws IOException {
        executor = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "fake-oss-server");
            thread.setDaemon(true);
            return thread;
        });
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.setExecutor(executor);
        server.start();
    }

    /**
     * The URI of a Camel endpoint whose client sends to this server, with the made-up region and AccessKey pair.
     */
    String uri(String bucketName) {
        return "alibaba-oss:" + bucketName + "?endpoint=" + address()
               + "&region=" + REGION + "&accessKey=" + ACCESS_KEY_ID + "&secretKey=" + ACCESS_KEY_SECRET;
    }

    /**
     * The address of the server, as the endpoint option of a client takes it.
     */
    String address() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    void putObject(String bucketName, String key, byte[] content) {
        putObject(bucketName, key, content, Map.of());
    }

    /**
     * Adds an object with headers, as a put with these headers adds it. The server keeps only the headers that it keeps
     * of a put.
     */
    void putObject(String bucketName, String key, byte[] content, Map<String, String> headers) {
        bucket(bucketName).put(key,
                new StoredObject(content, content.length, keptHeaders(headers), System.currentTimeMillis()));
    }

    /**
     * Adds an object with the given time of its last change, which the server keeps in milliseconds.
     */
    void putObject(String bucketName, String key, byte[] content, Instant lastModified) {
        bucket(bucketName).put(key, new StoredObject(content, content.length, Map.of(), lastModified.toEpochMilli()));
    }

    /**
     * Adds an object of the given size. The server makes its content while it sends it, so it holds no array of that
     * size.
     */
    void putLargeObject(String bucketName, String key, long size) {
        bucket(bucketName).put(key, new StoredObject(null, size, Map.of(), System.currentTimeMillis()));
    }

    /**
     * The content of an object, or null for a large object or a key that the bucket does not have.
     */
    byte[] content(String bucketName, String key) {
        StoredObject object = bucket(bucketName).get(key);
        return object != null ? object.content() : null;
    }

    /**
     * The headers that the server keeps for an object, or null for a key that the bucket does not have.
     */
    Map<String, String> headers(String bucketName, String key) {
        StoredObject object = bucket(bucketName).get(key);
        return object != null ? object.headers() : null;
    }

    /**
     * The time that the server keeps for an object, or null for a key that the bucket does not have.
     */
    Instant lastModified(String bucketName, String key) {
        StoredObject object = bucket(bucketName).get(key);
        return object != null ? Instant.ofEpochMilli(object.lastModified()) : null;
    }

    /**
     * The keys of the objects of a bucket, in sorted order.
     */
    List<String> keys(String bucketName) {
        return List.copyOf(bucket(bucketName).keySet());
    }

    List<Request> requests() {
        return requests;
    }

    List<Long> largeAnswers() {
        return largeAnswers;
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    private NavigableMap<String, StoredObject> bucket(String bucketName) {
        return buckets.computeIfAbsent(bucketName, name -> new ConcurrentSkipListMap<>());
    }

    private void handle(HttpExchange http) throws IOException {
        try (http) {
            URI uri = http.getRequestURI();
            Matcher credential = CREDENTIAL.matcher(String.valueOf(http.getRequestHeaders().getFirst("Authorization")));
            boolean signed = credential.find();
            requests.add(new Request(
                    http.getRequestMethod(), uri.getPath(), uri.getRawQuery(),
                    signed ? credential.group(1) : null, signed ? credential.group(2) : null));
            byte[] sent = http.getRequestBody().readAllBytes();

            // the path is /, /<bucket>/ or /<bucket>/<key>
            String[] parts = uri.getPath().substring(1).split("/", 2);
            if (parts[0].isEmpty()) {
                listBuckets(http);
            } else if (parts.length == 1 || parts[1].isEmpty()) {
                listObjects(http, parts[0], query(uri.getRawQuery()));
            } else {
                answerObject(http, bucket(parts[0]), parts[1], sent);
            }
        }
    }

    private void answerObject(HttpExchange http, NavigableMap<String, StoredObject> bucket, String key, byte[] sent)
            throws IOException {
        String method = http.getRequestMethod();
        String copySource = http.getRequestHeaders().getFirst("x-oss-copy-source");
        StoredObject object = bucket.get(key);
        if (method.equals("PUT") && copySource != null) {
            copyObject(http, bucket, key, copySource);
        } else if (method.equals("PUT")) {
            Map<String, String> headers = new HashMap<>();
            http.getRequestHeaders().forEach((name, values) -> headers.put(name, values.get(0)));
            bucket.put(key, new StoredObject(sent, sent.length, keptHeaders(headers), System.currentTimeMillis()));
            http.sendResponseHeaders(200, -1);
        } else if (method.equals("DELETE")) {
            bucket.remove(key);
            http.sendResponseHeaders(204, -1);
        } else if (object == null) {
            error(http, 404, "NoSuchKey", "The specified key does not exist.");
        } else if (method.equals("HEAD")) {
            addObjectHeaders(http, object);
            http.getResponseHeaders().add("Content-Length", String.valueOf(object.size()));
            http.sendResponseHeaders(200, -1);
        } else if (object.content() == null) {
            addObjectHeaders(http, object);
            sendLargeObject(http, object.size());
        } else {
            addObjectHeaders(http, object);
            http.sendResponseHeaders(200, object.content().length);
            http.getResponseBody().write(object.content());
        }
    }

    /**
     * Adds the kept headers of an object and the header Last-Modified to the answer of a get or a head.
     */
    private static void addObjectHeaders(HttpExchange http, StoredObject object) {
        object.headers().forEach(http.getResponseHeaders()::add);
        http.getResponseHeaders().add("Last-Modified", HTTP_TIME.format(Instant.ofEpochMilli(object.lastModified())));
    }

    /**
     * The headers that the server keeps of a put: the four of KEPT_HEADERS under these names, and each user metadata
     * with its name in lower case. A name can come in any case.
     */
    private static Map<String, String> keptHeaders(Map<String, String> headers) {
        Map<String, String> kept = new HashMap<>();
        headers.forEach((name, value) -> {
            String lowerCase = name.toLowerCase(Locale.ROOT);
            if (lowerCase.startsWith(USER_METADATA)) {
                kept.put(lowerCase, value);
            } else {
                KEPT_HEADERS.stream().filter(name::equalsIgnoreCase).findFirst()
                        .ifPresent(keptName -> kept.put(keptName, value));
            }
        });
        return Map.copyOf(kept);
    }

    private void copyObject(HttpExchange http, NavigableMap<String, StoredObject> bucket, String key, String copySource)
            throws IOException {
        // the copy source is /<bucket>/<key>, with the key in URL encoding
        String[] source = URI.create(copySource).getPath().substring(1).split("/", 2);
        StoredObject copied = bucket(source[0]).get(source[1]);
        if (copied == null) {
            error(http, 404, "NoSuchKey", "The specified key does not exist.");
            return;
        }
        // the copy keeps the content and the headers of its source, with the time of the copy
        StoredObject copy = new StoredObject(copied.content(), copied.size(), copied.headers(), System.currentTimeMillis());
        bucket.put(key, copy);
        send(http, 200, "<CopyObjectResult><LastModified>" + xmlTime(copy) + "</LastModified></CopyObjectResult>");
    }

    // the time of the last change of an object, in the form of the XML
    private static String xmlTime(StoredObject object) {
        return XML_TIME.format(Instant.ofEpochMilli(object.lastModified()));
    }

    private void sendLargeObject(HttpExchange http, long size) throws IOException {
        http.sendResponseHeaders(200, size);
        byte[] block = new byte[64 * 1024];
        long written = 0;
        try {
            OutputStream out = http.getResponseBody();
            while (written < size) {
                int length = (int) Math.min(block.length, size - written);
                out.write(block, 0, length);
                written += length;
            }
        } finally {
            // the answer ends here, also when the client drops the connection before the end
            largeAnswers.add(written);
        }
    }

    private void listObjects(HttpExchange http, String bucketName, Map<String, String> query) throws IOException {
        int maxKeys = Integer.parseInt(query.getOrDefault("max-keys", "100"));
        String prefix = query.getOrDefault("prefix", "");
        String token = query.get("continuation-token");
        NavigableMap<String, StoredObject> bucket = bucket(bucketName);
        // the token is the last key of the page before, in Base64, so the next page starts after that key
        Map<String, StoredObject> objects = token == null
                ? bucket : bucket.tailMap(new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8), false);

        // the SDK asks for the keys in URL encoding
        StringBuilder xml = new StringBuilder("<ListBucketResult><Name>").append(bucketName)
                .append("</Name><EncodingType>url</EncodingType>");
        String last = null;
        boolean truncated = false;
        int count = 0;
        for (Map.Entry<String, StoredObject> entry : objects.entrySet()) {
            if (!entry.getKey().startsWith(prefix)) {
                continue;
            }
            if (count == maxKeys) {
                truncated = true;
                break;
            }
            count++;
            last = entry.getKey();
            xml.append("<Contents><Key>").append(URLEncoder.encode(last, StandardCharsets.UTF_8).replace("+", "%20"))
                    .append("</Key><LastModified>").append(xmlTime(entry.getValue()))
                    .append("</LastModified><Size>").append(entry.getValue().size()).append("</Size></Contents>");
        }
        xml.append("<IsTruncated>").append(truncated).append("</IsTruncated>");
        if (truncated) {
            xml.append("<NextContinuationToken>")
                    .append(Base64.getUrlEncoder().withoutPadding().encodeToString(last.getBytes(StandardCharsets.UTF_8)))
                    .append("</NextContinuationToken>");
        }
        send(http, 200, xml.append("</ListBucketResult>").toString());
    }

    private void listBuckets(HttpExchange http) throws IOException {
        StringBuilder xml = new StringBuilder("<ListAllMyBucketsResult><Buckets>");
        for (String name : buckets.keySet()) {
            xml.append("<Bucket><Name>").append(name).append("</Name></Bucket>");
        }
        send(http, 200, xml.append("</Buckets></ListAllMyBucketsResult>").toString());
    }

    private static void error(HttpExchange http, int status, String code, String message) throws IOException {
        send(http, status, "<Error><Code>" + code + "</Code><Message>" + message + "</Message></Error>");
    }

    private static void send(HttpExchange http, int status, String xml) throws IOException {
        byte[] body = xml.getBytes(StandardCharsets.UTF_8);
        http.getResponseHeaders().add("Content-Type", "application/xml");
        http.sendResponseHeaders(status, body.length);
        http.getResponseBody().write(body);
    }

    private static Map<String, String> query(String rawQuery) {
        Map<String, String> answer = new HashMap<>();
        for (String part : rawQuery == null ? new String[0] : rawQuery.split("&")) {
            int equals = part.indexOf('=');
            if (equals > 0) {
                answer.put(part.substring(0, equals), URLDecoder.decode(part.substring(equals + 1), StandardCharsets.UTF_8));
            }
        }
        return answer;
    }
}
