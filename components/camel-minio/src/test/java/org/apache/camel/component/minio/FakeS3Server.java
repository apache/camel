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
package org.apache.camel.component.minio;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A minimal in-process fake of the S3 API calls the minio consumer and producer make for a single bucket: head bucket,
 * list objects (v2, with a prefix, paginated with max-keys and start-after/continuation-token), stat, get (also of a
 * byte range), put, copy, delete object and delete objects (in quiet mode). A copy to another bucket is answered and
 * recorded, but the other bucket holds nothing. The gets (or the stats and gets) of an object can be refused with 403
 * (AccessDenied), and so can the delete of an object in a delete objects request.
 */
final class FakeS3Server {

    private final String bucket;
    private final HttpServer server;
    private final NavigableMap<String, byte[]> objects = new ConcurrentSkipListMap<>();
    private final Map<String, AtomicInteger> gets = new ConcurrentHashMap<>();
    private final Map<String, Map<String, String>> userMetadata = new ConcurrentHashMap<>();
    private final Map<String, Map<String, String>> putHeaders = new ConcurrentHashMap<>();
    private final Set<String> refusedDeletes = ConcurrentHashMap.newKeySet();
    private final Set<String> deleteWhenListed = ConcurrentHashMap.newKeySet();
    private final Set<String> deleteWhenStatted = ConcurrentHashMap.newKeySet();
    private final Set<String> refusedGets = ConcurrentHashMap.newKeySet();
    private final Set<String> refusedStats = ConcurrentHashMap.newKeySet();
    private final List<String> copies = new CopyOnWriteArrayList<>();
    private final List<String> deletes = new CopyOnWriteArrayList<>();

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
        objects.put(key, content.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The object is deleted right after a listing returned it, as if another consumer deleted it before the stat.
     */
    void deleteWhenListed(String key) {
        deleteWhenListed.add(key);
    }

    /**
     * The object is deleted right after a stat (HEAD) of it, as if another consumer deleted it before the get.
     */
    void deleteWhenStatted(String key) {
        deleteWhenStatted.add(key);
    }

    /**
     * Every get of the object is refused with 403 (AccessDenied), which the client does not retry.
     */
    void refuseGets(String key) {
        refusedGets.add(key);
    }

    /**
     * Every stat and get of the object is refused with 403, as for an object encrypted with a customer key.
     */
    void refuseStats(String key) {
        refusedStats.add(key);
        refusedGets.add(key);
    }

    /**
     * The delete of the object in a delete objects request is refused (reported as an AccessDenied error of the
     * object).
     */
    void refuseDeletes(String key) {
        refusedDeletes.add(key);
    }

    boolean contains(String key) {
        return objects.containsKey(key);
    }

    /**
     * The content of the object as it was stored, or null.
     */
    byte[] content(String key) {
        return objects.get(key);
    }

    /**
     * The user metadata (x-amz-meta-* request headers, names in lower case) of the last put of the object, or null.
     */
    Map<String, String> userMetadata(String key) {
        return userMetadata.get(key);
    }

    /**
     * The request headers (names in lower case) of the last put of the object, or null.
     */
    Map<String, String> putHeaders(String key) {
        return putHeaders.get(key);
    }

    int gets(String key) {
        AtomicInteger n = gets.get(key);
        return n != null ? n.get() : 0;
    }

    /**
     * The copies made, in order, as {@code source-bucket/key -> destination-bucket/key}.
     */
    List<String> copies() {
        return copies;
    }

    /**
     * The keys of the objects deleted, in order, whether they existed or not.
     */
    List<String> deletes() {
        return deletes;
    }

    private void handle(HttpExchange http) throws IOException {
        // path style: /bucket or /bucket/key
        String path = http.getRequestURI().getRawPath().substring(1);
        int slash = path.indexOf('/');
        String pathBucket = decode(slash < 0 ? path : path.substring(0, slash));
        String key = slash >= 0 && slash < path.length() - 1 ? decode(path.substring(slash + 1)) : null;
        String method = http.getRequestMethod();
        String copySource = http.getRequestHeaders().getFirst("x-amz-copy-source");
        if (key != null && "PUT".equals(method) && copySource != null) {
            copy(http, copySource, pathBucket, key);
            return;
        }
        if (!bucket.equals(pathBucket)) {
            // another bucket, such as the destination bucket of a move: it exists, and holds nothing
            if (key == null) {
                respond(http, 200, null, null);
            } else {
                noSuchKey(http, key);
            }
            return;
        }
        if (key == null) {
            if ("GET".equals(method) && query(http).containsKey("list-type")) {
                list(http, query(http));
            } else if ("POST".equals(method) && query(http).containsKey("delete")) {
                deleteObjects(http);
            } else {
                // head bucket, location, ...
                respond(http, 200, null, null);
            }
            return;
        }
        byte[] data = objects.get(key);
        switch (method) {
            case "HEAD" -> {
                if (refusedStats.contains(key)) {
                    respond(http, 403, null, null);
                } else if (data == null) {
                    respond(http, 404, null, null);
                } else {
                    objectHeaders(http, data);
                    http.sendResponseHeaders(200, -1);
                    http.close();
                    if (deleteWhenStatted.remove(key)) {
                        objects.remove(key);
                    }
                }
            }
            case "GET" -> {
                if (refusedGets.contains(key)) {
                    accessDenied(http, key);
                } else if (data == null) {
                    noSuchKey(http, key);
                } else {
                    gets.computeIfAbsent(key, k -> new AtomicInteger()).incrementAndGet();
                    String range = http.getRequestHeaders().getFirst("Range");
                    int status = 200;
                    if (range != null && range.startsWith("bytes=")) {
                        // bytes=first-last (both inclusive), as the client sends for an offset and a length
                        String[] bounds = range.substring(6).split("-");
                        int first = Integer.parseInt(bounds[0]);
                        int last = bounds.length > 1 ? Integer.parseInt(bounds[1]) : data.length - 1;
                        data = Arrays.copyOfRange(data, first, Math.min(last + 1, data.length));
                        status = 206;
                    }
                    objectHeaders(http, data);
                    http.sendResponseHeaders(status, data.length);
                    try (OutputStream os = http.getResponseBody()) {
                        os.write(data);
                    }
                }
            }
            case "PUT" -> {
                // a single part upload: the body is the content of the object (the client sends the length it was
                // given as Content-Length)
                try (InputStream is = http.getRequestBody()) {
                    objects.put(key, is.readAllBytes());
                }
                Map<String, String> meta = new HashMap<>();
                Map<String, String> headers = new HashMap<>();
                http.getRequestHeaders().forEach((name, values) -> {
                    headers.put(name.toLowerCase(Locale.ROOT), values.get(0));
                    if (name.toLowerCase(Locale.ROOT).startsWith("x-amz-meta-")) {
                        meta.put(name.toLowerCase(Locale.ROOT), values.get(0));
                    }
                });
                userMetadata.put(key, meta);
                putHeaders.put(key, headers);
                http.getResponseHeaders().add("ETag", "\"0123456789abcdef0123456789abcdef\"");
                http.sendResponseHeaders(200, -1);
                http.close();
            }
            case "DELETE" -> {
                deletes.add(key);
                objects.remove(key);
                http.sendResponseHeaders(204, -1);
                http.close();
            }
            default -> respond(http, 405, null, null);
        }
    }

    private void copy(HttpExchange http, String copySource, String toBucket, String toKey) throws IOException {
        // x-amz-copy-source: /bucket/key, encoded as a path
        String source = decode(copySource.startsWith("/") ? copySource.substring(1) : copySource);
        int slash = source.indexOf('/');
        String fromBucket = source.substring(0, slash);
        String fromKey = source.substring(slash + 1);
        copies.add(fromBucket + "/" + fromKey + " -> " + toBucket + "/" + toKey);
        byte[] data = bucket.equals(fromBucket) ? objects.get(fromKey) : null;
        if (data == null) {
            noSuchKey(http, fromKey);
            return;
        }
        if (bucket.equals(toBucket)) {
            objects.put(toKey, data);
        }
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                     + "<CopyObjectResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\">"
                     + "<LastModified>2026-10-09T00:00:00.000Z</LastModified>"
                     + "<ETag>\"0123456789abcdef0123456789abcdef\"</ETag></CopyObjectResult>";
        respond(http, 200, "application/xml", xml);
    }

    private void deleteObjects(HttpExchange http) throws IOException {
        String request;
        try (InputStream is = http.getRequestBody()) {
            request = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
        // quiet mode: only the objects that could not be deleted are in the answer
        StringBuilder errors = new StringBuilder();
        Matcher matcher = Pattern.compile("<Key>(.*?)</Key>").matcher(request);
        while (matcher.find()) {
            String key = matcher.group(1);
            if (refusedDeletes.contains(key)) {
                errors.append("<Error><Key>").append(key).append("</Key><Code>AccessDenied</Code>")
                        .append("<Message>Access Denied</Message></Error>");
            } else {
                deletes.add(key);
                objects.remove(key);
            }
        }
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                     + "<DeleteResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\">" + errors + "</DeleteResult>";
        respond(http, 200, "application/xml", xml);
    }

    private void list(HttpExchange http, Map<String, String> query) throws IOException {
        int maxKeys = query.containsKey("max-keys") ? Integer.parseInt(query.get("max-keys")) : 1000;
        String prefix = query.getOrDefault("prefix", "");
        String after = query.get("continuation-token");
        if (after == null) {
            after = query.get("start-after");
        }
        NavigableMap<String, byte[]> view = after != null ? objects.tailMap(after, false) : objects;
        StringBuilder contents = new StringBuilder();
        int count = 0;
        String last = null;
        for (Map.Entry<String, byte[]> e : view.entrySet()) {
            if (!e.getKey().startsWith(prefix)) {
                continue;
            }
            if (count == maxKeys) {
                break;
            }
            contents.append("<Contents><Key>").append(e.getKey()).append("</Key>")
                    .append("<LastModified>2026-10-09T00:00:00.000Z</LastModified>")
                    .append("<ETag>\"0123456789abcdef0123456789abcdef\"</ETag>")
                    .append("<Size>").append(e.getValue().length).append("</Size>")
                    .append("<StorageClass>STANDARD</StorageClass></Contents>");
            last = e.getKey();
            count++;
        }
        for (String key : deleteWhenListed) {
            if (contents.indexOf("<Key>" + key + "</Key>") >= 0 && deleteWhenListed.remove(key)) {
                objects.remove(key);
            }
        }
        String next = last != null ? objects.higherKey(last) : null;
        while (next != null && !next.startsWith(prefix)) {
            next = objects.higherKey(next);
        }
        boolean truncated = next != null;
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                     + "<ListBucketResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\">"
                     + "<Name>" + bucket + "</Name><Prefix></Prefix>"
                     + "<KeyCount>" + count + "</KeyCount><MaxKeys>" + maxKeys + "</MaxKeys>"
                     + "<IsTruncated>" + truncated + "</IsTruncated>"
                     + (truncated ? "<NextContinuationToken>" + last + "</NextContinuationToken>" : "")
                     + contents + "</ListBucketResult>";
        respond(http, 200, "application/xml", xml);
    }

    private static void objectHeaders(HttpExchange http, byte[] data) {
        http.getResponseHeaders().add("ETag", "\"0123456789abcdef0123456789abcdef\"");
        http.getResponseHeaders().add("Last-Modified", "Fri, 09 Oct 2026 00:00:00 GMT");
        http.getResponseHeaders().add("Content-Type", "text/plain");
        http.getResponseHeaders().add("Content-Length", String.valueOf(data.length));
    }

    private void accessDenied(HttpExchange http, String key) throws IOException {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Error><Code>AccessDenied</Code>"
                     + "<Message>Access Denied</Message><Key>" + key + "</Key>"
                     + "<BucketName>" + bucket + "</BucketName><Resource>/" + bucket + "/" + key + "</Resource>"
                     + "<RequestId>1</RequestId><HostId>1</HostId></Error>";
        respond(http, 403, "application/xml", xml);
    }

    private void noSuchKey(HttpExchange http, String key) throws IOException {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Error><Code>NoSuchKey</Code>"
                     + "<Message>The specified key does not exist.</Message><Key>" + key + "</Key>"
                     + "<BucketName>" + bucket + "</BucketName><Resource>/" + bucket + "/" + key + "</Resource>"
                     + "<RequestId>1</RequestId><HostId>1</HostId></Error>";
        respond(http, 404, "application/xml", xml);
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
