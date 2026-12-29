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
package org.apache.camel.component.aws2.s3;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A minimal in-process fake of the S3 API calls the consumer makes for a single bucket (path-style requests): head
 * bucket, list objects (v2, paginated with max-keys and start-after/continuation-token), head, get, delete and copy
 * object. A copy to another bucket is only recorded. An object can be removed right after it was listed, the gets (and
 * heads) of an object can be refused, and the body of an object can be cut short.
 */
final class FakeS3Server {

    private final String bucket;
    private final HttpServer server;
    private final NavigableMap<String, byte[]> objects = new ConcurrentSkipListMap<>();
    private final Map<String, String> contentTypes = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> gets = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> heads = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> headBuckets = new ConcurrentHashMap<>();
    private final Set<String> refusedBuckets = ConcurrentHashMap.newKeySet();
    private final List<String> deletes = new CopyOnWriteArrayList<>();
    private final List<String> copies = new CopyOnWriteArrayList<>();
    private final Set<String> removedWhenListed = ConcurrentHashMap.newKeySet();
    private final Set<String> refused = ConcurrentHashMap.newKeySet();
    private final Map<String, AtomicInteger> refusedGets = new ConcurrentHashMap<>();
    private final Set<String> cutBodies = ConcurrentHashMap.newKeySet();

    FakeS3Server(String bucket) throws IOException {
        this.bucket = bucket;
        this.server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        this.server.createContext("/", this::handle);
    }

    void start() {
        server.start();
    }

    void stop() {
        server.stop(0);
    }

    String endpoint() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    void put(String key, String content) {
        put(key, content, "text/plain");
    }

    void put(String key, String content, String contentType) {
        objects.put(key, content.getBytes(StandardCharsets.UTF_8));
        contentTypes.put(key, contentType);
    }

    boolean contains(String key) {
        return objects.containsKey(key);
    }

    /**
     * The object is removed as soon as a listing has returned it (once), as another consumer or a lifecycle rule does.
     */
    void removeWhenListed(String key) {
        removedWhenListed.add(key);
    }

    /**
     * Every get (and head) of the object is refused with 403 (AccessDenied), which the client does not retry, until
     * {@link #allowGets(String)}.
     */
    void refuseGets(String key) {
        refused.add(key);
    }

    void allowGets(String key) {
        refused.remove(key);
    }

    /**
     * Every head bucket request for the given bucket is refused with 403 (AccessDenied).
     */
    void refuseHeadBucket(String bucketName) {
        refusedBuckets.add(bucketName);
    }

    /**
     * The number of head bucket requests for the given bucket.
     */
    int headBuckets(String bucketName) {
        AtomicInteger n = headBuckets.get(bucketName);
        return n != null ? n.get() : 0;
    }

    /**
     * The number of gets of the object that were refused.
     */
    int refusedGets(String key) {
        AtomicInteger n = refusedGets.get(key);
        return n != null ? n.get() : 0;
    }

    /**
     * The connection is closed before the whole body of the object was sent (once), so its download fails.
     */
    void cutBodyOfNextGet(String key) {
        cutBodies.add(key);
    }

    int gets(String key) {
        AtomicInteger n = gets.get(key);
        return n != null ? n.get() : 0;
    }

    /**
     * The number of gets of any object that were answered with the object.
     */
    int gets() {
        return gets.values().stream().mapToInt(AtomicInteger::get).sum();
    }

    /**
     * The number of heads of the object that were answered with its metadata.
     */
    int heads(String key) {
        AtomicInteger n = heads.get(key);
        return n != null ? n.get() : 0;
    }

    /**
     * The keys of the delete object requests, in order.
     */
    List<String> deletes() {
        return List.copyOf(deletes);
    }

    /**
     * The copy object requests, in order, as {@code sourceBucket/sourceKey -> destinationBucket/destinationKey}.
     */
    List<String> copies() {
        return List.copyOf(copies);
    }

    private void handle(HttpExchange http) throws IOException {
        // path-style requests: /bucket/key
        String path = http.getRequestURI().getRawPath().substring(1);
        int slash = path.indexOf('/');
        String requestBucket = decode(slash >= 0 ? path.substring(0, slash) : path);
        String key = slash >= 0 && slash < path.length() - 1 ? decode(path.substring(slash + 1)) : null;
        String method = http.getRequestMethod();
        if (key == null) {
            if ("GET".equals(method) && query(http).containsKey("list-type")) {
                list(http, query(http));
            } else if ("HEAD".equals(method)) {
                headBuckets.computeIfAbsent(requestBucket, k -> new AtomicInteger()).incrementAndGet();
                if (refusedBuckets.contains(requestBucket)) {
                    respond(http, 403, null, null);
                } else if (!bucket.equals(requestBucket)) {
                    respond(http, 404, null, null);
                } else {
                    respond(http, 200, null, null);
                }
            } else {
                // location, ...
                respond(http, 200, null, null);
            }
            return;
        }
        String copySource = http.getRequestHeaders().getFirst("x-amz-copy-source");
        if ("PUT".equals(method) && copySource != null) {
            copy(http, decode(copySource), requestBucket, key);
            return;
        }
        byte[] data = objects.get(key);
        switch (method) {
            case "HEAD" -> {
                if (!bucket.equals(requestBucket)) {
                    respond(http, 404, null, null);
                } else if (refused.contains(key)) {
                    // as S3 does, without an error body
                    refusedGets.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
                    respond(http, 403, null, null);
                } else if (data == null) {
                    respond(http, 404, null, null);
                } else {
                    heads.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
                    objectHeaders(http, key, data);
                    http.sendResponseHeaders(200, -1);
                    http.close();
                }
            }
            case "GET" -> {
                if (!bucket.equals(requestBucket)) {
                    error(http, 404, "NoSuchBucket", "The specified bucket does not exist.", key, requestBucket);
                } else if (refused.contains(key)) {
                    refusedGets.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
                    error(http, 403, "AccessDenied", "Access Denied", key);
                } else if (data == null) {
                    noSuchKey(http, key);
                } else {
                    gets.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
                    objectHeaders(http, key, data);
                    if (cutBodies.remove(key)) {
                        // announces more than is sent, and closes the connection
                        http.sendResponseHeaders(200, data.length + 100L);
                        http.getResponseBody().write(data);
                        http.getResponseBody().flush();
                        http.close();
                        return;
                    }
                    http.sendResponseHeaders(200, data.length);
                    try (OutputStream os = http.getResponseBody()) {
                        os.write(data);
                    }
                }
            }
            case "DELETE" -> {
                deletes.add(key);
                objects.remove(key);
                contentTypes.remove(key);
                http.sendResponseHeaders(204, -1);
                http.close();
            }
            default -> respond(http, 405, null, null);
        }
    }

    private void copy(HttpExchange http, String source, String destinationBucket, String destinationKey)
            throws IOException {
        String sourcePath = source.startsWith("/") ? source.substring(1) : source;
        int slash = sourcePath.indexOf('/');
        String sourceBucket = sourcePath.substring(0, slash);
        String sourceKey = sourcePath.substring(slash + 1);
        copies.add(sourceBucket + "/" + sourceKey + " -> " + destinationBucket + "/" + destinationKey);
        byte[] data = bucket.equals(sourceBucket) ? objects.get(sourceKey) : null;
        if (data == null) {
            noSuchKey(http, sourceKey);
            return;
        }
        if (bucket.equals(destinationBucket)) {
            objects.put(destinationKey, data);
        }
        respond(http, 200, "application/xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><CopyObjectResult>"
                                              + "<LastModified>2026-10-09T00:00:00.000Z</LastModified>"
                                              + "<ETag>\"0123456789abcdef0123456789abcdef\"</ETag></CopyObjectResult>");
    }

    private void list(HttpExchange http, Map<String, String> query) throws IOException {
        int maxKeys = query.containsKey("max-keys") ? Integer.parseInt(query.get("max-keys")) : 1000;
        String after = query.get("continuation-token");
        if (after == null) {
            after = query.get("start-after");
        }
        NavigableMap<String, byte[]> view = after != null ? objects.tailMap(after, false) : objects;
        StringBuilder contents = new StringBuilder();
        int count = 0;
        String last = null;
        List<String> listed = new ArrayList<>();
        for (Map.Entry<String, byte[]> e : view.entrySet()) {
            if (count == maxKeys) {
                break;
            }
            contents.append("<Contents><Key>").append(e.getKey()).append("</Key>")
                    .append("<LastModified>2026-10-09T00:00:00.000Z</LastModified>")
                    .append("<ETag>\"0123456789abcdef0123456789abcdef\"</ETag>")
                    .append("<Size>").append(e.getValue().length).append("</Size>")
                    .append("<StorageClass>STANDARD</StorageClass></Contents>");
            last = e.getKey();
            listed.add(last);
            count++;
        }
        boolean truncated = last != null && objects.higherKey(last) != null;
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                     + "<ListBucketResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\">"
                     + "<Name>" + bucket + "</Name><Prefix></Prefix>"
                     + "<KeyCount>" + count + "</KeyCount><MaxKeys>" + maxKeys + "</MaxKeys>"
                     + "<IsTruncated>" + truncated + "</IsTruncated>"
                     + (truncated ? "<NextContinuationToken>" + last + "</NextContinuationToken>" : "")
                     + contents + "</ListBucketResult>";
        respond(http, 200, "application/xml", xml);
        for (String key : listed) {
            if (removedWhenListed.remove(key)) {
                objects.remove(key);
                contentTypes.remove(key);
            }
        }
    }

    private void objectHeaders(HttpExchange http, String key, byte[] data) {
        http.getResponseHeaders().add("ETag", "\"0123456789abcdef0123456789abcdef\"");
        http.getResponseHeaders().add("Last-Modified", "Fri, 09 Oct 2026 00:00:00 GMT");
        http.getResponseHeaders().add("Content-Type", contentTypes.getOrDefault(key, "text/plain"));
        http.getResponseHeaders().add("Content-Length", String.valueOf(data.length));
    }

    private void noSuchKey(HttpExchange http, String key) throws IOException {
        error(http, 404, "NoSuchKey", "The specified key does not exist.", key);
    }

    private void error(HttpExchange http, int status, String code, String message, String key) throws IOException {
        error(http, status, code, message, key, bucket);
    }

    private void error(HttpExchange http, int status, String code, String message, String key, String errorBucket)
            throws IOException {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Error><Code>" + code + "</Code>"
                     + "<Message>" + message + "</Message><Key>" + key + "</Key>"
                     + "<BucketName>" + errorBucket + "</BucketName><Resource>/" + errorBucket + "/" + key + "</Resource>"
                     + "<RequestId>1</RequestId><HostId>1</HostId></Error>";
        respond(http, status, "application/xml", xml);
    }

    private static void respond(HttpExchange http, int status, String contentType, String body) throws IOException {
        if (body == null) {
            http.sendResponseHeaders(status, -1);
            http.close();
            return;
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        http.getResponseHeaders().add("Content-Type", contentType);
        http.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = http.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static Map<String, String> query(HttpExchange http) {
        Map<String, String> answer = new HashMap<>();
        String q = http.getRequestURI().getRawQuery();
        if (q != null) {
            for (String part : q.split("&")) {
                int eq = part.indexOf('=');
                answer.put(decode(eq >= 0 ? part.substring(0, eq) : part), eq >= 0 ? decode(part.substring(eq + 1)) : "");
            }
        }
        return answer;
    }

    private static String decode(String s) {
        return URLDecoder.decode(s, StandardCharsets.UTF_8);
    }
}
