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
package org.apache.camel.component.redis;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.DecoratedRedisConnection;
import org.springframework.data.redis.connection.RedisClusterConnection;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoRadiusCommandArgs;
import org.springframework.data.redis.connection.jedis.JedisConnection;
import org.springframework.data.redis.connection.json.JsonPath;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisConnectionUtils.RedisConnectionProxy;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.query.SortQuery;
import org.springframework.data.redis.core.query.SortQueryBuilder;
import org.springframework.data.redis.serializer.RedisSerializer;

public class RedisClient {
    private static final String JSON_ROOT = "$";

    private final RedisTemplate<String, Object> redisTemplate;

    public RedisClient(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void set(String key, Object value) {
        redisTemplate.opsForValue().set(key, value);
    }

    public void hmset(String key, Map<String, Object> param) {
        redisTemplate.opsForHash().putAll(key, param);
    }

    public Collection<Object> hmget(String key, Collection<String> fields) {
        return redisTemplate.<String, Object> opsForHash().multiGet(key, fields);
    }

    public Set<String> hkeys(String key) {
        return redisTemplate.<String, Object> opsForHash().keys(key);
    }

    public Long hlen(String key) {
        return redisTemplate.<String, Object> opsForHash().size(key);
    }

    public Long hincrBy(String key, String field, Long value) {
        return redisTemplate.<String, Object> opsForHash().increment(key, field, value);
    }

    public Map<String, Object> hgetAll(String key) {
        return redisTemplate.<String, Object> opsForHash().entries(key);
    }

    public Boolean hexists(String key, String field) {
        return redisTemplate.<String, Object> opsForHash().hasKey(key, field);
    }

    public Object hget(String key, String field) {
        return redisTemplate.<String, Object> opsForHash().get(key, field);
    }

    public void hdel(String key, String field) {
        redisTemplate.<String, Object> opsForHash().delete(key, field);
    }

    public void hset(String key, String field, Object value) {
        redisTemplate.<String, Object> opsForHash().put(key, field, value);
    }

    public void quit() {
        redisTemplate.execute((RedisCallback<Object>) connection -> {
            connection.close();
            return null;
        });
    }

    public Object get(String key) {
        return redisTemplate.opsForValue().get(key);
    }

    public Collection<Object> hvals(String key) {
        return redisTemplate.<String, Object> opsForHash().values(key);
    }

    public Boolean hsetnx(String key, String field, Object value) {
        return redisTemplate.<String, Object> opsForHash().putIfAbsent(key, field, value);
    }

    public Long decr(String key) {
        return redisTemplate.opsForValue().increment(key, -1L);
    }

    public Long decrby(String key, Long value) {
        return redisTemplate.opsForValue().increment(key, -value);
    }

    public Long incr(String key) {
        return redisTemplate.opsForValue().increment(key, 1L);
    }

    public Long incrby(String key, Long value) {
        return redisTemplate.opsForValue().increment(key, value);
    }

    public String getrange(String key, Long start, Long end) {
        return redisTemplate.opsForValue().get(key, start, end);
    }

    public Long strlen(String key) {
        return redisTemplate.opsForValue().size(key);
    }

    public List<Object> mget(Collection<String> fields) {
        return redisTemplate.opsForValue().multiGet(fields);
    }

    public void mset(Map<String, Object> map) {
        redisTemplate.opsForValue().multiSet(map);
    }

    public Boolean msetnx(Map<String, Object> map) {
        return redisTemplate.opsForValue().multiSetIfAbsent(map);
    }

    public Object getset(String key, Object value) {
        return redisTemplate.opsForValue().getAndSet(key, value);
    }

    public Boolean setnx(String key, Object value) {
        return redisTemplate.opsForValue().setIfAbsent(key, value);
    }

    public void setex(String key, Object value, Long timeout, TimeUnit timeUnit) {
        redisTemplate.opsForValue().set(key, value, timeout, timeUnit);
    }

    public void setex(String key, Object value, Long offset) {
        redisTemplate.opsForValue().set(key, value, offset);
    }

    public void setbit(String key, Long offset, Boolean value) {
        redisTemplate.opsForValue().setBit(key, offset, value);
    }

    public Boolean getbit(String key, Long offset) {
        return redisTemplate.opsForValue().getBit(key, offset);
    }

    public Integer append(String key, String value) {
        return redisTemplate.opsForValue().append(key, value);
    }

    public void multi() {
        redisTemplate.multi();
    }

    public void unwatch() {
        redisTemplate.unwatch();
    }

    public void discard() {
        redisTemplate.discard();
    }

    public void exec() {
        redisTemplate.exec();
    }

    public void watch(Collection<String> keys) {
        redisTemplate.watch(keys);
    }

    public Long sadd(String key, Object value) {
        return redisTemplate.opsForSet().add(key, value);
    }

    public Long scard(String key) {
        return redisTemplate.opsForSet().size(key);
    }

    public Set<Object> sdiff(String key, Collection<String> keys) {
        return redisTemplate.opsForSet().difference(key, keys);
    }

    public void sdiffstore(String key, Collection<String> keys, String destinations) {
        redisTemplate.opsForSet().differenceAndStore(key, keys, destinations);
    }

    public Set<Object> sinter(String key, Collection<String> keys) {
        return redisTemplate.opsForSet().intersect(key, keys);
    }

    public void sinterstore(String key, Collection<String> keys, String destination) {
        redisTemplate.opsForSet().intersectAndStore(key, keys, destination);
    }

    public Boolean sismember(String key, Object value) {
        return redisTemplate.opsForSet().isMember(key, value);
    }

    public Set<Object> smembers(String key) {
        return redisTemplate.opsForSet().members(key);
    }

    public Boolean smove(String key, Object value, String destination) {
        return redisTemplate.opsForSet().move(key, value, destination);
    }

    public Object spop(String key) {
        return redisTemplate.opsForSet().pop(key);
    }

    public Object srandmember(String key) {
        return redisTemplate.opsForSet().randomMember(key);
    }

    public Long srem(String key, Object value) {
        return redisTemplate.opsForSet().remove(key, value);
    }

    public Set<Object> sunion(String key, Collection<String> keys) {
        return redisTemplate.opsForSet().union(key, keys);
    }

    public void sunionstore(String key, Collection<String> keys, String destination) {
        redisTemplate.opsForSet().unionAndStore(key, keys, destination);
    }

    public String echo(final String value) {
        return redisTemplate.execute((RedisCallback<String>) connection -> {
            return new String(connection.echo(value.getBytes()));
        });
    }

    public String ping() {
        return redisTemplate.execute((RedisCallback<String>) connection -> {
            return connection.ping();
        });
    }

    public void publish(String channel, Object message) {
        redisTemplate.convertAndSend(channel, message);
    }

    public Object lpop(String key) {
        return redisTemplate.opsForList().leftPop(key);
    }

    public Object blpop(String key, Long timeout) {
        return redisTemplate.opsForList().leftPop(key, timeout, TimeUnit.SECONDS);
    }

    public Object brpoplpush(String key, String destination, Long timeout) {
        return redisTemplate.opsForList().rightPopAndLeftPush(key, destination, timeout, TimeUnit.SECONDS);
    }

    public Object rpoplpush(String key, String destination) {
        return redisTemplate.opsForList().rightPopAndLeftPush(key, destination);
    }

    public Object lindex(String key, Long index) {
        return redisTemplate.opsForList().index(key, index);
    }

    public Long linsert(String key, Object value, String pivot, String position) {
        if ("BEFORE".equals(position)) {
            return redisTemplate.opsForList().leftPush(key, pivot, value);
        } else if ("AFTER".equals(position)) {
            return redisTemplate.opsForList().rightPush(key, pivot, value);
        } else {
            throw new IllegalArgumentException("Wrong position: " + position);
        }
    }

    public Object rpop(String key) {
        return redisTemplate.opsForList().rightPop(key);
    }

    public Object brpop(String key, Long timeout) {
        return redisTemplate.opsForList().rightPop(key, timeout, TimeUnit.SECONDS);
    }

    public Long llen(String key) {
        return redisTemplate.opsForList().size(key);
    }

    public List<Object> lrange(String key, Long start, Long end) {
        return redisTemplate.opsForList().range(key, start, end);
    }

    public Long lrem(String key, Object value, Long count) {
        return redisTemplate.opsForList().remove(key, count, value);
    }

    public void lset(String key, Object value, Long index) {
        redisTemplate.opsForList().set(key, index, value);
    }

    public void ltrim(String key, Long start, Long end) {
        redisTemplate.opsForList().trim(key, start, end);
    }

    public Long rpush(String key, Object value) {
        return redisTemplate.opsForList().rightPush(key, value);
    }

    public Long rpushx(String key, Object value) {
        return redisTemplate.opsForList().rightPushIfPresent(key, value);
    }

    public Long lpush(String key, Object value) {
        return redisTemplate.opsForList().leftPush(key, value);
    }

    public Long lpushx(String key, Object value) {
        return redisTemplate.opsForList().leftPushIfPresent(key, value);
    }

    public void del(Collection<String> keys) {
        redisTemplate.delete(keys);
    }

    public Boolean exists(String key) {
        return redisTemplate.hasKey(key);
    }

    public Boolean expire(String key, Long timeout) {
        return redisTemplate.expire(key, timeout, TimeUnit.SECONDS);
    }

    public Boolean expireat(String key, Long seconds) {
        return redisTemplate.expireAt(key, new Date(seconds * 1000L));
    }

    public Collection<String> keys(String pattern) {
        return redisTemplate.keys(pattern);
    }

    public Boolean move(String key, Integer db) {
        return redisTemplate.move(key, db);
    }

    public Boolean persist(String key) {
        return redisTemplate.persist(key);
    }

    public Boolean pexpire(String key, Long timeout) {
        return redisTemplate.expire(key, timeout, TimeUnit.MILLISECONDS);
    }

    public Boolean pexpireat(String key, Long millis) {
        return redisTemplate.expireAt(key, new Date(millis));
    }

    public String randomkey() {
        return redisTemplate.randomKey();
    }

    public void rename(String key, String value) {
        redisTemplate.rename(key, value);
    }

    public Boolean renamenx(String key, String value) {
        return redisTemplate.renameIfAbsent(key, value);
    }

    public Long ttl(String key) {
        return redisTemplate.getExpire(key);
    }

    public String type(String key) {
        return redisTemplate.type(key).toString();
    }

    public List<Object> sort(String key) {
        SortQuery<String> sortQuery = SortQueryBuilder.sort(key).build();
        return redisTemplate.sort(sortQuery);
    }

    public Boolean zadd(String key, Object value, Double score) {
        return redisTemplate.opsForZSet().add(key, value, score);
    }

    public Long zcard(String key) {
        return redisTemplate.opsForZSet().size(key);
    }

    public Long zcount(String key, Double min, Double max) {
        return redisTemplate.opsForZSet().count(key, min, max);
    }

    public Double zscore(String key, Object value) {
        return redisTemplate.opsForZSet().score(key, value);
    }

    public Double zincrby(String key, Object value, Double increment) {
        return redisTemplate.opsForZSet().incrementScore(key, value, increment);
    }

    public void zinterstore(String key, Collection<String> keys, String destination) {
        redisTemplate.opsForZSet().intersectAndStore(key, keys, destination);
    }

    public Object zrange(String key, Long start, Long end, Boolean withScore) {
        if (withScore != null && withScore) {
            return redisTemplate.opsForZSet().rangeWithScores(key, start, end);
        }
        return redisTemplate.opsForZSet().range(key, start, end);
    }

    public Set<Object> zrangebyscore(String key, Double min, Double max) {
        return redisTemplate.opsForZSet().rangeByScore(key, min, max);
    }

    public Long zrank(String key, Object value) {
        return redisTemplate.opsForZSet().rank(key, value);
    }

    public Long zrem(String key, Object value) {
        return redisTemplate.opsForZSet().remove(key, value);
    }

    public void zremrangebyrank(String key, Long start, Long end) {
        redisTemplate.opsForZSet().removeRange(key, start, end);
    }

    public void zremrangebyscore(String key, Long start, Long end) {
        redisTemplate.opsForZSet().removeRangeByScore(key, start, end);
    }

    public void zremrangebyscore(String key, Double min, Double max) {
        redisTemplate.opsForZSet().removeRangeByScore(key, min, max);
    }

    public Object zrevrange(String key, Long start, Long end, Boolean withScore) {
        if (withScore != null && withScore) {
            return redisTemplate.opsForZSet().reverseRangeWithScores(key, start, end);
        }

        return redisTemplate.opsForZSet().reverseRange(key, start, end);
    }

    public Set<Object> zrevrangebyscore(String key, Double min, Double max) {
        return redisTemplate.opsForZSet().reverseRangeByScore(key, min, max);
    }

    public Long zrevrank(String key, Object value) {
        return redisTemplate.opsForZSet().reverseRank(key, value);
    }

    public void zunionstore(String key, Collection<String> keys, String destination) {
        redisTemplate.opsForZSet().unionAndStore(key, keys, destination);
    }

    public Long geoadd(String key, double latitude, double longitude, Object member) {
        Point point = new Point(latitude, longitude);
        return redisTemplate.opsForGeo().add(key, point, member);
    }

    public Distance geodist(String key, Object member1, Object member2) {
        return redisTemplate.opsForGeo().distance(key, member1, member2);
    }

    public List<String> geohash(String key, Object member) {
        return redisTemplate.opsForGeo().hash(key, member);
    }

    public List<Point> geopos(String key, Object member) {
        return redisTemplate.opsForGeo().position(key, member);
    }

    public GeoResults<GeoLocation<Object>> georadius(String key, double latitude, double longitude, double radius, Long limit) {
        Point point = new Point(latitude, longitude);
        Circle within = new Circle(point, radius);
        GeoRadiusCommandArgs args
                = GeoRadiusCommandArgs.newGeoRadiusArgs().includeCoordinates().includeDistance().sortAscending();
        if (limit != null) {
            args.limit(limit);
        }
        return redisTemplate.opsForGeo().radius(key, within, args);
    }

    public GeoResults<GeoLocation<Object>> georadius(String key, Object member, double radius, Long limit) {
        Distance distance = new Distance(radius);
        GeoRadiusCommandArgs args
                = GeoRadiusCommandArgs.newGeoRadiusArgs().includeCoordinates().includeDistance().sortAscending();
        if (limit != null) {
            args.limit(limit);
        }
        return redisTemplate.opsForGeo().radius(key, member, distance, args);
    }

    // The JSON commands are sent with the execute method of the connection, not with the RedisJsonTemplate or the
    // jsonCommands() of Spring Data Redis. With Jedis these turn the key into UTF-8 text, so a key in Java serialized
    // form becomes another key, and they parse and write the document again, which changes the order of its properties.
    // With Lettuce, and for the template, they need Jackson. This way the keys are those of the other commands, the
    // document is the one that Redis has, and no JSON library is needed.

    /**
     * Stores a JSON document, or a value in a document.
     *
     * @param  key  the key of the document
     * @param  path the JSONPath of the value, or null for the whole document
     * @param  json the JSON text to store
     * @return      true when it is stored, false when the path has no place in the document, or null in a transaction
     */
    public Boolean jsonSet(String key, String path, String json) {
        return executeJsonUpdate("JSON.SET", key, path, json);
    }

    /**
     * Gets a JSON document, or the values in a document that a path matches.
     *
     * @param  key  the key of the document
     * @param  path the JSONPath of the values, or null for the whole document
     * @return      the JSON text: the document when there is no path, and otherwise an array with all the matches. Null
     *              when the key does not exist
     */
    public String jsonGet(String key, String path) {
        byte[] rawKey = rawKey(key);
        byte[] json = redisTemplate.execute((RedisCallback<byte[]>) connection -> {
            if (connection.isQueueing()) {
                // the connection of the transaction has no reply before the commit: as the template does for GET, read
                // with another one, as the missing reply would look like a missing key
                try (RedisConnection other = redisTemplate.getRequiredConnectionFactory().getConnection()) {
                    return executeJsonGet(other, rawKey, path);
                }
            }
            return executeJsonGet(connection, rawKey, path);
        });
        return json != null ? new String(json, StandardCharsets.UTF_8) : null;
    }

    /**
     * Deletes a JSON document, or the values in a document that a path matches.
     *
     * @param  key  the key of the document
     * @param  path the JSONPath of the values, or null for the whole document
     * @return      how many values were deleted, or null in a transaction
     */
    public Long jsonDel(String key, String path) {
        byte[] rawKey = rawKey(key);
        String jsonPath = path != null ? path : JSON_ROOT;
        // the execute method of a Lettuce connection cannot read a number, while its jsonCommands() keep the key as it is
        return redisTemplate.execute((RedisCallback<Long>) connection -> isJedis(connection)
                ? (Long) execute(connection, "JSON.DEL", rawKey, bytes(jsonPath))
                : connection.jsonCommands().jsonDel(rawKey, JsonPath.raw(jsonPath)),
                true);
    }

    /**
     * Merges JSON into a document, or into a value in a document, as a JSON merge patch (RFC 7396).
     *
     * @param  key  the key of the document
     * @param  path the JSONPath of the value, or null for the whole document
     * @param  json the JSON text to merge
     * @return      true when it is merged, false when the path has no place in the document, or null in a transaction
     */
    public Boolean jsonMerge(String key, String path, String json) {
        return executeJsonUpdate("JSON.MERGE", key, path, json);
    }

    private static byte[] executeJsonGet(RedisConnection connection, byte[] rawKey, String path) {
        return (byte[]) (path == null
                ? execute(connection, "JSON.GET", rawKey)
                : execute(connection, "JSON.GET", rawKey, bytes(path)));
    }

    private Boolean executeJsonUpdate(String command, String key, String path, String json) {
        byte[] rawKey = rawKey(key);
        return redisTemplate.execute((RedisCallback<Boolean>) connection -> {
            Object reply = execute(connection, command, rawKey, bytes(path != null ? path : JSON_ROOT), bytes(json));
            if (reply == null && (connection.isQueueing() || connection.isPipelined())) {
                // sent later, so there is no reply yet
                return null;
            }
            // Redis replies OK, or nothing when the path has no place in the document
            return reply != null;
        });
    }

    private static Object execute(RedisConnection connection, String command, byte[] rawKey, byte[]... args) {
        if (connection instanceof RedisClusterConnection cluster) {
            // sends the command to the node that has the key, and not to any node
            return cluster.execute(command, rawKey, List.of(args));
        }
        byte[][] all = new byte[args.length + 1][];
        all[0] = rawKey;
        System.arraycopy(args, 0, all, 1, args.length);
        return connection.execute(command, all);
    }

    /**
     * Whether the connection is one of Jedis, below a decorator of the template and the proxy of a transaction.
     */
    private static boolean isJedis(RedisConnection connection) {
        RedisConnection target = connection;
        while (true) {
            if (target instanceof DecoratedRedisConnection decorated) {
                target = decorated.getDelegate();
            } else if (target instanceof RedisConnectionProxy proxy) {
                target = proxy.getTargetConnection();
            } else {
                return target instanceof JedisConnection;
            }
        }
    }

    /**
     * The key as the other commands send it, with the key serializer of the template.
     */
    @SuppressWarnings("unchecked")
    private byte[] rawKey(String key) {
        return ((RedisSerializer<String>) redisTemplate.getKeySerializer()).serialize(key);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
