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
package org.apache.camel.util;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.apache.camel.ExchangeConstantProvider;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class CaseInsensitiveMapTest {

    @Test
    public void testLookupCaseAgnostic() {
        Map<String, Object> map = new CaseInsensitiveMap();
        assertNull(map.get("foo"));

        map.put("foo", "cheese");

        assertEquals("cheese", map.get("foo"));
        assertEquals("cheese", map.get("Foo"));
        assertEquals("cheese", map.get("FOO"));
    }

    @Test
    public void testLookupCaseAgnosticAddHeader() {
        Map<String, Object> map = new CaseInsensitiveMap();
        assertNull(map.get("foo"));

        map.put("foo", "cheese");

        assertEquals("cheese", map.get("foo"));
        assertEquals("cheese", map.get("Foo"));
        assertEquals("cheese", map.get("FOO"));
        assertNull(map.get("unknown"));

        map.put("bar", "beer");

        assertEquals("beer", map.get("bar"));
        assertEquals("beer", map.get("Bar"));
        assertEquals("beer", map.get("BAR"));
        assertNull(map.get("unknown"));
    }

    @Test
    public void testLookupCaseAgnosticAddHeader2() {
        Map<String, Object> map = new CaseInsensitiveMap();
        assertNull(map.get("foo"));

        map.put("foo", "cheese");

        assertEquals("cheese", map.get("FOO"));
        assertEquals("cheese", map.get("foo"));
        assertEquals("cheese", map.get("Foo"));
        assertNull(map.get("unknown"));

        map.put("bar", "beer");

        assertEquals("beer", map.get("BAR"));
        assertEquals("beer", map.get("bar"));
        assertEquals("beer", map.get("Bar"));
        assertNull(map.get("unknown"));
    }

    @Test
    public void testLookupCaseAgnosticAddHeaderRemoveHeader() {
        Map<String, Object> map = new CaseInsensitiveMap();
        assertNull(map.get("foo"));

        map.put("foo", "cheese");

        assertEquals("cheese", map.get("foo"));
        assertEquals("cheese", map.get("Foo"));
        assertEquals("cheese", map.get("FOO"));
        assertNull(map.get("unknown"));

        map.put("bar", "beer");

        assertEquals("beer", map.get("bar"));
        assertEquals("beer", map.get("Bar"));
        assertEquals("beer", map.get("BAR"));
        assertNull(map.get("unknown"));

        map.remove("bar");
        assertNull(map.get("bar"));
        assertNull(map.get("unknown"));
    }

    @Test
    public void testSetWithDifferentCase() {
        Map<String, Object> map = new CaseInsensitiveMap();
        assertNull(map.get("foo"));

        map.put("foo", "cheese");
        map.put("Foo", "bar");

        assertEquals("bar", map.get("FOO"));
        assertEquals("bar", map.get("foo"));
        assertEquals("bar", map.get("Foo"));
    }

    @Test
    public void testRemoveWithDifferentCase() {
        Map<String, Object> map = new CaseInsensitiveMap();
        assertNull(map.get("foo"));

        map.put("foo", "cheese");
        map.put("Foo", "bar");

        assertEquals("bar", map.get("FOO"));
        assertEquals("bar", map.get("foo"));
        assertEquals("bar", map.get("Foo"));

        map.remove("FOO");

        assertNull(map.get("foo"));
        assertNull(map.get("Foo"));
        assertNull(map.get("FOO"));

        assertTrue(map.isEmpty());
    }

    @Test
    public void testPutAll() {
        Map<String, Object> map = new CaseInsensitiveMap();
        assertNull(map.get("foo"));

        Map<String, Object> other = new CaseInsensitiveMap();
        other.put("Foo", "cheese");
        other.put("bar", 123);

        map.putAll(other);

        assertEquals("cheese", map.get("FOO"));
        assertEquals("cheese", map.get("foo"));
        assertEquals("cheese", map.get("Foo"));

        assertEquals(123, map.get("BAR"));
        assertEquals(123, map.get("bar"));
        assertEquals(123, map.get("BaR"));

        // key case should be preserved
        Map<String, Object> keys = new HashMap<>(map);

        assertEquals("cheese", keys.get("Foo"));
        assertNull(keys.get("foo"));
        assertNull(keys.get("FOO"));

        assertEquals(123, keys.get("bar"));
        assertNull(keys.get("Bar"));
        assertNull(keys.get("BAR"));
    }

    @Test
    public void testPutAllOther() {
        Map<String, Object> map = new CaseInsensitiveMap();
        assertNull(map.get("foo"));

        Map<String, Object> other = new HashMap<>();
        other.put("Foo", "cheese");
        other.put("bar", 123);

        map.putAll(other);

        assertEquals("cheese", map.get("FOO"));
        assertEquals("cheese", map.get("foo"));
        assertEquals("cheese", map.get("Foo"));

        assertEquals(123, map.get("BAR"));
        assertEquals(123, map.get("bar"));
        assertEquals(123, map.get("BaR"));
    }

    @Test
    public void testPutAllEmpty() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("foo", "cheese");

        map.putAll(new HashMap<>());

        assertEquals("cheese", map.get("FOO"));
        assertEquals("cheese", map.get("foo"));
        assertEquals("cheese", map.get("Foo"));

        assertEquals(1, map.size());
    }

    @Test
    public void testConstructFromOther() {
        Map<String, Object> other = new HashMap<>();
        other.put("Foo", "cheese");
        other.put("bar", 123);

        Map<String, Object> map = new CaseInsensitiveMap(other);

        assertEquals("cheese", map.get("FOO"));
        assertEquals("cheese", map.get("foo"));
        assertEquals("cheese", map.get("Foo"));

        assertEquals(123, map.get("BAR"));
        assertEquals(123, map.get("bar"));
        assertEquals(123, map.get("BaR"));
    }

    @Test
    public void testKeySet() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("Foo", "cheese");
        map.put("BAR", 123);
        map.put("baZ", "beer");

        Set<String> keys = map.keySet();

        // we should be able to lookup no matter what case
        assertTrue(keys.contains("Foo"));
        assertTrue(keys.contains("foo"));
        assertTrue(keys.contains("FOO"));

        assertTrue(keys.contains("BAR"));
        assertTrue(keys.contains("bar"));
        assertTrue(keys.contains("Bar"));

        assertTrue(keys.contains("baZ"));
        assertTrue(keys.contains("baz"));
        assertTrue(keys.contains("Baz"));
        assertTrue(keys.contains("BAZ"));
    }

    @Test
    public void testKeySetRemoveWithDifferentCase() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("X-Trace", "abc");
        map.put("Accept", "text/plain");

        assertTrue(map.keySet().remove("x-trace"));
        assertFalse(map.containsKey("X-Trace"));
        assertEquals(List.of("Accept"), new ArrayList<>(map.keySet()));

        assertFalse(map.keySet().remove("x-trace"));
        assertFalse(map.keySet().remove("x-other"));
        assertEquals(1, map.size());
    }

    @Test
    public void testKeySetRemoveAllWithDifferentCase() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("X-Trace", "abc");
        map.put("X-TENANT", "t1");
        map.put("Accept", "text/plain");

        // fewer elements than the map
        assertTrue(map.keySet().removeAll(List.of("x-trace", "x-tenant")));
        assertEquals(List.of("Accept"), new ArrayList<>(map.keySet()));
        assertFalse(map.keySet().removeAll(List.of("x-trace", "x-tenant")));

        // more elements than the map: the result must not depend on the sizes
        map.put("X-Trace", "abc");
        map.put("X-TENANT", "t1");
        assertTrue(map.keySet().removeAll(List.of("x-trace", "x-tenant", "x-other", "x-more")));
        assertEquals(List.of("Accept"), new ArrayList<>(map.keySet()));
        assertEquals("text/plain", map.get("accept"));
    }

    @Test
    public void testKeySetRetainAllWithDifferentCase() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("X-Trace", "abc");
        map.put("X-TENANT", "t1");
        map.put("Accept", "text/plain");

        assertTrue(map.keySet().retainAll(List.of("accept", "x-tenant", "x-other")));
        assertEquals(List.of("X-TENANT", "Accept"), new ArrayList<>(map.keySet()));
        assertFalse(map.keySet().retainAll(Set.of("ACCEPT", "X-Tenant")));
        assertEquals(2, map.size());

        assertTrue(map.keySet().retainAll(List.of()));
        assertTrue(map.isEmpty());
    }

    @Test
    public void testKeySetIteratorRemove() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("X-Trace", "abc");
        map.put("X-Tenant", "t1");
        map.put("Accept", "text/plain");

        Iterator<String> it = map.keySet().iterator();
        assertEquals("X-Trace", it.next());
        assertEquals("X-Tenant", it.next());
        it.remove();
        assertThrows(IllegalStateException.class, it::remove);
        assertEquals("Accept", it.next());
        assertFalse(it.hasNext());

        assertEquals(List.of("X-Trace", "Accept"), new ArrayList<>(map.keySet()));

        assertTrue(map.keySet().removeIf(k -> k.startsWith("X-")));
        assertEquals(List.of("Accept"), new ArrayList<>(map.keySet()));
    }

    @Test
    public void testRetainKeysCopyToAnotherMap() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("Foo", "cheese");
        map.put("BAR", 123);
        map.put("baZ", "beer");

        Map<String, Object> other = new HashMap<>(map);

        // we should retain the cases of the original keys
        // when its copied to another map
        assertTrue(other.containsKey("Foo"));
        assertFalse(other.containsKey("foo"));
        assertFalse(other.containsKey("FOO"));

        assertTrue(other.containsKey("BAR"));
        assertFalse(other.containsKey("bar"));
        assertFalse(other.containsKey("Bar"));

        assertTrue(other.containsKey("baZ"));
        assertFalse(other.containsKey("baz"));
        assertFalse(other.containsKey("Baz"));
        assertFalse(other.containsKey("BAZ"));
    }

    @Test
    public void testValues() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("Foo", "cheese");
        map.put("BAR", "123");
        map.put("baZ", "Beer");

        Iterator<Object> it = map.values().iterator();

        // should be String values
        assertEquals("String", it.next().getClass().getSimpleName());
        assertEquals("String", it.next().getClass().getSimpleName());
        assertEquals("String", it.next().getClass().getSimpleName());

        Collection<Object> values = map.values();
        assertEquals(3, values.size());
        assertTrue(values.contains("cheese"));
        assertTrue(values.contains("123"));
        assertTrue(values.contains("Beer"));
    }

    @Test
    public void testRomeks() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("foo", "cheese");

        assertEquals(1, map.size());
        assertEquals("cheese", map.get("fOo"));
        assertTrue(map.containsKey("foo"));
        assertTrue(map.containsKey("FOO"));

        assertTrue(map.containsKey("FOO"));
        assertTrue(map.containsKey("FoO"));
        assertTrue(map.containsKey("Foo"));
        assertTrue(map.containsKey("foo"));
        assertTrue(map.containsKey("fOO"));

        map.put("FOO", "cake");
        assertEquals(1, map.size());
        assertTrue(map.containsKey("foo"));
        assertTrue(map.containsKey("FOO"));

        assertEquals("cake", map.get("fOo"));
    }

    @Test
    public void testRomeksUsingRegularHashMap() {
        Map<String, Object> map = new HashMap<>();
        map.put("foo", "cheese");

        assertEquals(1, map.size());
        assertNull(map.get("fOo"));
        assertTrue(map.containsKey("foo"));
        assertFalse(map.containsKey("FOO"));

        assertFalse(map.containsKey("FOO"));

        map.put("FOO", "cake");
        assertEquals(2, map.size());
        assertTrue(map.containsKey("foo"));
        assertTrue(map.containsKey("FOO"));

        assertNull(map.get("fOo"));
        assertEquals("cheese", map.get("foo"));
        assertEquals("cake", map.get("FOO"));
    }

    @Test
    public void testRomeksTransferredToHashMapAfterwards() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("Foo", "cheese");
        map.put("FOO", "cake");
        assertEquals(1, map.size());
        assertTrue(map.containsKey("foo"));
        assertTrue(map.containsKey("FOO"));

        Map<String, Object> other = new HashMap<>(map);
        assertFalse(other.containsKey("foo"));
        assertFalse(other.containsKey("FOO"));
        // CaseInsensitiveMap preserves the original keys, which would be the
        // 1st key we put
        assertTrue(other.containsKey("Foo"));
        assertEquals(1, other.size());
    }

    @Test
    public void testSerialization() throws Exception {
        CaseInsensitiveMap testMap = new CaseInsensitiveMap();
        testMap.put("key", "value");
        // force entry set to be created which could cause the map to be non
        // serializable
        testMap.entrySet();

        assertTrue(roundTrip(testMap).containsKey("key"));
    }

    private static CaseInsensitiveMap roundTrip(CaseInsensitiveMap map) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(map);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (CaseInsensitiveMap) in.readObject();
        }
    }

    @Test
    public void testCopyToAnotherMapPreserveKeyCaseEntrySet() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("Foo", "cheese");
        map.put("BAR", "cake");
        assertEquals(2, map.size());
        assertTrue(map.containsKey("foo"));
        assertTrue(map.containsKey("bar"));

        Map<String, Object> other = new HashMap<>();
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            other.put(key, value);
        }

        assertFalse(other.containsKey("foo"));
        assertTrue(other.containsKey("Foo"));
        assertFalse(other.containsKey("bar"));
        assertTrue(other.containsKey("BAR"));
        assertEquals(2, other.size());
    }

    @Test
    public void testCopyToAnotherMapPreserveKeyCasePutAll() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("Foo", "cheese");
        map.put("BAR", "cake");
        assertEquals(2, map.size());
        assertTrue(map.containsKey("foo"));
        assertTrue(map.containsKey("bar"));

        Map<String, Object> other = new HashMap<>(map);

        assertFalse(other.containsKey("foo"));
        assertTrue(other.containsKey("Foo"));
        assertFalse(other.containsKey("bar"));
        assertTrue(other.containsKey("BAR"));
        assertEquals(2, other.size());
    }

    @Test
    void copyKeepsIndependentHashChainsAndInsertionOrder() throws Exception {
        CaseInsensitiveMap source = new CaseInsensitiveMap();
        // These keys share a bucket in the initial table. Removing the middle one changes a chain link.
        source.put("A", "first");
        source.put("Q", null);
        source.put("!", "last");
        CaseInsensitiveMap copy = new CaseInsensitiveMap(source);

        assertEquals(List.of("A", "Q", "!"), new ArrayList<>(copy.keySet()));
        assertTrue(copy.containsKey("q"));
        assertNull(copy.get("q"));
        CaseInsensitiveMap restored = roundTrip(copy);
        assertEquals(List.of("A", "Q", "!"), new ArrayList<>(restored.keySet()));
        assertEquals("first", restored.get("a"));
        assertTrue(restored.containsKey("q"));
        assertNull(restored.get("q"));

        copy.remove("q");
        copy.put("a", "changed");
        copy.put("New", "copy");
        assertEquals("first", source.get("a"));
        assertTrue(source.containsKey("q"));
        assertFalse(source.containsKey("new"));

        source.clear();
        assertEquals(List.of("A", "!", "New"), new ArrayList<>(copy.keySet()));
        assertEquals("changed", copy.get("A"));
        assertEquals("last", copy.get("!"));
        assertEquals("copy", copy.get("NEW"));
    }

    @Test
    void copyAfterResizeAndRemovalCanGrowIndependently() {
        CaseInsensitiveMap source = new CaseInsensitiveMap();
        for (int i = 0; i < 14; i++) {
            source.put("Key-" + i, i);
        }
        CaseInsensitiveMap dense = new CaseInsensitiveMap(source);
        source.remove("KEY-3");
        CaseInsensitiveMap sparse = new CaseInsensitiveMap(source);
        assertEquals(new ArrayList<>(source.keySet()), new ArrayList<>(sparse.keySet()));
        for (int i = 14; i < 50; i++) {
            dense.put("Key-" + i, i);
            sparse.put("Key-" + i, i);
        }
        assertEquals(3, dense.get("KEY-3"));
        assertFalse(sparse.containsKey("key-3"));
        assertEquals(49, dense.get("key-49"));
        assertEquals(49, sparse.get("key-49"));
        assertEquals(13, source.size());

        dense.clear();
        assertTrue(new CaseInsensitiveMap(dense).isEmpty());
        dense.put("Refilled", 1);
        CaseInsensitiveMap refilled = new CaseInsensitiveMap(dense);
        refilled.put("Second", 2);
        assertEquals(1, refilled.get("refilled"));
        assertFalse(dense.containsKey("second"));
    }

    @Test
    void copyAtResizeThresholdLeavesRoomForAnotherEntry() throws Exception {
        CaseInsensitiveMap source = new CaseInsensitiveMap();
        for (int i = 0; i < 12; i++) {
            source.put("Key-" + i, i);
        }

        assertEquals(16, arrayLength(source, "table"));
        CaseInsensitiveMap copy = new CaseInsensitiveMap(source);
        assertEquals(32, arrayLength(copy, "table"));
    }

    @Test
    void copyAfterClearDiscardsOversizedEntryArrays() throws Exception {
        CaseInsensitiveMap source = new CaseInsensitiveMap();
        // Removed entries leave holes, growing the entry arrays while the bucket count stays the same.
        for (int i = 0; i < 100; i++) {
            source.put("Key", i);
            source.remove("Key");
        }
        source.clear();
        source.put("Refilled", 1);

        assertEquals(16, arrayLength(source, "table"));
        assertTrue(arrayLength(source, "keys") > 13);
        CaseInsensitiveMap copy = new CaseInsensitiveMap(source);
        assertEquals(13, arrayLength(copy, "keys"));
        assertEquals(13, arrayLength(copy, "values"));
        assertEquals(13, arrayLength(copy, "chainNext"));
    }

    private static int arrayLength(CaseInsensitiveMap map, String field) throws NoSuchFieldException {
        return Array.getLength(ReflectionHelper.getField(CaseInsensitiveMap.class.getDeclaredField(field), map));
    }

    @Test
    void copyConstructorHonorsSubclassOverrides() {
        class CustomMap extends CaseInsensitiveMap {
            CustomMap(Map<String, Object> input) {
                super(input);
            }

            @Override
            public Object put(String key, Object value) {
                return super.put(key, "custom-" + value);
            }
        }
        CaseInsensitiveMap source = new CaseInsensitiveMap();
        source.put("Key", "original");
        assertEquals("custom-original", new CustomMap(source).get("key"));
    }

    @Test
    public void testCopyToAnotherMapPreserveKeyCaseCtr() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("Foo", "cheese");
        map.put("BAR", "cake");
        assertEquals(2, map.size());
        assertTrue(map.containsKey("foo"));
        assertTrue(map.containsKey("bar"));

        Map<String, Object> other = new HashMap<>(map);

        assertFalse(other.containsKey("foo"));
        assertTrue(other.containsKey("Foo"));
        assertFalse(other.containsKey("bar"));
        assertTrue(other.containsKey("BAR"));
        assertEquals(2, other.size());
    }

    @Test
    public void testCopyToAnotherMapPreserveKeyKeySet() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("Foo", "cheese");
        map.put("BAR", "cake");
        assertEquals(2, map.size());
        assertTrue(map.containsKey("foo"));
        assertTrue(map.containsKey("bar"));

        Map<String, Object> other = new HashMap<>(map);

        // the original case of the keys should be preserved
        assertFalse(other.containsKey("foo"));
        assertTrue(other.containsKey("Foo"));
        assertFalse(other.containsKey("bar"));
        assertTrue(other.containsKey("BAR"));
        assertEquals(2, other.size());
    }

    @Test
    public void testConcurrent() throws Exception {
        ExecutorService service = Executors.newFixedThreadPool(5);

        final CountDownLatch latch = new CountDownLatch(1000);
        final Map<String, Object> map = new CaseInsensitiveMap();

        // do some stuff concurrently
        for (int i = 0; i < 1000; i++) {
            final int count = i;
            service.submit(new Runnable() {
                public void run() {
                    Map<String, Object> foo = new CaseInsensitiveMap();
                    foo.put("counter" + count, count);
                    foo.put("foo", 123);
                    foo.put("bar", 456);
                    foo.put("cake", "cheese");

                    // copy foo to map as map is a shared resource
                    synchronized (map) {
                        map.putAll(foo);
                    }

                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(10, TimeUnit.SECONDS));

        assertEquals(1003, map.size());
        assertTrue(map.containsKey("counter0"));
        assertTrue(map.containsKey("counter500"));
        assertTrue(map.containsKey("counter999"));

        assertEquals(123, map.get("FOO"));
        assertEquals(456, map.get("Bar"));
        assertEquals("cheese", map.get("cAKe"));
        service.shutdownNow();
    }

    @Test
    public void testInsertionOrder() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("Zebra", 1);
        map.put("apple", 2);
        map.put("Mango", 3);

        Iterator<Map.Entry<String, Object>> it = map.entrySet().iterator();
        Map.Entry<String, Object> e1 = it.next();
        Map.Entry<String, Object> e2 = it.next();
        Map.Entry<String, Object> e3 = it.next();
        assertFalse(it.hasNext());

        assertEquals("Zebra", e1.getKey());
        assertEquals(1, e1.getValue());
        assertEquals("apple", e2.getKey());
        assertEquals(2, e2.getValue());
        assertEquals("Mango", e3.getKey());
        assertEquals(3, e3.getValue());
    }

    @Test
    public void testIteratorRemove() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("Foo", "cheese");
        map.put("Bar", "cake");
        map.put("Baz", "beer");

        Iterator<Map.Entry<String, Object>> it = map.entrySet().iterator();
        it.next(); // Foo
        Map.Entry<String, Object> bar = it.next();
        assertEquals("Bar", bar.getKey());
        it.remove();

        assertEquals(2, map.size());
        assertFalse(map.containsKey("Bar"));
        assertTrue(map.containsKey("Foo"));
        assertTrue(map.containsKey("Baz"));
    }

    @Test
    public void testEntrySetRemove() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("Foo", "cheese");
        map.put("Bar", "cake");

        // case-insensitive key match + value match → removes
        boolean removed = map.entrySet().remove(Map.entry("foo", "cheese"));
        assertTrue(removed);
        assertEquals(1, map.size());
        assertFalse(map.containsKey("Foo"));

        // wrong value → does not remove
        boolean notRemoved = map.entrySet().remove(Map.entry("bar", "wrong"));
        assertFalse(notRemoved);
        assertEquals(1, map.size());
    }

    @Test
    public void testEntrySetValue() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("Foo", "cheese");

        Map.Entry<String, Object> entry = map.entrySet().iterator().next();
        assertEquals("cheese", entry.getValue());

        Object old = entry.setValue("cake");
        assertEquals("cheese", old);
        assertEquals("cake", entry.getValue());
        assertEquals("cake", map.get("Foo"));
    }

    @Test
    public void testRemoveThenReput() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("Foo", "cheese");
        map.remove("foo");
        assertTrue(map.isEmpty());

        map.put("FOO", "cake");
        assertEquals(1, map.size());
        assertEquals("cake", map.get("foo"));

        // new key case should be used since old entry was removed
        Map<String, Object> copy = new HashMap<>(map);
        assertTrue(copy.containsKey("FOO"));
        assertFalse(copy.containsKey("Foo"));
    }

    @Test
    public void testResize() {
        Map<String, Object> map = new CaseInsensitiveMap();
        for (int i = 0; i < 200; i++) {
            map.put("key" + i, i);
        }
        assertEquals(200, map.size());

        for (int i = 0; i < 200; i++) {
            assertTrue(map.containsKey("KEY" + i));
            assertEquals(i, map.get("key" + i));
        }

        // remove half and verify
        for (int i = 0; i < 100; i++) {
            map.remove("Key" + i);
        }
        assertEquals(100, map.size());

        for (int i = 100; i < 200; i++) {
            assertEquals(i, map.get("KEY" + i));
        }
    }

    @Test
    public void testContainsValue() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("foo", "cheese");
        map.put("bar", null);

        assertTrue(map.containsValue("cheese"));
        assertTrue(map.containsValue(null));
        assertFalse(map.containsValue("missing"));
    }

    @Test
    public void testNullValue() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("foo", null);

        assertEquals(1, map.size());
        assertTrue(map.containsKey("FOO"));
        assertNull(map.get("foo"));

        // distinguish null value from missing key
        assertTrue(map.containsKey("foo"));
        assertFalse(map.containsKey("bar"));
    }

    @Test
    public void testClearAndReuse() {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("Foo", "cheese");
        map.put("Bar", "cake");
        assertEquals(2, map.size());

        map.clear();
        assertEquals(0, map.size());
        assertTrue(map.isEmpty());
        assertFalse(map.containsKey("Foo"));

        // reuse after clear
        map.put("Baz", "beer");
        assertEquals(1, map.size());
        assertEquals("beer", map.get("BAZ"));
    }

    @Test
    public void testKnownKeyDeduplication() {
        // Register known keys
        CaseInsensitiveMap.registerKnownKeys(List.of("CamelCharsetName", "CamelExchangeId", "breadcrumbId"));
        try {
            Map<String, Object> map = new CaseInsensitiveMap();

            // simulate deserialized key (new String to guarantee a different object)
            String deserializedKey = new String("CamelCharsetName");
            map.put(deserializedKey, "UTF-8");

            // the stored key should be the canonical reference, not the deserialized copy
            Map.Entry<String, Object> entry = map.entrySet().iterator().next();
            assertSame("CamelCharsetName", entry.getKey());
            assertNotSame(deserializedKey, entry.getKey());

            // a key with a different case is not replaced by the canonical key, as the map preserves the key case
            Map<String, Object> map2 = new CaseInsensitiveMap();
            String lowerCaseKey = "camelcharsetname";
            map2.put(lowerCaseKey, "UTF-8");
            Map.Entry<String, Object> entry2 = map2.entrySet().iterator().next();
            assertSame(lowerCaseKey, entry2.getKey());
            assertEquals("UTF-8", map2.get("CamelCharsetName"));

            // non-registered key is stored as-is
            String custom = new String("CustomHeader");
            map.put(custom, "value");
            for (Map.Entry<String, Object> e : map.entrySet()) {
                if (e.getValue().equals("value")) {
                    assertSame(custom, e.getKey());
                }
            }
        } finally {
            CaseInsensitiveMap.registerKnownKeys(ExchangeConstantProvider.values());
        }
    }

    @Test
    public void testKnownKeyKeepsKeyCase() {
        CaseInsensitiveMap.registerKnownKeys(List.of("Content-Type", "CamelFileName"));
        try {
            Map<String, Object> map = new CaseInsensitiveMap();
            map.put("content-type", "text/plain");
            map.put("camelfilename", "a.txt");
            map.put(new String("Content-Length"), "12");

            assertEquals(List.of("content-type", "camelfilename", "Content-Length"), new ArrayList<>(map.keySet()));
            List<String> entryKeys = new ArrayList<>();
            for (Map.Entry<String, Object> e : map.entrySet()) {
                entryKeys.add(e.getKey());
            }
            assertEquals(List.of("content-type", "camelfilename", "Content-Length"), entryKeys);

            // lookups are still case-insensitive
            assertEquals("text/plain", map.get("Content-Type"));
            assertEquals("text/plain", map.get("CONTENT-TYPE"));
            assertEquals("a.txt", map.get("CamelFileName"));
            assertTrue(map.containsKey("Content-Type"));

            // the first put decides the case: a later put with another case only replaces the value
            map.put("Content-Type", "application/json");
            assertEquals(1, map.keySet().stream().filter("content-type"::equalsIgnoreCase).count());
            assertTrue(map.containsKey("content-type"));
            assertEquals("content-type", map.keySet().iterator().next());
            assertEquals("application/json", map.get("content-type"));

            // an equal key still shares the canonical instance
            Map<String, Object> map2 = new CaseInsensitiveMap();
            String key = new String("Content-Type");
            map2.put(key, "text/plain");
            String stored = map2.keySet().iterator().next();
            assertSame("Content-Type", stored);
            assertNotSame(key, stored);

            // also when copied from another map
            Map<String, Object> copy = new CaseInsensitiveMap(map);
            assertEquals(List.of("content-type", "camelfilename", "Content-Length"), new ArrayList<>(copy.keySet()));
        } finally {
            CaseInsensitiveMap.registerKnownKeys(ExchangeConstantProvider.values());
        }
    }

    @Disabled("Manual test")
    @Test
    public void testCopyMapWithCamelHeadersTest() throws Exception {
        Map<String, Object> map = new CaseInsensitiveMap();
        map.put("CamelA", "A");
        map.put("CamelB", "B");
        map.put("CamelC", "C");

        // retain maps so we can profile that the map doesn't duplicate
        // camel keys as they are intern
        List<Map<?, ?>> maps = new ArrayList<>();

        for (int i = 0; i < 10000; i++) {
            Map<String, Object> copy = new CaseInsensitiveMap(map);
            assertEquals(3, copy.size());
            assertEquals("A", copy.get("CamelA"));
            assertEquals("B", copy.get("CamelB"));
            assertEquals("C", copy.get("CamelC"));

            maps.add(copy);
        }

        assertEquals(10000, maps.size());

        assertEquals(3, map.size());
        assertEquals("A", map.get("CamelA"));
        assertEquals("B", map.get("CamelB"));
        assertEquals("C", map.get("CamelC"));

        // use a memory profiler to see memory allocation
        // often you may want to give it time to run so you
        // have chance to capture memory snapshot in profiler
        Thread.sleep(9999999);
    }

}
